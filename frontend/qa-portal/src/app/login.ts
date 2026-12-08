import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AuthService, localDestination } from './core/auth';
@Component({ selector: 'app-login', imports: [RouterLink], template: `
  <section class="card login"><p class="eyebrow">BIENVENIDO A SU ESPACIO DE CALIDAD</p><h1>Pruebas claras.<br>Resultados trazables.</h1><p>Administre definiciones, solicite ejecuciones y revise evidencias en un solo lugar.</p>
  @if (auth.authenticated()) { <a class="button" routerLink="/projects">Abrir proyectos</a> } @else { <button (click)="login()">Iniciar sesión con Keycloak</button> }
  <p class="muted">Acceso autenticado · Code + PKCE · Sin credenciales almacenadas en el portal</p></section>
` })
export class Login {
  readonly auth = inject(AuthService); private readonly route = inject(ActivatedRoute);
  login(): void { void this.auth.login(localDestination(this.route.snapshot.queryParamMap.get('returnTo') ?? '/projects')); }
}
@Component({ selector: 'app-not-found', imports: [RouterLink], template: '<section class="card"><h1>Página no encontrada</h1><p>Compruebe la dirección o vuelva a los proyectos.</p><a routerLink="/projects">Volver a proyectos</a></section>' })
export class NotFound {}
