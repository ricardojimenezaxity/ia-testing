import { Component, DestroyRef, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Page, errorMessage, uuid } from '../core/api';
import { Execution, ExecutionApi, statuses } from './execution-api';

@Component({ selector: 'app-execution-list', imports: [RouterLink, ReactiveFormsModule], template: `
  <nav class="breadcrumbs" aria-label="Ruta de navegación"><a routerLink="/projects">Proyectos</a><span>/</span><a [routerLink]="['/projects', projectId, 'applications']">Aplicaciones</a><span>/</span><span>Ejecuciones</span></nav>
  <header class="page-header"><div><p class="eyebrow">SEGUIMIENTO</p><h1>Ejecuciones del proyecto</h1><p>Estado y veredicto son independientes.</p></div><span class="badge">MOCK</span></header>
  <p class="alert">Modelo simulado · Sin estadísticas fabricadas. La cancelación requiere confirmación del servidor.</p>
  @if (error()) { <p role="alert" class="alert error">{{error()}}</p> }
  <section class="card"><div class="section-heading"><label>Filtrar por estado<select [formControl]="filter"> <option value="">Todos</option>@for (status of statuses; track status) { <option [value]="status">{{status}}</option> }</select></label><button (click)="load(0)" [disabled]="loading()">Consultar</button></div>
  @if (loading()) { <p role="status">Cargando; los datos previos pueden estar desactualizados.</p> }
  @if (page(); as result) {
  <div class="table-wrap"><table><thead><tr><th>Creada</th><th>Identificador</th><th>Estado</th><th>Veredicto</th><th>Detalle</th></tr></thead><tbody>@for (item of result.items; track item.id) { <tr><td>{{item.createdAt}}</td><td class="mono">{{item.id}}</td><td><span class="badge">{{item.status}}</span></td><td>{{item.verdict || 'Sin veredicto'}}</td><td><a [routerLink]="['/projects',projectId,'executions',item.id]">Ver ejecución</a></td></tr> }</tbody></table></div>
  @if (!result.items.length) { <p class="empty">No hay ejecuciones para esta consulta. Solicítelas desde un caso de prueba.</p> }
  <footer class="pagination"><span>{{result.totalElements}} ejecuciones · página {{result.page + 1}} de {{result.totalPages || 1}} · orden createdAt, id</span><div class="actions"><button class="secondary" (click)="load(result.page - 1)" [disabled]="loading() || result.page === 0">Anterior</button><button class="secondary" (click)="load(result.page + 1)" [disabled]="loading() || result.page + 1 >= result.totalPages">Siguiente</button></div></footer>
  }</section>
` })
export class ExecutionList {
  private readonly route = inject(ActivatedRoute); private readonly api = inject(ExecutionApi); private readonly destroy = inject(DestroyRef);
  readonly projectId = this.route.snapshot.paramMap.get('projectId') ?? '';
  readonly statuses = statuses; readonly filter = new FormControl('', { nonNullable: true });
  readonly page = signal<Page<Execution> | null>(null); readonly loading = signal(false); readonly error = signal('');
  constructor() { try { uuid(this.projectId); this.load(0); } catch (e) { this.error.set(errorMessage(e)); } }
  load(index: number): void {
    if (this.loading()) return; this.loading.set(true); this.error.set('');
    this.api.list(this.projectId, index, this.filter.value).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: page => { this.page.set(page); this.loading.set(false); }, error: e => { this.error.set(errorMessage(e)); this.loading.set(false); } });
  }
}
