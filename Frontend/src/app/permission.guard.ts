import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { map } from 'rxjs/operators';
import { AuthService } from './services/auth.service';
import { PermissionService } from './services/permission.service';
import { ToastService } from './services/toast.service';
import { Constants } from './utils/constant';

export const permissionGuard: CanActivateFn = (route) => {
  const authService = inject(AuthService);
  const permissionService = inject(PermissionService);
  const toastService = inject(ToastService);
  const router = inject(Router);

  if (!authService.isLoggedIn()) {
    router.navigate(['/login']);
    return false;
  }

  const requiredPage = route.data?.['page'] as string | undefined;
  const requiredAction = (route.data?.['action'] as string | undefined) || Constants.ACTION_KEYS.VIEW;

  if (!requiredPage || authService.isSuperAdmin()) {
    return true;
  }

  return permissionService.ensureLoaded().pipe(
    map(() => {
      if (permissionService.can(requiredPage, requiredAction)) {
        return true;
      }
      toastService.error(Constants.RBAC.ACCESS_DENIED_MSG);
      const fallback = permissionService.getFirstAllowedRoute();
      if (fallback && fallback !== route.routeConfig?.path && `/${route.routeConfig?.path}` !== fallback) {
        router.navigate([fallback]);
        return false;
      }
      if (!fallback) {
        toastService.error(Constants.RBAC.NO_ACCESS_MSG);
      }
      return false;
    })
  );
};
