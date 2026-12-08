import { Injectable } from '@angular/core';
import { ActivatedRouteSnapshot, BaseRouteReuseStrategy } from '@angular/router';

@Injectable()
export class ResourceRouteReuseStrategy extends BaseRouteReuseStrategy {
  override shouldReuseRoute(future: ActivatedRouteSnapshot, current: ActivatedRouteSnapshot): boolean {
    if (!super.shouldReuseRoute(future, current)) return false;
    if (future.routeConfig?.data?.['resourceIdentity'] !== true) return true;
    // Solo las vistas de recursos marcadas: un cambio de padre/recurso destruye
    // la instancia y sus streams takeUntilDestroyed; query y fragmento no.
    const keys = new Set([...future.paramMap.keys, ...current.paramMap.keys]);
    return [...keys].every(key => future.paramMap.get(key) === current.paramMap.get(key));
  }
}
