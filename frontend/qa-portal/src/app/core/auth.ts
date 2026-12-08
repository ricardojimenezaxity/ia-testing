import { Injectable, InjectionToken, inject, signal } from '@angular/core';
import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { CanActivateFn, Router } from '@angular/router';
import Keycloak from 'keycloak-js';
import { catchError, from, switchMap, throwError } from 'rxjs';
import { ConfigService } from './config';

export interface OidcClient {
  token?: string;
  onAuthLogout?: () => void;
  onAuthRefreshError?: () => void;
  onTokenExpired?: () => void;
  init: Keycloak['init'];
  login: Keycloak['login'];
  logout: Keycloak['logout'];
  updateToken: Keycloak['updateToken'];
  clearToken: Keycloak['clearToken'];
}
export const OIDC_FACTORY = new InjectionToken<(config: { url: string; realm: string; clientId: string }) => OidcClient>('OIDC_FACTORY', {
  providedIn: 'root', factory: () => config => new Keycloak(config),
});

export function localDestination(value: string): string {
  return /^\/(?!\/)[a-zA-Z0-9/_?=&%-]*$/.test(value) && !/%(?:2f|5c|0[ad])/i.test(value) ? value : '/projects';
}
export function trustedApi(value: string, origin = location.origin): boolean {
  try {
    const url = new URL(value, origin);
    return url.origin === origin && !url.username && !url.password &&
      /^\/(management|execution|evidence)\/api\/v1\/(?:projects(?:\/|$)|case-import-template$)/.test(url.pathname) &&
      !/%|\\|\/\//.test(url.pathname);
  } catch { return false; }
}
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly config = inject(ConfigService);
  private readonly factory = inject(OIDC_FACTORY);
  private client?: OidcClient;
  private renewal?: Promise<string>;
  private sessionVersion = 0;
  readonly authenticated = signal(false);
  readonly message = signal('');
  async initialize(): Promise<void> {
    const config = this.config.value();
    if (!config) return;
    this.client = this.factory({ url: config.keycloakUrl, realm: config.realm, clientId: config.clientId });
    this.client.onAuthLogout = () => { this.authenticated.set(false); this.message.set('Sesión finalizada.'); };
    this.client.onAuthRefreshError = () => { if (this.authenticated()) this.expire(); };
    this.client.onTokenExpired = () => { void this.token().catch(() => undefined); };
    try {
      this.authenticated.set(await this.client.init({ pkceMethod: 'S256', checkLoginIframe: false, responseMode: 'query', flow: 'standard' }));
    } catch { this.message.set('No fue posible validar la sesión. Compruebe Keycloak y los redirect URI permitidos.'); }
  }
  async login(destination = '/projects'): Promise<void> {
    try { await this.client?.login({ redirectUri: location.origin + localDestination(destination) }); }
    catch { this.message.set('No se pudo iniciar sesión. Revise la configuración de Keycloak.'); }
  }
  token(): Promise<string> {
    const client = this.client;
    if (!client || !this.authenticated()) return Promise.reject(new Error('Sesión requerida.'));
    if (this.renewal) return this.renewal;
    const version = this.sessionVersion;
    this.renewal = client.updateToken(30).then(() => {
      if (!this.authenticated() || version !== this.sessionVersion) throw new Error('Sesión finalizada.');
      if (!client.token) throw new Error('Sesión expirada.');
      return client.token;
    }).catch(() => { if (version === this.sessionVersion) this.expire(); throw new Error('Sesión expirada. Inicie sesión nuevamente.'); })
      .finally(() => { this.renewal = undefined; });
    return this.renewal;
  }
  expire(): void {
    this.sessionVersion++;
    this.authenticated.set(false);
    this.client?.clearToken();
    this.message.set('Sesión finalizada o expirada. Inicie sesión para continuar.');
  }
  async logout(): Promise<void> {
    const client = this.client;
    const pendingRenewal = this.renewal;
    this.sessionVersion++;
    this.authenticated.set(false);
    this.message.set('Sesión finalizada.');
    // keycloak-js 26.2.5 construye id_token_hint dentro del adaptador después
    // de un await: no borrar los tokens antes de que termine logout().
    try { await client?.logout({ redirectUri: location.origin + '/' }); }
    catch { this.message.set('Sesión local eliminada. No se pudo confirmar el cierre en Keycloak.'); }
    finally {
      client?.clearToken();
      // Un refresh previo no puede entregar bearer ni repoblar tokens después
      // de la limpieza definitiva. Las nuevas llamadas ya están denegadas.
      await pendingRenewal?.catch(() => undefined);
      if (pendingRenewal) client?.clearToken();
    }
  }
}
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(AuthService);
  if (!trustedApi(request.url)) return next(request.clone({ headers: request.headers.delete('Authorization') }));
  return from(auth.token()).pipe(switchMap(token => next(request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }))),
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401) auth.expire();
      return throwError(() => error);
    }));
};
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  return auth.authenticated() || inject(Router).createUrlTree(['/login'], { queryParams: { returnTo: localDestination(state.url) } });
};
