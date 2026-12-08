import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { Page, errorMessage, uuid } from '../core/api';
import { AuthService } from '../core/auth';
import { ConfigService } from '../core/config';
import { Execution, ExecutionApi, History, boundedText, pollExecution, terminal } from './execution-api';
import { Evidence } from './evidence';

@Component({ selector: 'app-execution-detail', imports: [RouterLink, Evidence], template: `
  <nav class="breadcrumbs" aria-label="Ruta de navegación"><a routerLink="/projects">Proyectos</a><span>/</span><a [routerLink]="['/projects',projectId,'executions']">Ejecuciones</a><span>/</span><span>Detalle</span></nav>
  <header class="page-header"><div><p class="eyebrow">RESULTADO Y TRAZABILIDAD</p><h1>Detalle de ejecución</h1><p class="mono">{{executionId}}</p></div><span class="badge">MOCK</span></header>
  <p class="alert">Modelo simulado. No se ha verificado IA real. El servidor conserva la autoridad sobre estado y resultado.</p>
  @if (error()) { <p role="alert" class="alert error">{{error()}}</p> }
  <section class="card"><div class="section-heading"><h2>Estado actual</h2><button class="secondary" (click)="resume()" [disabled]="polling()">Consultar / reanudar</button></div>
    <p role="status">{{polling() ? 'Actualización cada 2 segundos, acotada y sin solicitudes solapadas.' : 'Actualización pausada o finalizada. Los datos mostrados no se modifican al vencer el tiempo.'}}</p>
    @if (execution(); as item) { <dl class="facts"><div><dt>Estado</dt><dd><span class="badge">{{item.status}}</span></dd></div><div><dt>Veredicto</dt><dd>{{item.verdict || 'Sin veredicto'}}</dd></div><div><dt>Actualizada</dt><dd>{{item.updatedAt}}</dd></div><div><dt>Error informado</dt><dd>{{item.errorCode || 'Sin código'}}</dd></div><div><dt>Inicio</dt><dd>{{item.startedAt || 'No informado'}}</dd></div><div><dt>Fin</dt><dd>{{item.finishedAt || 'No informado'}}</dd></div></dl>
    @if (!isTerminal()) { <button class="danger" (click)="cancel()" [disabled]="cancelling() || item.status === 'CANCEL_REQUESTED'">{{cancelling() ? 'Solicitando…' : 'Solicitar cancelación'}}</button><p>Una solicitud no confirma la detención. Puede terminar o fallar durante la carrera de cancelación.</p> }
    }</section>
  @if (execution(); as item) {
    <section class="card"><h2>Progreso observado</h2><pre>{{progress()}}</pre></section>
    <section class="card"><h2>Snapshot utilizado</h2><p>Texto escapado · vista limitada a 32 000 caracteres por bloque.</p><pre>{{snapshot()}}</pre></section>
    <section class="card"><h2>Resultado informado</h2><pre>{{result()}}</pre></section>
    <section><h2>Evidencias remotas</h2>@if (!item.evidence.length) { <p>Sin referencias de evidencia informadas.</p> }@for (reference of item.evidence; track reference.id) { <app-evidence [reference]="reference" /> }</section>
    <section class="card"><div class="section-heading"><h2>Historial de transiciones</h2><button class="secondary" (click)="loadHistory(0)" [disabled]="historyLoading()">Actualizar historial</button></div>
      @if (history(); as page) { <ol>@for (entry of page.items; track entry.sequence) { <li>{{entry.sequence}} · {{entry.status}} · {{entry.verdict || 'Sin veredicto'}} · {{entry.detailCode || 'Sin código'}} · {{entry.createdAt}}</li> }</ol><footer class="pagination"><span>{{page.totalElements}} transiciones · secuencia ascendente</span><div class="actions"><button class="secondary" (click)="loadHistory(page.page - 1)" [disabled]="historyLoading() || page.page === 0">Anterior</button><button class="secondary" (click)="loadHistory(page.page + 1)" [disabled]="historyLoading() || page.page + 1 >= page.totalPages">Siguiente</button></div></footer> }</section>
  }
` })
export class ExecutionDetail {
  private readonly route = inject(ActivatedRoute); private readonly api = inject(ExecutionApi); private readonly destroy = inject(DestroyRef);
  private readonly auth = inject(AuthService); private readonly config = inject(ConfigService);
  readonly projectId = this.route.snapshot.paramMap.get('projectId') ?? ''; readonly executionId = this.route.snapshot.paramMap.get('executionId') ?? '';
  readonly execution = signal<Execution | null>(null); readonly history = signal<Page<History> | null>(null);
  readonly error = signal(''); readonly polling = signal(false); readonly cancelling = signal(false); readonly historyLoading = signal(false);
  readonly isTerminal = computed(() => { const value = this.execution(); return value ? terminal(value.status) : false; });
  readonly snapshot = computed(() => boundedText(this.execution()?.snapshot)); readonly progress = computed(() => boundedText(this.execution()?.progress)); readonly result = computed(() => boundedText(this.execution()?.result));
  private poll?: Subscription;
  constructor() { try { uuid(this.projectId); uuid(this.executionId); this.resume(); this.loadHistory(0); } catch (e) { this.error.set(errorMessage(e)); } }
  resume(): void {
    if (this.polling() || !this.auth.authenticated()) return;
    this.poll?.unsubscribe(); this.error.set(''); this.polling.set(true);
    this.poll = pollExecution(() => this.api.get(this.projectId, this.executionId), this.config.value()?.pollSeconds ?? 120).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: value => this.accept(value), error: e => { this.error.set(errorMessage(e)); this.polling.set(false); }, complete: () => this.polling.set(false),
    });
  }
  private accept(value: Execution): void {
    const previous = this.execution();
    if (previous && (terminal(previous.status) || Date.parse(value.updatedAt) < Date.parse(previous.updatedAt))) return;
    this.execution.set(value);
  }
  cancel(): void {
    if (this.cancelling() || this.isTerminal()) return;
    this.cancelling.set(true); this.poll?.unsubscribe(); this.polling.set(false);
    this.api.cancel(this.projectId, this.executionId).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: result => { this.accept(result); this.cancelling.set(false); this.loadHistory(0); if (!this.isTerminal()) this.resume(); }, error: e => { this.error.set(errorMessage(e)); this.cancelling.set(false); } });
  }
  loadHistory(page: number): void {
    if (this.historyLoading()) return;
    this.historyLoading.set(true);
    this.api.history(this.projectId, this.executionId, page).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: result => { this.history.set(result); this.historyLoading.set(false); }, error: e => { this.error.set(errorMessage(e)); this.historyLoading.set(false); } });
  }
}
