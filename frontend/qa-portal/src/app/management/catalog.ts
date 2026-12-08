import { Component, DestroyRef, ElementRef, ViewChild, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ManagementApi, Page, Resource, ResourceInput, ResourceKind, download, errorMessage, managementPath, uuid } from '../core/api';
import { record } from '../core/config';

export function validEnvironmentUrl(value: string): boolean {
  try { const u = new URL(value); return ['http:', 'https:'].includes(u.protocol) && !u.username && !u.password; } catch { return false; }
}
const required = [Validators.required, Validators.pattern(/[\s\S]*\S[\s\S]*/)];
@Component({
  selector: 'app-catalog', imports: [RouterLink, ReactiveFormsModule], templateUrl: './catalog.html',
})
export class Catalog {
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(ManagementApi);
  private readonly destroy = inject(DestroyRef);
  @ViewChild('deleteDialog') deleteDialog?: ElementRef<HTMLDialogElement>;
  @ViewChild('codeInput') codeInput?: ElementRef<HTMLInputElement>;
  readonly kind: ResourceKind = this.route.snapshot.data['kind'];
  readonly projectId = this.route.snapshot.paramMap.get('projectId') ?? '';
  readonly applicationId = this.route.snapshot.paramMap.get('applicationId') ?? '';
  readonly title = { projects: 'Proyectos', applications: 'Aplicaciones', environments: 'Ambientes', cases: 'Casos de prueba' }[this.kind];
  readonly page = signal<Page<Resource> | null>(null);
  readonly loading = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  readonly context = signal('');
  readonly editing = signal<Resource | null>(null);
  readonly showForm = signal(false);
  readonly deleting = signal<Resource | null>(null);
  readonly importErrors = signal<string[]>([]);
  readonly form = new FormGroup({
    code: new FormControl('', { nonNullable: true, validators: [...required, Validators.maxLength(80)] }),
    name: new FormControl('', { nonNullable: true, validators: [...required, Validators.maxLength(200)] }),
    baseUrl: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(2048)] }),
    instructions: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(8000)] }),
    expectedText: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(1000)] }),
  });
  readonly path = computed(() => {
    const path = managementPath(this.projectId || undefined, this.applicationId || undefined);
    return this.kind === 'cases' || this.kind === 'environments' ? path + '/' + this.kind : path;
  });
  constructor() {
    if (this.kind === 'cases') {
      this.form.controls.instructions.addValidators(required);
      this.form.controls.expectedText.addValidators(required);
    }
    if (this.kind === 'environments') this.form.controls.baseUrl.addValidators(control => validEnvironmentUrl(control.value) ? null : { url: true });
    try {
      if (this.projectId) uuid(this.projectId);
      if (this.applicationId) uuid(this.applicationId);
      const parentPath = this.applicationId ? managementPath(this.projectId, this.applicationId) : this.projectId ? '/management/api/v1/projects/' + this.projectId : '';
      if (parentPath) {
        this.api.get(parentPath, this.applicationId ? 'applications' : 'projects').pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: parent => { this.context.set(parent.name); this.load(); }, error: e => this.error.set(errorMessage(e)) });
      } else this.load();
    } catch (e) { this.error.set(errorMessage(e)); }
  }
  load(index = this.page()?.page ?? 0): void {
    if (this.loading()) return;
    this.loading.set(true); this.error.set('');
    this.api.list(this.path(), this.kind, index).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: page => { this.page.set(page); this.loading.set(false); },
      error: e => { this.error.set(errorMessage(e)); this.loading.set(false); },
    });
  }
  edit(item: Resource | null): void {
    this.editing.set(item); this.showForm.set(true); this.error.set('');
    this.form.reset({ code: item?.code ?? '', name: item?.name ?? '', baseUrl: item?.baseUrl ?? '', instructions: item?.instructions ?? '', expectedText: item?.expectedText ?? '' });
    setTimeout(() => this.codeInput?.nativeElement.focus());
  }
  save(): void {
    this.form.markAllAsTouched();
    if (this.form.invalid || this.busy()) return;
    const v = this.form.getRawValue();
    const input: ResourceInput = { code: v.code.trim() };
    if (this.kind === 'cases') { input.title = v.name.trim(); input.instructions = v.instructions; input.expectedText = v.expectedText; }
    else input.name = v.name.trim();
    if (this.kind === 'environments') input.baseUrl = v.baseUrl.trim();
    this.busy.set(true); this.error.set('');
    this.api.save(this.path(), this.kind, input, this.editing() ?? undefined).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => { this.busy.set(false); this.showForm.set(false); this.notice.set('Cambios guardados por el servidor.'); this.load(); },
      error: e => { this.error.set(errorMessage(e)); this.busy.set(false); },
    });
  }
  reloadEditing(): void {
    const item = this.editing(); if (!item || this.busy()) return;
    this.api.get(this.path() + '/' + item.id, this.kind).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: current => this.edit(current), error: e => this.error.set(errorMessage(e)) });
  }
  confirmDelete(item: Resource): void { this.deleting.set(item); this.deleteDialog?.nativeElement.showModal(); }
  remove(): void {
    const item = this.deleting(); if (!item || this.busy()) return;
    this.busy.set(true);
    this.api.delete(this.path(), item).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => { this.busy.set(false); this.deleteDialog?.nativeElement.close(); this.deleting.set(null); this.notice.set('Recurso eliminado.'); this.load(0); },
      error: e => { this.busy.set(false); this.error.set(errorMessage(e)); this.deleteDialog?.nativeElement.close(); },
    });
  }
  template(): void {
    this.api.template().pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: blob => download(blob, 'plantilla-casos.xlsx'), error: e => this.error.set(errorMessage(e)) });
  }
  upload(event: Event): void {
    const target = event.target;
    if (!(target instanceof HTMLInputElement)) return;
    const file = target.files?.[0]; target.value = '';
    if (!file || this.busy()) return;
    if (!/\.xlsx$/i.test(file.name) || file.size > 5242880 || file.size === 0 ||
      (file.type && !['application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', 'application/octet-stream'].includes(file.type))) {
      this.error.set('Seleccione un archivo .xlsx de hasta 5 MiB. El servidor verificará su contenido.'); return;
    }
    this.busy.set(true); this.error.set(''); this.notice.set('Enviando y validando archivo; aún no hay importación confirmada.'); this.importErrors.set([]);
    this.api.import(this.path(), file).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: count => { this.busy.set(false); this.notice.set(`Importación confirmada: ${count} casos creados.`); this.load(0); },
      error: (e: unknown) => {
        this.busy.set(false); this.notice.set(''); this.error.set(errorMessage(e));
        if (e instanceof HttpErrorResponse && e.status === 422) {
          const body = record(e.error);
          if (Array.isArray(body['errors'])) this.importErrors.set(body['errors'].slice(0, 100).map(value => {
            const row = record(value);
            return `Fila ${typeof row['row'] === 'number' ? row['row'] : '—'}, columna ${typeof row['column'] === 'string' ? row['column'].slice(0, 80) : '—'}: ${typeof row['message'] === 'string' ? row['message'].slice(0, 500) : 'Contenido inválido'}`;
          }));
        }
      },
    });
  }
}
