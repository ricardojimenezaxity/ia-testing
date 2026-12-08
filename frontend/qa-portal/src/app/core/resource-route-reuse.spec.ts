import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { RouteReuseStrategy, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { signal } from '@angular/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { routes } from '../app.routes';
import { ResourceRouteReuseStrategy } from './resource-route-reuse';
import { AuthService } from './auth';
import { ConfigService } from './config';
import { Catalog } from '../management/catalog';
import { RunCase } from '../execution/run-case';
import { ExecutionList } from '../execution/execution-list';
import { ExecutionDetail } from '../execution/execution-detail';

const p1 = '11111111-1111-4111-8111-111111111111';
const p2 = '22222222-2222-4222-8222-222222222222';
const a1 = '33333333-3333-4333-8333-333333333333';
const a2 = '44444444-4444-4444-8444-444444444444';
const c1 = '55555555-5555-4555-8555-555555555555';
const c2 = '66666666-6666-4666-8666-666666666666';
const named = (id: string, name = 'Recurso nuevo') => ({ id, code: 'QA', name, lockVersion: 0, createdAt: '2026-12-07T00:00:00Z' });
const page = (items: unknown[] = []) => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: items.length ? 1 : 0 });
const management = (project: string, app?: string) => `/management/api/v1/projects/${project}/applications${app ? '/' + app : ''}`;
const detail = (project: string, id: string) => `/execution/api/v1/projects/${project}/executions/${id}`;
const execution = (projectId: string, id: string) => ({ ...named(id), projectId, applicationId: a2, caseId: c2, environmentId: a1, snapshot: { instructions: 'Snapshot nuevo' }, status: 'COMPLETED', verdict: 'FAILED', progress: null, result: null, evidence: [], errorCode: null, updatedAt: '2026-12-07T00:00:00Z', startedAt: null, finishedAt: null });

