import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { UserService, Role } from '../../../services/user.service';
import {
  PermissionService,
  RoleMatrixRow,
  RolePermissionSummaryItem,
  AllRolesHeaderItem,
  AllRolesMatrixRow
} from '../../../services/permission.service';
import { Constants } from '../../../utils/constant';
import { Subject } from 'rxjs';
import { debounceTime } from 'rxjs/operators';

interface RoleMatrixPageGroup {
  pageName: string;
  label: string;
  routeUrl: string;
  actions: Record<string, RoleMatrixRow>;
}

@Component({
  selector: 'app-role-management',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './role-management.component.html',
  styleUrls: ['./role-management.component.css']
})
export class RoleManagementComponent implements OnInit {
  roles: Role[] = [];
  totalRoles: number = 0;
  limit: number = 10;
  offset: number = 0;
  
  editingRole: Role | null = null;
  isNew: boolean = false;
  openDropdownRoleName: string | null = null;

  sortColumn: string = 'name';
  sortDirection: 'asc' | 'desc' = 'asc';

  filters: any = {
    name: '',
    description: '',
    status: ''
  };
  filterSubject: Subject<void> = new Subject<void>();

  isNameValidating = false;
  nameError: string | null = null;
  nameTimeout: any;

  // Role Permission Matrix Modal State
  readonly actionOrder = Constants.RBAC.ACTION_ORDER;
  readonly superAdminNote = Constants.RBAC.SUPER_ADMIN_NOTE;
  readonly PAGE_KEY = Constants.PAGE_KEYS.ROLE_MANAGEMENT;
  readonly ACTION = Constants.ACTION_KEYS;
  permissionRole: Role | null = null;
  roleMatrixGroups: RoleMatrixPageGroup[] = [];
  roleMatrixRows: RoleMatrixRow[] = [];
  roleMatrixProtected = false;
  roleMatrixLoading = false;
  roleMatrixSaving = false;
  roleMatrixSearch = '';

  // Page view tabs & Inline Role-wise Permissions Overview / Comparison Matrix
  activeTab: 'roles' | 'matrix' = 'roles';
  roleSummaryMap: Record<number, RolePermissionSummaryItem> = {};
  totalSystemPermissions = 0;
  totalSystemPages = 0;

  compareRoles: AllRolesHeaderItem[] = [];
  compareRows: AllRolesMatrixRow[] = [];
  compareOriginalSnapshot = '';
  compareSearch = '';
  compareActionFilter = 'ALL';
  compareLoading = false;
  compareSaving = false;

  constructor(
    private userService: UserService,
    public permissionService: PermissionService
  ) {}

  ngOnInit() {
    this.filterSubject.pipe(
      debounceTime(400)
    ).subscribe(() => {
      this.offset = 0;
      this.loadRoles();
    });

    this.loadRoles();
    this.loadRoleSummaries();
  }

  switchTab(tab: 'roles' | 'matrix') {
    this.activeTab = tab;
    if (tab === 'matrix') {
      this.loadCompareMatrix();
    } else {
      this.loadRoleSummaries();
    }
  }

  loadRoleSummaries() {
    this.permissionService.getAllRolesPermissionSummary().subscribe({
      next: res => {
        this.totalSystemPermissions = res.totalPermissions || 0;
        this.totalSystemPages = res.totalPages || 0;
        const map: Record<number, RolePermissionSummaryItem> = {};
        for (const item of res.roles || []) {
          map[item.roleId] = item;
        }
        this.roleSummaryMap = map;
      }
    });
  }

  getRoleSummary(role: Role): RolePermissionSummaryItem | null {
    if (!role.id) return null;
    return this.roleSummaryMap[role.id] || null;
  }

  getPageLabel(pageName: string): string {
    return Constants.RBAC.PAGE_LABELS[pageName] || pageName;
  }

  loadCompareMatrix() {
    this.compareLoading = true;
    this.permissionService.getAllRolesPermissionMatrix().subscribe({
      next: res => {
        this.compareRoles = res.roles || [];
        this.compareRows = (res.permissions || []).map(row => ({
          ...row,
          roleAccess: { ...row.roleAccess }
        }));
        this.compareOriginalSnapshot = this.buildCompareSnapshot();
        this.compareLoading = false;
      },
      error: () => {
        this.compareLoading = false;
      }
    });
  }

  private buildCompareSnapshot(): string {
    return JSON.stringify(this.compareRows.map(r => [r.pageActionId, r.roleAccess]));
  }

  get compareHasUnsavedChanges(): boolean {
    return this.compareRows.length > 0 && this.buildCompareSnapshot() !== this.compareOriginalSnapshot;
  }

