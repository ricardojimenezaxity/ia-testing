import { ApplicationConfig, inject, provideAppInitializer, provideBrowserGlobalErrorListeners } from '@angular/core';
import { RouteReuseStrategy, provideRouter, withComponentInputBinding } from '@angular/router';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { routes } from './app.routes';
import { AuthService, authInterceptor } from './core/auth';
import { ConfigService } from './core/config';
import { ResourceRouteReuseStrategy } from './core/resource-route-reuse';

export const appConfig: ApplicationConfig = {
  providers: [provideBrowserGlobalErrorListeners(), provideRouter(routes, withComponentInputBinding()),
    { provide: RouteReuseStrategy, useClass: ResourceRouteReuseStrategy }, provideHttpClient(withInterceptors([authInterceptor])),
    provideAppInitializer(() => {
      const config = inject(ConfigService); const auth = inject(AuthService);
      return config.load().then(() => auth.initialize());
    }),
  ],
};