describe('Navegación autenticada entre identidades de la misma routeConfig', () => {
  let backend: HttpTestingController; let harness: RouterTestingHarness;
  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideRouter(routes), { provide: RouteReuseStrategy, useClass: ResourceRouteReuseStrategy }, provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { authenticated: signal(true) } },
      { provide: ConfigService, useValue: { value: signal({ pollSeconds: 120 }) } },
    ] });
    backend = TestBed.inject(HttpTestingController); harness = await RouterTestingHarness.create();
  });
  afterEach(() => { try { backend.verify(); } finally { TestBed.resetTestingModule(); vi.useRealTimers(); } });

  it('Catalog cambia proyecto, cancela lista vieja y envía create solo al padre nuevo; query conserva instancia', async () => {
    const old = await harness.navigateByUrl(`/projects/${p1}/applications`, Catalog);
    backend.expectOne(`/management/api/v1/projects/${p1}`).flush(named(p1));
    const pending = backend.expectOne(management(p1) + '?page=0&size=20');
    const current = await harness.navigateByUrl(`/projects/${p2}/applications`, Catalog);
    expect(current).not.toBe(old); expect(pending.cancelled).toBe(true);
    expect(() => pending.flush(page([{ ...named(a1, 'Obsoleto'), projectId: p1 }]))).toThrow();
    backend.expectOne(`/management/api/v1/projects/${p2}`).flush(named(p2));
    backend.expectOne(management(p2) + '?page=0&size=20').flush(page());
    current.edit(null); current.form.patchValue({ code: 'NEW', name: 'Aplicación nueva' }); current.save();
    const create = backend.expectOne(management(p2)); expect(create.request.method).toBe('POST');
    create.flush({ ...named(a2), projectId: p2 }, { status: 201, statusText: 'Created' });
    backend.expectOne(management(p2) + '?page=0&size=20').flush(page([{ ...named(a2), projectId: p2 }]));
    const same = await harness.navigateByUrl(`/projects/${p2}/applications?view=compact`, Catalog);
    expect(same).toBe(current); expect(current.page()?.items[0].id).toBe(a2); expect(current.context()).not.toBe('Obsoleto');
  });

  for (const kind of ['cases', 'environments'] as const) {
    it(`Catalog ${kind} cambia aplicación sin datos ni solicitudes del padre previo`, async () => {
      const old = await harness.navigateByUrl(`/projects/${p1}/applications/${a1}/${kind}`, Catalog);
      const pending = backend.expectOne(management(p1, a1));
      const current = await harness.navigateByUrl(`/projects/${p2}/applications/${a2}/${kind}`, Catalog);
      expect(current).not.toBe(old); expect(pending.cancelled).toBe(true);
      backend.expectOne(management(p2, a2)).flush({ ...named(a2), projectId: p2 });
      backend.expectOne(management(p2, a2) + '/' + kind + '?page=0&size=20').flush(page());
      expect(current.projectId).toBe(p2); expect(current.applicationId).toBe(a2); expect(current.page()?.items).toEqual([]);
    });
  }

  it('RunCase cambia caso de la misma configuración y cancela ambos GET previos', async () => {
    const base = `/projects/${p1}/applications/${a1}/cases/`;
    const old = await harness.navigateByUrl(base + c1 + '/run', RunCase);
    const oldApp = backend.expectOne(management(p1, a1)); const oldCase = backend.expectOne(management(p1, a1) + '/cases/' + c1);
    const current = await harness.navigateByUrl(base + c2 + '/run', RunCase);
    expect(current).not.toBe(old); expect(oldApp.cancelled).toBe(true); expect(oldCase.cancelled).toBe(true);
    backend.expectOne(management(p1, a1)).flush({ ...named(a1), projectId: p1 });
    backend.expectOne(management(p1, a1) + '/cases/' + c2).flush({ ...named(c2), applicationId: a1, title: 'Caso nuevo', instructions: 'Nuevas instrucciones', expectedText: 'Resultado nuevo', revision: 2 });
    backend.expectOne(management(p1, a1) + '/environments?page=0&size=20').flush(page([{ ...named(a2), applicationId: a1, baseUrl: 'https://example.invalid' }]));
    current.form.controls.environmentId.setValue(a2); current.submit();
    const submit = backend.expectOne(`/execution/api/v1/projects/${p1}/executions`);
    expect(submit.request.body.caseId).toBe(c2); expect(submit.request.body.expectedCaseRevision).toBe(2);
    submit.flush({}, { status: 502, statusText: 'Uncertain' });
    expect(current.uncertain()).toBe(true); expect(current.testCase()?.id).toBe(c2);
  });

  it('ExecutionList cambia proyecto y no acepta página anterior pendiente', async () => {
    const old = await harness.navigateByUrl(`/projects/${p1}/executions`, ExecutionList);
    const pending = backend.expectOne(`/execution/api/v1/projects/${p1}/executions?page=0&size=20`);
    const current = await harness.navigateByUrl(`/projects/${p2}/executions`, ExecutionList);
    expect(current).not.toBe(old); expect(pending.cancelled).toBe(true);
    backend.expectOne(`/execution/api/v1/projects/${p2}/executions?page=0&size=20`).flush(page([execution(p2, c2)]));
    expect(current.page()?.items[0].projectId).toBe(p2);
  });

  it('ExecutionDetail cancela polling e historial al cambiar ejecución y solicita cancelación solo al ID nuevo', async () => {
    const old = await harness.navigateByUrl(`/projects/${p1}/executions/${c1}`, ExecutionDetail);
    await new Promise(resolve => setTimeout(resolve, 5));
    const oldRead = backend.expectOne(detail(p1, c1)); const oldHistory = backend.expectOne(detail(p1, c1) + '/history?page=0&size=20');
    const current = await harness.navigateByUrl(`/projects/${p2}/executions/${c2}`, ExecutionDetail);
    expect(current).not.toBe(old); expect(oldRead.cancelled).toBe(true); expect(oldHistory.cancelled).toBe(true);
    await new Promise(resolve => setTimeout(resolve, 5));
    backend.expectOne(detail(p2, c2)).flush({ ...execution(p2, c2), status: 'RUNNING', verdict: null });
    backend.expectOne(detail(p2, c2) + '/history?page=0&size=20').flush(page());
    current.cancel(); backend.expectOne(detail(p2, c2) + '/cancel').flush(execution(p2, c2));
    backend.expectOne(detail(p2, c2) + '/history?page=0&size=20').flush(page());
    expect(current.execution()?.id).toBe(c2); expect(current.execution()?.verdict).toBe('FAILED');
    harness.detectChanges(); expect(harness.routeNativeElement?.textContent).toContain('Snapshot nuevo');
    expect(harness.routeNativeElement?.textContent).not.toContain(c1);
  });
});
