import { Component, DestroyRef, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin } from 'rxjs';
import { ManagementApi, Page, Resource, errorMessage, managementPath, uuidPattern } from '../core/api';
import { ExecutionApi, ExecutionRequest } from './execution-api';

export class ExecutionIntent {
  private current?: { fingerprint: string; key: string; request: ExecutionRequest };
  prepare(request: ExecutionRequest) {
    const fingerprint = JSON.stringify(request);
    if (this.current && fingerprint !== this.current.fingerprint) throw new Error('La solicitud anterior tiene resultado incierto. Compruebe las ejecuciones antes de cambiar el ambiente.');
    this.current ??= { fingerprint, key: crypto.randomUUID(), request: { ...request } };
    return this.current;
  }
  clear(): void { this.current = undefined; }
}
@Component({ selector: 'app-run-case', imports: [ReactiveFormsModule, RouterLink], template: `
  <nav class="breadcrumbs" aria-label="Ruta de navegación"><a routerLink="/projects">Proyectos</a><span>/</span><a [routerLink]="['/projects',projectId,'applications',applicationId,'cases']">Casos</a><span>/</span><span>Solicitar ejecución</span></nav>
  <header class="page-header"><div><p class="eyebrow">EJECUCIÓN INDIVIDUAL</p><h1>{{testCase()?.name || 'Solicitar ejecución'}}</h1><p>Un caso · un ambiente · sin reintentos automáticos</p></div><span class="badge">MOCK</span></header>
  <p class="alert">Modelo simulado. Este recorrido no acredita una validación con IA real.</p>
  @if (error()) { <p role="alert" class="alert error">{{error()}}</p> }
  @if (testCase(); as item) { <section class="card"><h2>Definición actual · revisión {{item.revision}}</h2><h3>Instrucciones</h3><pre>{{item.instructions}}</pre><h3>Resultado esperado</h3><pre>{{item.expectedText}}</pre></section> }
  <section class="card"><h2>Ambiente de la misma aplicación</h2>
  <form [formGroup]="form" (ngSubmit)="submit()"><label>Ambiente<select formControlName="environmentId" required><option value="">Seleccione un ambiente</option>@for (environment of environments()?.items ?? []; track environment.id) { <option [value]="environment.id">{{environment.code}} — {{environment.name}}</option> }</select></label>
  @if (environments(); as page) { <div class="pagination"><span>Página {{page.page + 1}} de {{page.totalPages || 1}} · {{page.totalElements}} ambientes</span><div class="actions"><button type="button" class="secondary" (click)="loadEnvironments(page.page - 1)" [disabled]="page.page === 0 || busy() || uncertain() || loading()">Anterior</button><button type="button" class="secondary" (click)="loadEnvironments(page.page + 1)" [disabled]="page.page + 1 >= page.totalPages || busy() || uncertain() || loading()">Siguiente</button></div></div> }
  @if (loading()) { <p role="status">Cargando ambientes…</p> }
  @if (uncertain()) { <p role="status" class="alert">Resultado de solicitud no confirmado. No se repetirá automáticamente. Repetir usa la misma clave idempotente y el mismo cuerpo.</p><a [routerLink]="['/projects',projectId,'executions']">Comprobar ejecuciones antes de continuar</a> }
  <div class="actions"><button [disabled]="busy() || !testCase() || form.invalid">{{busy() ? 'Solicitando…' : uncertain() ? 'Repetir explícitamente la misma solicitud' : 'Solicitar ejecución'}}</button></div></form></section>
` })
export class RunCase {
  private readonly route = inject(ActivatedRoute); private readonly router = inject(Router);
  private readonly management = inject(ManagementApi); private readonly api = inject(ExecutionApi); private readonly destroy = inject(DestroyRef);
  readonly projectId = this.route.snapshot.paramMap.get('projectId') ?? '';
  readonly applicationId = this.route.snapshot.paramMap.get('applicationId') ?? '';
  readonly caseId = this.route.snapshot.paramMap.get('caseId') ?? '';
  readonly testCase = signal<Resource | null>(null); readonly environments = signal<Page<Resource> | null>(null);
  readonly busy = signal(false); readonly loading = signal(false); readonly uncertain = signal(false); readonly error = signal('');
  readonly form = new FormGroup({ environmentId: new FormControl('', { nonNullable: true, validators: [Validators.required, Validators.pattern(uuidPattern)] }) });
  private readonly intent = new ExecutionIntent();
  constructor() {
    try {
      const path = managementPath(this.projectId, this.applicationId);
      forkJoin({ application: this.management.get(path, 'applications'), testCase: this.management.get(path + '/cases/' + this.caseId, 'cases') }).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: result => { this.testCase.set(result.testCase); this.loadEnvironments(0); }, error: e => this.error.set(errorMessage(e)) });
    } catch (e) { this.error.set(errorMessage(e)); }
  }
  loadEnvironments(page: number): void {
    if (this.loading() || this.uncertain()) return;
    this.loading.set(true); this.form.controls.environmentId.setValue('');
    this.management.list(managementPath(this.projectId, this.applicationId) + '/environments', 'environments', page).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: result => { this.environments.set(result); this.loading.set(false); }, error: e => { this.error.set(errorMessage(e)); this.loading.set(false); } });
  }
  submit(): void {
    const item = this.testCase(); if (this.busy() || this.form.invalid || !item) return;
    try {
      const intent = this.intent.prepare({ applicationId: this.applicationId, caseId: this.caseId, environmentId: this.form.getRawValue().environmentId, expectedCaseRevision: item.revision });
      this.busy.set(true); this.error.set('');
      this.api.create(this.projectId, intent.request, intent.key).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: result => { this.busy.set(false); this.intent.clear(); void this.router.navigate(['/projects', this.projectId, 'executions', result.id]); }, error: e => { this.busy.set(false); this.uncertain.set(true); this.form.controls.environmentId.disable(); this.error.set(errorMessage(e)); } });
    } catch (e) { this.error.set(errorMessage(e)); }
  }
}
