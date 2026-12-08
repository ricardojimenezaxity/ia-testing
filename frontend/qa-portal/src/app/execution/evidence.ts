import { Component, DestroyRef, Injectable, inject, input, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { map, switchMap } from 'rxjs';
import { EvidenceRef, evidenceOf } from './execution-api';
import { errorMessage, uuid } from '../core/api';

export function validatePng(blob: Blob, expectedSize: number): Blob {
  if (blob.type !== 'image/png' || blob.size < 1 || blob.size > 5242880 || blob.size !== expectedSize) throw new Error('Contenido de evidencia inválido: se requiere PNG de hasta 5 MiB con el tamaño informado.');
  return blob;
}
@Injectable({ providedIn: 'root' })
export class EvidenceApi {
  private readonly http = inject(HttpClient);
  load(reference: EvidenceRef) {
    const path = '/evidence/api/v1/projects/' + uuid(reference.projectId) + '/executions/' + uuid(reference.executionId) + '/evidences/' + uuid(reference.id);
    return this.http.get<unknown>(path).pipe(map(evidenceOf), switchMap(metadata => {
      if (metadata.id !== reference.id || metadata.projectId !== reference.projectId || metadata.executionId !== reference.executionId || metadata.caseId !== reference.caseId || metadata.sha256 !== reference.sha256 || metadata.sizeBytes !== reference.sizeBytes) throw new Error('Metadatos de evidencia inconsistentes.');
      return this.http.get(path + '/content', { responseType: 'blob' }).pipe(map(blob => validatePng(blob, metadata.sizeBytes)));
    }));
  }
}
@Component({ selector: 'app-evidence', template: `
  <div class="card"><p>PNG · {{reference().sizeBytes}} bytes · {{reference().state}}</p>
  <button class="secondary" (click)="load()" [disabled]="busy()">{{busy() ? 'Cargando…' : 'Ver evidencia autorizada'}}</button>
  @if (error()) { <p role="alert">{{error()}}</p> }
  @if (url()) { <button class="secondary" (click)="clear()">Ocultar y liberar</button><img [src]="url()" alt="Captura de la ejecución" loading="lazy"> }</div>
` })
export class Evidence {
  readonly reference = input.required<EvidenceRef>();
  private readonly api = inject(EvidenceApi);
  private readonly destroy = inject(DestroyRef);
  readonly url = signal(''); readonly error = signal(''); readonly busy = signal(false);
  constructor() { this.destroy.onDestroy(() => this.clear()); }
  clear(): void { if (this.url()) URL.revokeObjectURL(this.url()); this.url.set(''); }
  load(): void {
    if (this.busy()) return;
    this.busy.set(true); this.error.set(''); this.clear();
    this.api.load(this.reference()).pipe(takeUntilDestroyed(this.destroy)).subscribe({ next: blob => { this.url.set(URL.createObjectURL(blob)); this.busy.set(false); }, error: e => { this.error.set(errorMessage(e)); this.busy.set(false); } });
  }
}
