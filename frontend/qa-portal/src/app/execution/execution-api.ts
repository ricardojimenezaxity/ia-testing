import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, exhaustMap, map, takeUntil, takeWhile, timer } from 'rxjs';
import { integer, pageOf, text, timestamp, uuid } from '../core/api';
import { record } from '../core/config';

export const statuses = ['QUEUED', 'RUNNING', 'CANCEL_REQUESTED', 'COMPLETED', 'CANCELLED', 'ERROR'] as const;
export type Status = typeof statuses[number];
export type Verdict = 'PASSED' | 'FAILED' | 'ERROR' | 'BLOCKED' | null;
export function statusOf(value: unknown): Status {
  for (const status of statuses) if (status === value) return status;
  throw new Error('Estado de ejecución desconocido.');
}
function verdictOf(value: unknown): Verdict {
  if (value == null) return null;
  if (value === 'PASSED' || value === 'FAILED' || value === 'ERROR' || value === 'BLOCKED') return value;
  throw new Error('Veredicto inválido.');
}
export function terminal(status: Status): boolean { return status === 'COMPLETED' || status === 'CANCELLED' || status === 'ERROR'; }
export interface EvidenceRef { id: string; projectId: string; executionId: string; caseId: string; sha256: string; sizeBytes: number; mediaType: 'image/png'; state: 'AVAILABLE' }
export function evidenceOf(value: unknown): EvidenceRef {
  const v = record(value);
  if (v['mediaType'] !== 'image/png' || v['state'] !== 'AVAILABLE' || typeof v['sha256'] !== 'string' || !/^[0-9a-f]{64}$/.test(v['sha256'])) throw new Error('Referencia de evidencia inválida o no disponible.');
  return { id: uuid(v['id']), projectId: uuid(v['projectId']), executionId: uuid(v['executionId']), caseId: uuid(v['caseId']), sha256: v['sha256'], sizeBytes: integer(v['sizeBytes'], 1, 5242880), mediaType: 'image/png', state: 'AVAILABLE' };
}
export interface Execution {
  id: string; projectId: string; applicationId: string; caseId: string; environmentId: string;
  snapshot: Record<string, unknown>; status: Status; verdict: Verdict;
  progress: Record<string, unknown> | null; result: Record<string, unknown> | null;
  evidence: EvidenceRef[]; errorCode: string | null; createdAt: string; updatedAt: string;
  startedAt: string | null; finishedAt: string | null;
}
export function executionOf(value: unknown): Execution {
  const v = record(value);
  if (!Array.isArray(v['evidence']) || v['evidence'].length > 100) throw new Error('Referencias inválidas.');
  const result: Execution = {
    id: uuid(v['id']), projectId: uuid(v['projectId']), applicationId: uuid(v['applicationId']), caseId: uuid(v['caseId']), environmentId: uuid(v['environmentId']),
    snapshot: record(v['snapshot']), status: statusOf(v['status']), verdict: verdictOf(v['verdict']),
    progress: v['progress'] == null ? null : record(v['progress']), result: v['result'] == null ? null : record(v['result']),
    evidence: v['evidence'].map(evidenceOf), errorCode: v['errorCode'] == null ? null : text(v['errorCode'], 200),
    createdAt: timestamp(v['createdAt']), updatedAt: timestamp(v['updatedAt']), startedAt: v['startedAt'] == null ? null : timestamp(v['startedAt']), finishedAt: v['finishedAt'] == null ? null : timestamp(v['finishedAt']),
  };
  if (result.evidence.some(e => e.projectId !== result.projectId || e.executionId !== result.id || e.caseId !== result.caseId)) throw new Error('Evidencia fuera del ámbito de la ejecución.');
  return result;
}
export function boundedText(value: unknown): string { return (JSON.stringify(value, null, 2) ?? 'Sin datos').slice(0, 32000); }
export interface ExecutionRequest { applicationId: string; caseId: string; environmentId: string; expectedCaseRevision?: number }
export interface History { sequence: number; status: Status; verdict: Verdict; detailCode: string | null; createdAt: string }
export function historyOf(value: unknown): History {
  const v = record(value);
  return { sequence: integer(v['sequence'], 1), status: statusOf(v['status']), verdict: verdictOf(v['verdict']), detailCode: v['detailCode'] == null ? null : text(v['detailCode'], 200), createdAt: timestamp(v['createdAt']) };
}
export function pollExecution(read: () => Observable<Execution>, seconds: number): Observable<Execution> {
  return timer(0, 2000).pipe(exhaustMap(read), takeWhile(value => !terminal(value.status), true), takeUntil(timer(seconds * 1000)));
}
@Injectable({ providedIn: 'root' })
export class ExecutionApi {
  private readonly http = inject(HttpClient);
  path(projectId: string): string { return '/execution/api/v1/projects/' + uuid(projectId) + '/executions'; }
  private scoped(value: unknown, projectId: string, id?: string): Execution {
    const execution = executionOf(value);
    if (execution.projectId !== projectId || (id && execution.id !== id)) throw new Error('Ejecución fuera del ámbito solicitado.');
    return execution;
  }
  list(projectId: string, page = 0, status = '') {
    const params: Record<string, string | number> = { page, size: 20 }; if (status) params['status'] = statusOf(status);
    return this.http.get<unknown>(this.path(projectId), { params }).pipe(map(v => pageOf(v, item => this.scoped(item, projectId))));
  }
  get(projectId: string, id: string) { return this.http.get<unknown>(this.path(projectId) + '/' + uuid(id)).pipe(map(v => this.scoped(v, projectId, id))); }
  create(projectId: string, request: ExecutionRequest, key: string) {
    return this.http.post<unknown>(this.path(projectId), request, { headers: { 'Idempotency-Key': key } }).pipe(map(v => this.scoped(v, projectId)));
  }
  cancel(projectId: string, id: string) { return this.http.post<unknown>(this.path(projectId) + '/' + uuid(id) + '/cancel', null).pipe(map(v => this.scoped(v, projectId, id))); }
  history(projectId: string, id: string, page = 0) {
    return this.http.get<unknown>(this.path(projectId) + '/' + uuid(id) + '/history', { params: { page, size: 20 } }).pipe(map(v => pageOf(v, historyOf)));
  }
}