  get filteredCompareRows(): AllRolesMatrixRow[] {
    const q = this.compareSearch.trim().toLowerCase();
    const action = this.compareActionFilter;
    return this.compareRows.filter(row => {
      const label = this.getPageLabel(row.pageName).toLowerCase();
      const matchText = !q
        || label.includes(q)
        || row.pageName.toLowerCase().includes(q)
        || (row.routeUrl || '').toLowerCase().includes(q)
        || row.actionName.toLowerCase().includes(q);
      const matchAction = action === 'ALL' || row.actionName.toUpperCase() === action;
      return matchText && matchAction;
    });
  }

  isCompareChecked(row: AllRolesMatrixRow, roleId: number): boolean {
    return row.roleAccess[String(roleId)] === true;
  }

  toggleCompareCell(row: AllRolesMatrixRow, role: AllRolesHeaderItem) {
    if (role.isProtected || !this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT)) {
      return;
    }
    const key = String(role.roleId);
    row.roleAccess[key] = !row.roleAccess[key];
  }

  getCompareRoleGrantedCount(roleId: number): number {
    const key = String(roleId);
    return this.compareRows.filter(row => row.roleAccess[key] === true).length;
  }

  resetCompareChanges() {
    this.loadCompareMatrix();
  }

  saveCompareMatrix() {
    if (!this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT) || this.compareSaving) {
      return;
    }
    const payload: Record<string, number[]> = {};
    for (const role of this.compareRoles) {
      if (role.isProtected) {
        continue;
      }
      const key = String(role.roleId);
      payload[key] = this.compareRows
        .filter(row => row.roleAccess[key] === true)
        .map(row => row.pageActionId);
    }
    this.compareSaving = true;
    this.permissionService.saveAllRolesPermissionMatrix(payload).subscribe({
      next: res => {
        this.compareRoles = res.roles || [];
        this.compareRows = (res.permissions || []).map(row => ({
          ...row,
          roleAccess: { ...row.roleAccess }
        }));
        this.compareOriginalSnapshot = this.buildCompareSnapshot();
        this.compareSaving = false;
        this.loadRoleSummaries();
        this.permissionService.loadMyPermissions(true).subscribe();
      },
      error: () => {
        this.compareSaving = false;
      }
    });
  }

  onFilterChange() {
    this.filterSubject.next();
  }

  loadRoles() {
    const apiFilters = {
      ...this.filters,
      sortBy: this.sortColumn,
      sortDir: this.sortDirection
    };
    this.userService.getRoles(this.limit, this.offset, apiFilters).subscribe(res => {
      this.roles = res.data;
      this.totalRoles = res.total;
    });
  }

  toggleSort(column: string) {
    if (this.sortColumn === column) {
      this.sortDirection = this.sortDirection === 'asc' ? 'desc' : 'asc';
    } else {
      this.sortColumn = column;
      this.sortDirection = 'asc';
    }
    this.offset = 0;
    this.loadRoles();
  }

  changePageLimit(newLimit: number) {
    this.limit = newLimit;
    this.offset = 0;
    this.loadRoles();
  }

  nextPage() {
    if (this.offset + this.limit < this.totalRoles) {
      this.offset += this.limit;
      this.loadRoles();
    }
  }

  prevPage() {
    if (this.offset >= this.limit) {
      this.offset -= this.limit;
      this.loadRoles();
    }
  }

  createRole() {
    this.isNew = true;
    this.editingRole = { name: '', description: '', isActive: true };
    this.nameError = null;
    this.isNameValidating = false;
  }

  editRole(role: Role) {
    this.isNew = false;
    this.editingRole = { ...role };
    this.nameError = null;
    this.isNameValidating = false;
  }

  cancelEdit() {
    this.editingRole = null;
    this.nameError = null;
  }

  validateName() {
    clearTimeout(this.nameTimeout);
    this.nameError = null;
    this.isNameValidating = false;
    
    if (!this.editingRole?.name || this.editingRole.name.trim() === '') {
      this.nameError = 'Role name is required';
      return;
    }
    
    this.isNameValidating = true;
    this.nameTimeout = setTimeout(() => {
      this.userService.checkRoleNameExists(this.editingRole!.name, this.editingRole!.id).subscribe(exists => {
        this.isNameValidating = false;
        if (exists) {
          this.nameError = 'Role name already exists';
        }
      });
    }, 500);
  }

  saveRole() {
    if (!this.editingRole || this.nameError || this.isNameValidating) return;
    
    if (this.isNew) {
      this.userService.createRole(this.editingRole).subscribe(() => {
        this.filters = { name: '', description: '', status: '' };
        this.sortColumn = 'name';
        this.sortDirection = 'asc';
        this.offset = 0;
        this.loadRoles();
        this.loadRoleSummaries();
        this.editingRole = null;
      });
    } else if (this.editingRole.id) {
      this.userService.updateRole(this.editingRole.id, this.editingRole).subscribe(() => {
        this.loadRoles();
        this.editingRole = null;
      });
    }
  }

  toggleDropdown(roleName: string, event: Event) {
    event.stopPropagation();
    if (this.openDropdownRoleName === roleName) {
      this.openDropdownRoleName = null;
    } else {
      this.openDropdownRoleName = roleName;
    }
  }

  closeDropdown() {
    this.openDropdownRoleName = null;
  }

  editPermissions(role: Role) {
    if (!role.id) return;
    this.permissionRole = role;
    this.roleMatrixLoading = true;
    this.roleMatrixSearch = '';
    this.roleMatrixRows = [];
    this.roleMatrixGroups = [];
    this.permissionService.getRolePermissionMatrix(role.id).subscribe({
      next: res => {
        this.roleMatrixProtected = Boolean(res.isProtected);
        this.roleMatrixRows = (res.permissions || []).map(p => ({ ...p }));
        this.rebuildRoleMatrixGroups();
        this.roleMatrixLoading = false;
      },
      error: () => {
        this.roleMatrixLoading = false;
        this.permissionRole = null;
      }
    });
  }

  closePermissionsModal() {
    this.permissionRole = null;
    this.roleMatrixRows = [];
    this.roleMatrixGroups = [];
    this.roleMatrixProtected = false;
    this.roleMatrixSearch = '';
  }

  private rebuildRoleMatrixGroups() {
    const map = new Map<string, RoleMatrixPageGroup>();
    for (const row of this.roleMatrixRows) {
      let group = map.get(row.pageName);
      if (!group) {
        group = {
          pageName: row.pageName,
          label: Constants.RBAC.PAGE_LABELS[row.pageName] || row.pageName,
          routeUrl: row.routeUrl,
          actions: {}
        };
        map.set(row.pageName, group);
      }
      group.actions[row.actionName] = row;
    }
    this.roleMatrixGroups = Array.from(map.values());
  }

  get filteredRoleMatrixGroups(): RoleMatrixPageGroup[] {
    const q = this.roleMatrixSearch.trim().toLowerCase();
    if (!q) {
      return this.roleMatrixGroups;
    }
    return this.roleMatrixGroups.filter(g =>
      g.label.toLowerCase().includes(q) || g.pageName.toLowerCase().includes(q) || (g.routeUrl || '').toLowerCase().includes(q)
    );
  }

  getGrantedCount(): number {
    return this.roleMatrixRows.filter(r => r.isAllowed).length;
  }

  isGroupAllSelected(group: RoleMatrixPageGroup): boolean {
    const items = Object.values(group.actions);
    return items.length > 0 && items.every(i => i.isAllowed);
  }

  toggleGroupAll(group: RoleMatrixPageGroup) {
    if (this.roleMatrixProtected) return;
    const nextValue = !this.isGroupAllSelected(group);
    Object.values(group.actions).forEach(item => {
      item.isAllowed = nextValue;
    });
  }

  setAllRolePermissions(allowed: boolean) {
    if (this.roleMatrixProtected) return;
    this.roleMatrixRows.forEach(row => {
      row.isAllowed = allowed;
    });
  }

  onToggleRolePermission(row: RoleMatrixRow) {
    if (this.roleMatrixProtected) return;
    row.isAllowed = !row.isAllowed;
  }

  saveRolePermissions() {
    if (!this.permissionRole?.id || this.roleMatrixProtected || this.roleMatrixSaving) return;
    this.roleMatrixSaving = true;
    const grantedIds = this.roleMatrixRows.filter(r => r.isAllowed).map(r => r.pageActionId);
    this.permissionService.saveRolePermissions(this.permissionRole.id, grantedIds).subscribe({
      next: () => {
        this.roleMatrixSaving = false;
        this.loadRoleSummaries();
        if (this.activeTab === 'matrix') {
          this.loadCompareMatrix();
        }
        this.permissionService.loadMyPermissions(true).subscribe();
        this.closePermissionsModal();
      },
      error: () => {
        this.roleMatrixSaving = false;
      }
    });
  }
  
  toggleActive(role: Role) {
    if (!role.id) return;
    const newStatus = !role.isActive;
    this.userService.updateRole(role.id, { isActive: newStatus }).subscribe(() => {
      role.isActive = newStatus;
    });
  }
}

