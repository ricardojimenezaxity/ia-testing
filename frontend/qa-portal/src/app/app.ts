import { Component, effect, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet, NavigationEnd } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { filter } from 'rxjs';
import { AuthService } from './core/auth';
import { ConfigService } from './core/config';

@Component({ selector: 'app-root', imports: [RouterOutlet, RouterLink, RouterLinkActive], template: `
  <a class="skip" href="#main">Saltar al contenido</a>
  <div class="layout"><aside class="sidebar"><a class="brand" routerLink="/projects"><span class="brand-icon">QA</span><span>Automation Hub<small>Espacio de calidad</small></span></a>
  <nav aria-label="Navegación principal"><a routerLink="/projects" routerLinkActive="active">▦ Proyectos</a></nav><div class="sidebar-note"><span class="badge">MOCK</span><p>Defina. Ejecute.<br>Revise la evidencia.</p><small>Modelo simulado, no IA real.</small></div></aside>
  <div class="workspace"><header class="topbar"><span>Portal de pruebas <span class="muted">/ QA Automation Hub</span></span><div class="actions">@if (auth.authenticated()) { <span class="session">Sesión autenticada</span><button class="secondary" (click)="auth.logout()">Cerrar sesión</button> } @else { <span>Sin sesión</span> }</div></header>
  <main id="main" tabindex="-1">
  @if (config.error()) { <section class="card setup" role="alert"><p class="eyebrow">CONFIGURACIÓN REQUERIDA</p><h1>Prepare su portal</h1><p>{{config.error()}}</p><ol><li>Complete assets/app-config.json con URL Keycloak, realm y clientId públicos.</li><li>Configure el cliente SPA con Code + PKCE S256 y redirect/logout URI de este origen.</li><li>Conecte únicamente los tres backends con el perfil autenticado y audiencias explícitas.</li><li>Recargue esta página. No se requiere ni debe incluir un secreto de cliente.</li></ol><button (click)="reload()">Reintentar configuración</button></section> }
  @else { @if (auth.message()) { <p role="status" class="alert">{{auth.message()}}</p> } <router-outlet /> }
  </main><footer class="app-footer">QA Automation Hub · Los estados y permisos son validados por las APIs.</footer></div></div>
` })
export class App {
  readonly auth = inject(AuthService); readonly config = inject(ConfigService); private readonly router = inject(Router);
  private readonly hadSession = signal(false);
  constructor() {
    effect(() => {
      if (this.auth.authenticated()) this.hadSession.set(true);
      else if (this.hadSession()) { this.hadSession.set(false); void this.router.navigate(['/login']); }
    });
    this.router.events.pipe(filter(event => event instanceof NavigationEnd), takeUntilDestroyed()).subscribe(() => {
      setTimeout(() => document.getElementById('main')?.focus());
    });
  }
  reload(): void { location.reload(); }
}
