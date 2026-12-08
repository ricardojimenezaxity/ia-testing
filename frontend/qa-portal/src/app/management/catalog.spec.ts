import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { firstValueFrom } from 'rxjs';
import { ManagementApi, resourceOf } from '../core/api';
import { Catalog, validEnvironmentUrl } from './catalog';

const id = '11111111-1111-4111-8111-111111111111';
const resource = { id, code: 'QA', name: '<img src=x onerror=alert(1)>', lockVersion: 3, createdAt: '2026-12-07T00:00:00Z' };
describe('Contratos Management y formulario accesible', () => {
  let api: ManagementApi; let backend: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: ActivatedRoute, useValue: { snapshot: { data: { kind: 'projects' }, paramMap: convertToParamMap({}) } } }] });
    api = TestBed.inject(ManagementApi); backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => backend.verify());
  it('conserva paginación server-side y falla ante respuestas inválidas', async () => {
    const result = firstValueFrom(api.list('/management/api/v1/projects', 'projects', 2));
    const request = backend.expectOne('/management/api/v1/projects?page=2&size=20'); request.flush({ items: [resource], page: 2, size: 20, totalElements: 41, totalPages: 3 });
    expect((await result).page).toBe(2);
    expect(() => resourceOf('projects', { ...resource, lockVersion: -1 })).toThrow();
  });
  it('envía create y delete con versión en query', async () => {
    const created = firstValueFrom(api.save('/management/api/v1/projects', 'projects', { code: 'QA', name: 'QA' }));
    const create = backend.expectOne('/management/api/v1/projects'); expect(create.request.method).toBe('POST'); expect(create.request.body).toEqual({ code: 'QA', name: 'QA' }); create.flush(resource, { status: 201, statusText: 'Created' }); await created;
    const deleted = firstValueFrom(api.delete('/management/api/v1/projects', resourceOf('projects', resource)));
    const remove = backend.expectOne(`/management/api/v1/projects/${id}?lockVersion=3`); expect(remove.request.method).toBe('DELETE'); remove.flush(null, { status: 204, statusText: 'No Content' }); await deleted;
  });
  it('escapa contenido malicioso y valida longitudes sin HTML confiable', async () => {
    const fixture = TestBed.createComponent(Catalog); fixture.detectChanges();
    backend.expectOne('/management/api/v1/projects?page=0&size=20').flush({ items: [resource], page: 0, size: 20, totalElements: 1, totalPages: 1 }); fixture.detectChanges();
    const element: HTMLElement = fixture.nativeElement;
    expect(element.textContent).toContain(resource.name); expect(element.querySelector('img')).toBeNull();
    fixture.componentInstance.edit(null); fixture.componentInstance.form.setValue({ code: ' ', name: 'x'.repeat(201), baseUrl: '', instructions: '', expectedText: '' });
    expect(fixture.componentInstance.form.invalid).toBe(true);
    expect(element.querySelector('table th')?.textContent).toContain('Código');
  });
  it('conserva formulario y mensaje seguro en 409 sin sobrescribir', () => {
    const fixture = TestBed.createComponent(Catalog); fixture.detectChanges(); backend.expectOne('/management/api/v1/projects?page=0&size=20').flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    const component = fixture.componentInstance; component.edit(resourceOf('projects', resource)); component.form.controls.name.setValue('Edición local'); component.save();
    const request = backend.expectOne('/management/api/v1/projects/' + id); expect(request.request.body.lockVersion).toBe(3); request.flush({ detail: 'El proyecto tiene aplicaciones.' }, { status: 409, statusText: 'Conflict' });
    expect(component.form.controls.name.value).toBe('Edición local'); expect(component.error()).toContain('El proyecto tiene aplicaciones.'); expect(component.showForm()).toBe(true);
  });
  it('importación exige confirmación 201, no solo transporte completo', async () => {
    const result = firstValueFrom(api.import('/management/api/v1/projects/x/applications/y/cases', new File(['x'], 'cases.xlsx')));
    const rejected = expect(result).rejects.toThrow('no confirmó');
    backend.expectOne('/management/api/v1/projects/x/applications/y/cases/import').flush({ importedCount: 1, caseIds: [id] }); await rejected;
  });
  it('presenta fila y columna en 422 sin afirmar éxito parcial', () => {
    const fixture = TestBed.createComponent(Catalog); fixture.detectChanges(); backend.expectOne('/management/api/v1/projects?page=0&size=20').flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    const input = document.createElement('input'); input.type = 'file';
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'cases.xlsx')] });
    const event = new Event('change'); Object.defineProperty(event, 'target', { value: input }); fixture.componentInstance.upload(event);
    backend.expectOne('/management/api/v1/projects/import').flush({ detail: 'Archivo rechazado', errors: [{ row: 4, column: 'title', message: 'Obligatorio' }] }, { status: 422, statusText: 'Invalid' });
    expect(fixture.componentInstance.importErrors()[0]).toContain('Fila 4, columna title'); expect(fixture.componentInstance.notice()).toBe('');
  });
  it('URL de ambiente es sintáctica, sin navegación ni credenciales', () => {
    expect(validEnvironmentUrl('http://example.org/path')).toBe(true); expect(validEnvironmentUrl('javascript:alert(1)')).toBe(false); expect(validEnvironmentUrl('https://user:pass@example.org')).toBe(false);
  });
});
