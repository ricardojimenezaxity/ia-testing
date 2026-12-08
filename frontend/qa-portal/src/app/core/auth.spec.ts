import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors, HttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { vi, describe, it, expect, beforeEach, afterEach } from 'vitest';
import { firstValueFrom } from 'rxjs';
import { AuthService, OIDC_FACTORY, authInterceptor, localDestination, trustedApi } from './auth';
import { ConfigService, parseConfig } from './config';

const adapter = {
  init: vi.fn(async () => true), updateToken: vi.fn(async () => true), login: vi.fn(async () => undefined), logout: vi.fn(async () => undefined), clearToken: vi.fn(), token: 'synthetic-access-token',
};

describe('OIDC y frontera bearer', () => {
  let auth: AuthService; let http: HttpClient; let backend: HttpTestingController;
  beforeEach(async () => {
    vi.clearAllMocks(); adapter.updateToken.mockResolvedValue(true); adapter.logout.mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(), { provide: OIDC_FACTORY, useValue: () => adapter }] });
    const config = TestBed.inject(ConfigService);
    config.value.set(parseConfig({ keycloakUrl: 'http://localhost:8080', realm: 'test-only', clientId: 'test-only', modelMode: 'MOCK' }));
    auth = TestBed.inject(AuthService); await auth.initialize(); http = TestBed.inject(HttpClient); backend = TestBed.inject(HttpTestingController);
  });
  afterEach(() => { try { backend.verify(); } finally { TestBed.resetTestingModule(); } });
  it('configura Code + PKCE S256 sin iframe ni storage', () => {
    expect(adapter.init).toHaveBeenCalledWith(expect.objectContaining({ flow: 'standard', pkceMethod: 'S256', checkLoginIframe: false }));
  });
  it('renueva una vez para solicitudes concurrentes y adjunta access token', async () => {
    let finish: (value: boolean) => void = () => undefined;
    adapter.updateToken.mockImplementationOnce(() => new Promise<boolean>(resolve => { finish = resolve; }));
    const one = firstValueFrom(http.get('/management/api/v1/projects'));
    const two = firstValueFrom(http.get('/execution/api/v1/projects/one/executions'));
    expect(adapter.updateToken).toHaveBeenCalledTimes(1); finish(true); await new Promise(resolve => setTimeout(resolve, 0));
    const requests = backend.match(() => true); expect(requests.length).toBe(2);
    for (const request of requests) { expect(request.request.headers.get('Authorization')).toBe('Bearer synthetic-access-token'); request.flush({}); }
    await Promise.all([one, two]);
  });
  it('no filtra bearer a evidencias externas ni rutas no permitidas', async () => {
    const result = firstValueFrom(http.get('https://untrusted.invalid/image.png', { headers: { Authorization: 'Bearer forbidden' } }));
    const request = backend.expectOne('https://untrusted.invalid/image.png'); expect(request.request.headers.has('Authorization')).toBe(false); request.flush({}); await result;
    expect(adapter.updateToken).not.toHaveBeenCalled();
  });
  for (const status of [401, 403]) {
    it(`distingue ${status} sin retry ni redirección automática`, async () => {
      const result = firstValueFrom(http.post('/management/api/v1/projects', {}));
      const rejected = expect(result).rejects.toMatchObject({ status });
      await new Promise(resolve => setTimeout(resolve, 0));
      backend.expectOne('/management/api/v1/projects').flush({}, { status, statusText: 'Denied' });
      await rejected; expect(auth.authenticated()).toBe(status !== 401); expect(adapter.login).not.toHaveBeenCalled();
    });
  }
  it('logout elimina la sesión local y no permite nuevas peticiones', async () => {
    await auth.logout(); expect(adapter.clearToken).toHaveBeenCalled(); expect(auth.authenticated()).toBe(false); await expect(auth.token()).rejects.toThrow('Sesión requerida');
  });
  it('logout conserva tokens hasta que el adaptador termina pero bloquea bearer inmediatamente', async () => {
    let finish: () => void = () => undefined;
    adapter.logout.mockImplementationOnce(async () => {
      expect(adapter.clearToken).not.toHaveBeenCalled();
      await new Promise<void>(resolve => { finish = resolve; });
      // Simula el await interno del adaptador 26.2.5 antes de leer id_token_hint.
      expect(adapter.clearToken).not.toHaveBeenCalled();
    });
    const logout = auth.logout(); expect(auth.authenticated()).toBe(false);
    await expect(auth.token()).rejects.toThrow('Sesión requerida');
    const request = firstValueFrom(http.get('/management/api/v1/projects'));
    await expect(request).rejects.toThrow('Sesión requerida'); backend.expectNone(() => true);
    expect(adapter.updateToken).not.toHaveBeenCalled(); finish(); await logout;
    expect(adapter.clearToken).toHaveBeenCalledTimes(1);
    expect(adapter.logout).toHaveBeenCalledWith({ redirectUri: location.origin + '/' });
  });
  it('refresh anterior a logout no entrega bearer ni repuebla tokens tras limpieza final', async () => {
    let finishRefresh: (value: boolean) => void = () => undefined;
    adapter.updateToken.mockImplementationOnce(() => new Promise<boolean>(resolve => { finishRefresh = resolve; }));
    const request = firstValueFrom(http.get('/management/api/v1/projects'));
    const rejected = expect(request).rejects.toThrow('Sesión expirada');
    const logout = auth.logout();
    await expect(auth.token()).rejects.toThrow('Sesión requerida');
    finishRefresh(true); await rejected; await logout;
    backend.expectNone(() => true); expect(adapter.updateToken).toHaveBeenCalledTimes(1);
    expect(adapter.clearToken).toHaveBeenCalledTimes(2); expect(auth.authenticated()).toBe(false);
  });
  it('limpia tokens también si falla el logout remoto', async () => {
    adapter.logout.mockRejectedValueOnce(new Error('network'));
    await auth.logout(); expect(auth.authenticated()).toBe(false); expect(adapter.clearToken).toHaveBeenCalled();
    expect(auth.message()).toContain('No se pudo confirmar');
  });
  it('falla cerrado cuando falla refresh', async () => {
    adapter.updateToken.mockRejectedValueOnce(new Error('expired'));
    await expect(auth.token()).rejects.toThrow('Sesión expirada'); expect(auth.authenticated()).toBe(false);
  });
  it('rechaza redirects abiertos y prefijos engañosos', () => {
    for (const value of ['//evil.invalid', '/%2f%2fevil', '/\\evil', 'https://evil.invalid']) expect(localDestination(value)).toBe('/projects');
    expect(localDestination('/projects?x=1')).toBe('/projects?x=1');
    for (const value of ['https://evil.invalid/management/api/v1/projects', '/management/api/v1/projects%2f..', '/management/api/v1/internal', '/management/api/v10/projects', '/management/api/v1/projects/../../internal']) expect(trustedApi(value)).toBe(false);
    expect(trustedApi('/evidence/api/v1/projects/a/executions/b/evidences/c/content')).toBe(true);
  });
});

describe('Configuración pública', () => {
  it('rechaza ausencia de configuración y HTTP fuera de loopback', () => {
    for (const keycloakUrl of ['', 'http://example.org', 'javascript:alert(1)', 'https://user:password@example.org']) expect(() => parseConfig({ keycloakUrl, realm: 'test', clientId: 'test', modelMode: 'MOCK' })).toThrow();
  });
  it('no inventa realm, cliente, modo ni periodos ilimitados', () => {
    expect(() => parseConfig({ keycloakUrl: 'https://example.org' })).toThrow();
    expect(() => parseConfig({ keycloakUrl: 'https://example.org', realm: 'test', clientId: 'test', modelMode: 'REAL' })).toThrow();
    expect(() => parseConfig({ keycloakUrl: 'https://example.org', realm: 'test', clientId: 'test', modelMode: 'MOCK', pollSeconds: 999999 })).toThrow();
  });
});
