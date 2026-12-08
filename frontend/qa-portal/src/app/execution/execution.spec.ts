import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { Subject, firstValueFrom, of } from 'rxjs';
import { AuthService } from '../core/auth';
import { ConfigService } from '../core/config';
import { ExecutionApi, Execution, EvidenceRef, boundedText, executionOf, pollExecution } from './execution-api';
import { ExecutionIntent } from './run-case';
import { Evidence, EvidenceApi, validatePng } from './evidence';
import { ExecutionDetail } from './execution-detail';

const id = '11111111-1111-4111-8111-111111111111';
const execution: Execution = { id, projectId: id, applicationId: id, caseId: id, environmentId: id, snapshot: { instructions: '<script>alert(1)</script>' }, status: 'RUNNING', verdict: null, progress: { sequence: 1, stage: 'RUNNING' }, result: null, evidence: [], errorCode: null, createdAt: '2026-12-07T00:00:00Z', updatedAt: '2026-12-07T00:00:00Z', startedAt: null, finishedAt: null };
const reference: EvidenceRef = { id, projectId: id, executionId: id, caseId: id, sha256: 'a'.repeat(64), sizeBytes: 3, mediaType: 'image/png', state: 'AVAILABLE' };
describe('Ejecuciones: estado real e intención idempotente', () => {
  afterEach(() => vi.useRealTimers());
  it('conserva clave y cuerpo en un reintento explícito, no acepta otra intención incierta', () => {
    const intent = new ExecutionIntent(); const request = { applicationId: id, caseId: id, environmentId: id, expectedCaseRevision: 1 };
    const first = intent.prepare(request); expect(intent.prepare(request).key).toBe(first.key);
    expect(() => intent.prepare({ ...request, expectedCaseRevision: 2 })).toThrow('incierto');
    intent.clear(); expect(intent.prepare(request).key).not.toBe(first.key);
  });
  it('polling se detiene en terminal sin modificar el veredicto', async () => {
    vi.useFakeTimers(); const read = vi.fn().mockReturnValueOnce(of(execution)).mockReturnValueOnce(of({ ...execution, status: 'COMPLETED', verdict: 'FAILED' }));
    const values: Execution[] = []; let complete = false;
    pollExecution(read, 120).subscribe({ next: value => values.push(value), complete: () => { complete = true; } });
    await vi.advanceTimersByTimeAsync(10000); expect(read).toHaveBeenCalledTimes(2); expect(complete).toBe(true); expect(values[1].verdict).toBe('FAILED');
  });
  it('polling pausa en límite sin inventar ERROR ni cancelar ejecución', async () => {
    vi.useFakeTimers(); const values: Execution[] = []; let complete = false;
    pollExecution(() => of(execution), 10).subscribe({ next: value => values.push(value), complete: () => { complete = true; } });
    await vi.advanceTimersByTimeAsync(20000); expect(complete).toBe(true); expect(values.every(value => value.status === 'RUNNING')).toBe(true);
  });
  it('no solapa consultas lentas y deja de consultar al cancelar la suscripción', async () => {
    vi.useFakeTimers(); const pending = new Subject<Execution>(); const read = vi.fn(() => pending);
    const subscription = pollExecution(read, 120).subscribe();
    await vi.advanceTimersByTimeAsync(9000); expect(read).toHaveBeenCalledTimes(1);
    pending.next(execution); pending.complete();
    await vi.advanceTimersByTimeAsync(1000); expect(read).toHaveBeenCalledTimes(2);
    subscription.unsubscribe(); await vi.advanceTimersByTimeAsync(10000); expect(read).toHaveBeenCalledTimes(2);
  });
  it('rechaza estado desconocido, IDs corruptos y evidencia fuera de ámbito', () => {
    expect(() => executionOf({ ...execution, status: 'SUCCESS' })).toThrow();
    expect(() => executionOf({ ...execution, id: 'not-id' })).toThrow();
    expect(() => executionOf({ ...execution, evidence: [{ ...reference, projectId: '22222222-2222-4222-8222-222222222222' }] })).toThrow();
    expect(boundedText('x'.repeat(40000)).length).toBe(32000);
  });
});

