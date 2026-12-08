import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { map } from 'rxjs';
import { record } from './config';

export const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export function uuid(value: unknown): string {
  if (typeof value !== 'string' || !uuidPattern.test(value)) throw new Error('Identificador inválido.');
  return value;
}
export function text(value: unknown, max = 8000): string {
  if (typeof value !== 'string' || value.length > max) throw new Error('Respuesta inválida del servidor.');
  return value;
}
export function integer(value: unknown, min = 0, max = Number.MAX_SAFE_INTEGER): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < min || value > max) throw new Error('Respuesta numérica inválida.');
  return value;
}
export function timestamp(value: unknown): string {
  const v = text(value, 40);
  if (!Number.isFinite(Date.parse(v))) throw new Error('Fecha inválida del servidor.');
  return v;
}
export interface Page<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number }
export function pageOf<T>(value: unknown, parse: (item: unknown) => T): Page<T> {
  const v = record(value);
  const size = integer(v['size'], 1, 100);
  if (!Array.isArray(v['items']) || v['items'].length > size) throw new Error('Página inválida.');
  return { items: v['items'].map(parse), page: integer(v['page']), size, totalElements: integer(v['totalElements']), totalPages: integer(v['totalPages']) };
}
export type ResourceKind = 'projects' | 'applications' | 'environments' | 'cases';
export interface Resource {
  id: string; code: string; name: string; lockVersion: number; createdAt: string;
  projectId?: string; applicationId?: string; baseUrl?: string;
  title?: string; instructions?: string; expectedText?: string; revision?: number;
}
export function resourceOf(kind: ResourceKind, value: unknown): Resource {
  const v = record(value);
  const result: Resource = { id: uuid(v['id']), code: text(v['code'], 80), name: text(v[kind === 'cases' ? 'title' : 'name'], 200), lockVersion: integer(v['lockVersion']), createdAt: timestamp(v['createdAt']) };
  if (kind === 'applications') result.projectId = uuid(v['projectId']);
  if (kind === 'environments' || kind === 'cases') result.applicationId = uuid(v['applicationId']);
  if (kind === 'environments') result.baseUrl = text(v['baseUrl'], 2048);
  if (kind === 'cases') {
    result.title = result.name; result.instructions = text(v['instructions']);
    result.expectedText = text(v['expectedText'], 1000); result.revision = integer(v['revision'], 1);
  }
  return result;
}
export function managementPath(projectId?: string, applicationId?: string): string {
  let path = '/management/api/v1/projects';
  if (projectId) path += '/' + uuid(projectId) + '/applications';
  if (applicationId) path += '/' + uuid(applicationId);
  return path;
}
export function errorMessage(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) return error instanceof Error ? error.message : 'No fue posible completar la operación.';
  const messages: Record<number, string> = { 0: 'Sin conexión. La operación podría haber sido recibida; compruebe antes de repetir.', 401: 'Sesión expirada. Inicie sesión nuevamente.', 403: 'Acceso denegado por la API.', 404: 'Recurso no encontrado en este ámbito.', 409: 'Conflicto de versión, código o dependencias. Recargue antes de volver a editar.', 413: 'Archivo demasiado grande.', 415: 'Formato no admitido.', 422: 'El servidor rechazó el contenido. No se realizó la importación.' };
  let detail = '';
  if (error.status >= 400 && error.status < 500 && error.status !== 401 && error.status !== 403 && error.error && typeof error.error === 'object') {
    const v = record(error.error);
    if (typeof v['detail'] === 'string') detail = v['detail'].slice(0, 1500);
  }
  const correlation = error.headers.get('X-Correlation-ID');
  return (messages[error.status] ?? 'Error del servicio. Intente consultar de nuevo.') + (detail ? ' ' + detail : '') + (correlation && uuidPattern.test(correlation) ? ' Referencia: ' + correlation : '');
}
export interface ResourceInput { code: string; name?: string; title?: string; baseUrl?: string; instructions?: string; expectedText?: string; lockVersion?: number }
@Injectable({ providedIn: 'root' })
export class ManagementApi {
  private readonly http = inject(HttpClient);
  list(path: string, kind: ResourceKind, page = 0) {
    return this.http.get<unknown>(path, { params: { page, size: 20 } }).pipe(map(v => pageOf(v, item => this.scoped(path, kind, item))));
  }
  private scoped(path: string, kind: ResourceKind, value: unknown): Resource {
    const item = resourceOf(kind, value);
    const projectId = path.match(/\/projects\/([^/]+)/)?.[1];
    const applicationId = path.match(/\/applications\/([^/]+)/)?.[1];
    if (kind === 'applications' && item.projectId !== projectId) throw new Error('Aplicación fuera del proyecto solicitado.');
    if ((kind === 'environments' || kind === 'cases') && item.applicationId !== applicationId) throw new Error('Recurso fuera de la aplicación solicitada.');
    return item;
  }
  get(path: string, kind: ResourceKind) {
    return this.http.get<unknown>(path).pipe(map(v => {
      const item = this.scoped(path, kind, v);
      if (item.id !== path.split('/').pop()) throw new Error('Recurso distinto al solicitado.');
      return item;
    }));
  }
  save(path: string, kind: ResourceKind, input: ResourceInput, existing?: Resource) {
    const request = existing ? this.http.put<unknown>(path + '/' + uuid(existing.id), { ...input, lockVersion: existing.lockVersion }) : this.http.post<unknown>(path, input);
    return request.pipe(map(v => resourceOf(kind, v)));
  }
  delete(path: string, resource: Resource) {
    return this.http.delete<void>(path + '/' + uuid(resource.id), { params: new HttpParams().set('lockVersion', resource.lockVersion) });
  }
  template() { return this.http.get('/management/api/v1/case-import-template', { responseType: 'blob' }); }
  import(path: string, file: File) {
    const data = new FormData(); data.append('file', file);
    return this.http.post<unknown>(path + '/import', data, { observe: 'response' }).pipe(map(response => {
      if (response.status !== 201) throw new Error('El servidor no confirmó la importación.');
      const v = record(response.body); const importedCount = integer(v['importedCount'], 1, 1000);
      if (!Array.isArray(v['caseIds']) || v['caseIds'].length !== importedCount) throw new Error('Confirmación de importación inválida.');
      v['caseIds'].forEach(uuid); return importedCount;
    }));
  }
}
export function download(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob); const anchor = document.createElement('a');
  anchor.href = url; anchor.download = filename; anchor.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
