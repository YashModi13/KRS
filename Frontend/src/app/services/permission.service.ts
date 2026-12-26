import { Injectable, inject } from '@angular/core';
import { BehaviorSubject, Observable, of } from 'rxjs';
import { catchError, finalize, map, shareReplay, tap } from 'rxjs/operators';
import { KrsService } from './krs.service';
import { AuthService } from './auth.service';
import { RestUrl } from '../utils/rest-url';
import { Constants } from '../utils/constant';

export interface PermissionDTO {
  pageActionId: number;
  pageName: string;
  routeUrl: string;
  actionName: string;
  isAllowed: boolean;
  source: string;
}

export interface RoleMatrixRow {
  pageActionId: number;
  pageName: string;
  routeUrl: string;
  actionName: string;
  isAllowed: boolean;
}

export interface RolePermissionMatrixResponse {
  roleId: number;
  roleName: string;
  isProtected: boolean;
  permissions: RoleMatrixRow[];
}

export interface UserMatrixRow {
  pageActionId: number;
  pageName: string;
  routeUrl: string;
  actionName: string;
  roleGranted: boolean;
  userOverride: boolean | null;
  effectiveAllowed: boolean;
}

export interface UserPermissionMatrixResponse {
  userId: number;
  username: string;
  isSuperAdmin: boolean;
  roles: string[];
  permissions: UserMatrixRow[];
}

export interface RolePermissionSummaryItem {
  roleId: number;
  roleName: string;
  isProtected: boolean;
  grantedCount: number;
  totalCount: number;
  pageCount: number;
  totalPages: number;
  pages: string[];
}

export interface AllRolesPermissionSummaryResponse {
  totalPermissions: number;
  totalPages: number;
  roles: RolePermissionSummaryItem[];
}

export interface AllRolesHeaderItem {
  roleId: number;
  roleName: string;
  isProtected: boolean;
  isActive: boolean;
}

export interface AllRolesMatrixRow {
  pageActionId: number;
  pageName: string;
  routeUrl: string;
  actionName: string;
  roleAccess: Record<string, boolean>;
}

export interface AllRolesPermissionMatrixResponse {
  roles: AllRolesHeaderItem[];
  permissions: AllRolesMatrixRow[];
}

export interface UserOverridePayload {
  pageActionId: number;
  isAllowed: boolean | null;
}

@Injectable({
  providedIn: 'root'
})
export class PermissionService {
  private readonly krsService = inject(KrsService);
  private readonly authService = inject(AuthService);

  private permissionMap = new Map<string, boolean>();
  private readonly loadedSubject = new BehaviorSubject<boolean>(false);
  readonly loaded$ = this.loadedSubject.asObservable();

  private inFlightLoad$: Observable<PermissionDTO[]> | null = null;

  get isLoaded(): boolean {
    return this.loadedSubject.value;
  }

  private key(pageName: string, actionName: string): string {
    return `${(pageName || '').toUpperCase()}::${(actionName || '').toUpperCase()}`;
  }

  loadMyPermissions(force = false): Observable<PermissionDTO[]> {
    if (!this.authService.isLoggedIn()) {
      this.clearPermissions();
      return of([]);
    }
    if (this.isLoaded && !force) {
      return of([]);
    }
    if (this.inFlightLoad$ && !force) {
      return this.inFlightLoad$;
    }
    this.inFlightLoad$ = this.krsService.get<PermissionDTO[]>(RestUrl.PERMISSIONS_ME).pipe(
      tap(list => {
        this.applyPermissions(list || []);
      }),
      catchError(() => {
        this.permissionMap.clear();
        this.loadedSubject.next(true);
        return of([]);
      }),
      finalize(() => {
        this.inFlightLoad$ = null;
      }),
      shareReplay(1)
    );
    return this.inFlightLoad$;
  }

  ensureLoaded(): Observable<boolean> {
    if (this.isLoaded) {
      return of(true);
    }
    return this.loadMyPermissions(false).pipe(map(() => true));
  }

  applyPermissions(list: PermissionDTO[]): void {
    const nextMap = new Map<string, boolean>();
    for (const item of list) {
      nextMap.set(this.key(item.pageName, item.actionName), Boolean(item.isAllowed));
    }
    this.permissionMap = nextMap;
    this.loadedSubject.next(true);
  }

  clearPermissions(): void {
    this.permissionMap.clear();
    this.loadedSubject.next(false);
    this.inFlightLoad$ = null;
  }

  can(pageName: string, actionName: string = Constants.ACTION_KEYS.VIEW): boolean {
    if (!this.authService.isLoggedIn()) {
      return false;
    }
    if (this.authService.isSuperAdmin()) {
      return true;
    }
    if (!this.isLoaded) {
      return false;
    }
    return this.permissionMap.get(this.key(pageName, actionName)) === true;
  }

  canViewPage(pageName: string): boolean {
    return this.can(pageName, Constants.ACTION_KEYS.VIEW);
  }

  canViewAny(pages: string[]): boolean {
    return pages.some(page => this.canViewPage(page));
  }

  getFirstAllowedRoute(): string | null {
    for (const entry of Constants.RBAC.ROUTE_BY_PAGE) {
      if (this.canViewPage(entry.page)) {
        return entry.route;
      }
    }
    return null;
  }

  getUserPermissions(userId: number): Observable<PermissionDTO[]> {
    return this.krsService.get<PermissionDTO[]>(`${RestUrl.PERMISSIONS}/user/${userId}`);
  }

  getRolePermissionMatrix(roleId: number): Observable<RolePermissionMatrixResponse> {
    return this.krsService.get<RolePermissionMatrixResponse>(RestUrl.ROLE_PERMISSION_MATRIX(roleId));
  }

  getAllRolesPermissionSummary(): Observable<AllRolesPermissionSummaryResponse> {
    return this.krsService.get<AllRolesPermissionSummaryResponse>(RestUrl.ROLES_PERMISSION_SUMMARY);
  }

  getAllRolesPermissionMatrix(): Observable<AllRolesPermissionMatrixResponse> {
    return this.krsService.get<AllRolesPermissionMatrixResponse>(RestUrl.ROLES_PERMISSION_MATRIX);
  }

  saveAllRolesPermissionMatrix(rolePermissions: Record<string, number[]>): Observable<AllRolesPermissionMatrixResponse> {
    return this.krsService.put<AllRolesPermissionMatrixResponse>(
      RestUrl.ROLES_PERMISSION_MATRIX,
      rolePermissions,
      Constants.RBAC.ROLE_SAVED_MSG
    );
  }

  saveRolePermissions(roleId: number, grantedPageActionIds: number[]): Observable<RolePermissionMatrixResponse> {
    return this.krsService.put<RolePermissionMatrixResponse>(
      RestUrl.ROLE_PERMISSIONS(roleId),
      grantedPageActionIds,
      Constants.RBAC.ROLE_SAVED_MSG
    );
  }

  getUserPermissionMatrix(userId: number): Observable<UserPermissionMatrixResponse> {
    return this.krsService.get<UserPermissionMatrixResponse>(RestUrl.USER_PERMISSION_MATRIX(userId));
  }

  saveUserPermissions(userId: number, overrides: UserOverridePayload[]): Observable<UserPermissionMatrixResponse> {
    return this.krsService.put<UserPermissionMatrixResponse>(
      RestUrl.USER_PERMISSIONS(userId),
      overrides,
      Constants.RBAC.USER_SAVED_MSG
    );
  }
}
