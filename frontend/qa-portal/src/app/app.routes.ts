import { Routes } from '@angular/router';
import { authGuard } from './core/auth';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'projects' },
  { path: 'login', loadComponent: () => import('./login').then(m => m.Login) },
  { path: 'projects', canActivate: [authGuard], loadComponent: () => import('./management/catalog').then(m => m.Catalog), data: { kind: 'projects', resourceIdentity: true } },
  { path: 'projects/:projectId/applications', canActivate: [authGuard], loadComponent: () => import('./management/catalog').then(m => m.Catalog), data: { kind: 'applications', resourceIdentity: true } },
  { path: 'projects/:projectId/applications/:applicationId/environments', canActivate: [authGuard], loadComponent: () => import('./management/catalog').then(m => m.Catalog), data: { kind: 'environments', resourceIdentity: true } },
  { path: 'projects/:projectId/applications/:applicationId/cases', canActivate: [authGuard], loadComponent: () => import('./management/catalog').then(m => m.Catalog), data: { kind: 'cases', resourceIdentity: true } },
  { path: 'projects/:projectId/applications/:applicationId/cases/:caseId/run', canActivate: [authGuard], loadComponent: () => import('./execution/run-case').then(m => m.RunCase), data: { resourceIdentity: true } },
  { path: 'projects/:projectId/executions', canActivate: [authGuard], loadComponent: () => import('./execution/execution-list').then(m => m.ExecutionList), data: { resourceIdentity: true } },
  { path: 'projects/:projectId/executions/:executionId', canActivate: [authGuard], loadComponent: () => import('./execution/execution-detail').then(m => m.ExecutionDetail), data: { resourceIdentity: true } },
  { path: '**', loadComponent: () => import('./login').then(m => m.NotFound) },
];