describe('HTTP Execution y cancelación veraz', () => {
  let backend: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: AuthService, useValue: { authenticated: signal(true) } }, { provide: ConfigService, useValue: { value: signal({ pollSeconds: 120 }) } }, { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ projectId: id, executionId: id }) } } }] });
    backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => { backend.verify(); vi.useRealTimers(); });
  it('POST conserva cabecera idempotente y precondición de revisión', async () => {
    const api = TestBed.inject(ExecutionApi); const promise = firstValueFrom(api.create(id, { applicationId: id, caseId: id, environmentId: id, expectedCaseRevision: 4 }, 'same-intent'));
    const request = backend.expectOne(api.path(id)); expect(request.request.headers.get('Idempotency-Key')).toBe('same-intent'); expect(request.request.body.expectedCaseRevision).toBe(4); request.flush(execution, { status: 202, statusText: 'Accepted' }); expect((await promise).status).toBe('RUNNING');
  });
  it('cancel no afirma CANCELLED y conserva el snapshot escapado', async () => {
    vi.useFakeTimers(); const fixture = TestBed.createComponent(ExecutionDetail); fixture.detectChanges(); await vi.advanceTimersByTimeAsync(0);
    backend.expectOne(`/execution/api/v1/projects/${id}/executions/${id}`).flush(execution);
    backend.expectOne(`/execution/api/v1/projects/${id}/executions/${id}/history?page=0&size=20`).flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }); fixture.detectChanges();
    const element: HTMLElement = fixture.nativeElement; expect(element.textContent).toContain('<script>alert(1)</script>'); expect(element.querySelector('script')).toBeNull();
    fixture.componentInstance.cancel(); backend.expectOne(`/execution/api/v1/projects/${id}/executions/${id}/cancel`).flush({ ...execution, status: 'CANCEL_REQUESTED' }, { status: 202, statusText: 'Accepted' });
    backend.expectOne(`/execution/api/v1/projects/${id}/executions/${id}/history?page=0&size=20`).flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    expect(fixture.componentInstance.execution()?.status).toBe('CANCEL_REQUESTED'); fixture.destroy(); await vi.advanceTimersByTimeAsync(10000); backend.expectNone(`/execution/api/v1/projects/${id}/executions/${id}`);
  });
});

@Component({ imports: [Evidence], template: '<app-evidence [reference]="reference" />' })
class EvidenceHost { readonly reference = reference; }
describe('Custodia y liberación de evidencias', () => {
  let backend: HttpTestingController;
  beforeEach(() => { TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] }); backend = TestBed.inject(HttpTestingController); });
  afterEach(() => { backend.verify(); vi.restoreAllMocks(); });
  it('no admite MIME activo ni tamaño discrepante', () => {
    expect(() => validatePng(new Blob(['svg'], { type: 'image/svg+xml' }), 3)).toThrow(); expect(() => validatePng(new Blob(['png'], { type: 'image/png' }), 4)).toThrow();
  });
  it('requiere metadatos AVAILABLE antes de pedir bytes', async () => {
    const result = firstValueFrom(TestBed.inject(EvidenceApi).load(reference)); const rejected = expect(result).rejects.toThrow('no disponible');
    backend.expectOne(`/evidence/api/v1/projects/${id}/executions/${id}/evidences/${id}`).flush({ ...reference, state: 'PENDING' }); await rejected;
    backend.expectNone(`/evidence/api/v1/projects/${id}/executions/${id}/evidences/${id}/content`);
  });
  it('carga bajo demanda y revoca objectURL al destruir componente', () => {
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:test-only'); const revoke = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    const fixture = TestBed.createComponent(EvidenceHost); fixture.detectChanges(); backend.expectNone(() => true);
    const element: HTMLElement = fixture.nativeElement; element.querySelector('button')?.click();
    backend.expectOne(`/evidence/api/v1/projects/${id}/executions/${id}/evidences/${id}`).flush(reference);
    backend.expectOne(`/evidence/api/v1/projects/${id}/executions/${id}/evidences/${id}/content`).flush(new Blob(['png'], { type: 'image/png' })); fixture.detectChanges();
    expect(element.querySelector('img')?.getAttribute('loading')).toBe('lazy'); fixture.destroy(); expect(revoke).toHaveBeenCalledWith('blob:test-only');
  });
});
