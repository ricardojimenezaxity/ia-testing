import { Injectable, signal } from '@angular/core';

export interface PortalConfig {
  keycloakUrl: string;
  realm: string;
  clientId: string;
  modelMode: 'MOCK';
  pollSeconds: number;
}
export function record(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('Respuesta inválida del servidor.');
  return value as Record<string, unknown>;
}
export function secureUrl(value: unknown): string {
  if (typeof value !== 'string' || !value) throw new Error('Configure keycloakUrl en assets/app-config.json.');
  const url = new URL(value);
  if (url.username || url.password || url.search || url.hash ||
      (url.protocol !== 'https:' && !(url.protocol === 'http:' && ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname)))) {
    throw new Error('Keycloak requiere HTTPS; HTTP solo está permitido en loopback local.');
  }
  return url.href.replace(/\/$/, '');
}
export function parseConfig(value: unknown): PortalConfig {
  const v = record(value);
  const keycloakUrl = secureUrl(v['keycloakUrl']);
  if (typeof v['realm'] !== 'string' || !/^[\w.-]+$/.test(v['realm']) ||
      typeof v['clientId'] !== 'string' || !/^[\w.-]+$/.test(v['clientId'])) {
    throw new Error('Complete realm y clientId públicos en assets/app-config.json; no incluya secretos.');
  }
  if (v['modelMode'] !== 'MOCK') throw new Error('Este portal requiere modelMode MOCK explícito.');
  const pollSeconds = v['pollSeconds'] ?? 120;
  if (typeof pollSeconds !== 'number' || !Number.isInteger(pollSeconds) || pollSeconds < 10 || pollSeconds > 300) throw new Error('pollSeconds debe estar entre 10 y 300.');
  return { keycloakUrl, realm: v['realm'], clientId: v['clientId'], modelMode: 'MOCK', pollSeconds };
}
@Injectable({ providedIn: 'root' })
export class ConfigService {
  readonly value = signal<PortalConfig | null>(null);
  readonly error = signal('');
  async load(): Promise<void> {
    try {
      const response = await fetch('/assets/app-config.json', { cache: 'no-store', credentials: 'same-origin', signal: AbortSignal.timeout(10000) });
      if (!response.ok) throw new Error('No se pudo cargar assets/app-config.json.');
      this.value.set(parseConfig(await response.json()));
    } catch (error: unknown) {
      this.error.set(error instanceof Error ? error.message : 'Configuración pública inválida.');
    }
  }
}
