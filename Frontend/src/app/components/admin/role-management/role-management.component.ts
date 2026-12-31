import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../../services/realtime.service';
import { ActivatedRoute, Router } from '@angular/router';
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
  icon: string;
  routeUrl: string;
  actions: Record<string, RoleMatrixRow>;
}

interface CompareModuleGroup {
  pageName: string;
  label: string;
  icon: string;
  routeUrl: string;
  rows: AllRolesMatrixRow[];
  rowsByAction: Record<string, AllRolesMatrixRow>;
}

interface CompareSectionGroup {
  key: string;
  label: string;
  modules: CompareModuleGroup[];
}

@Component({
  selector: 'app-role-management',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './role-management.component.html',
  styleUrls: ['./role-management.component.css']
})
export class RoleManagementComponent implements OnInit, OnDestroy {
  private readonly realtimeService = inject(RealtimeService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private queryParamSub?: Subscription;
  private pendingEditRoleId: number | null = null;
  private wsSub?: Subscription;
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

  // Single-Role Permission Matrix Modal State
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

  // Page view tabs & Inline Role-wise Permissions Overview / Grouped Matrix
  activeTab: 'roles' | 'matrix' = 'roles';
  roleSummaryMap: Record<number, RolePermissionSummaryItem> = {};
  totalSystemPermissions = 0;
  totalSystemPages = 0;

  compareRoles: AllRolesHeaderItem[] = [];
  compareRows: AllRolesMatrixRow[] = [];
  compareSections: CompareSectionGroup[] = [];
  filteredCompareSections: CompareSectionGroup[] = [];
  compareOriginalMap = new Map<string, boolean>();
  compareSearch = '';
  compareActionFilter = 'ALL';
  compareViewMode: 'grouped' | 'focus' = 'grouped';
  focusedRoleId: number | null = null;
  collapsedSections = new Set<string>();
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

    this.queryParamSub = this.route.queryParams.subscribe(params => {
      const editId = Number(params['editId']);
      if (editId > 0) {
        this.pendingEditRoleId = editId;
        this.tryOpenPendingEditRole();
        this.router.navigate([], { queryParams: { editId: null }, queryParamsHandling: 'merge', replaceUrl: true });
      }
    });

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent(
      [T.ROLES, T.PERMISSIONS],
      () => {
        this.loadRoles();
        this.loadRoleSummaries();
        if (this.activeTab === 'matrix' && !this.compareHasUnsavedChanges) {
          this.loadCompareMatrix();
        }
      },
      this.PAGE_KEY
    );
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
    this.queryParamSub?.unsubscribe();
  }

  private tryOpenPendingEditRole(): void {
    if (!this.pendingEditRoleId) {
      return;
    }
    if (!this.permissionService.can(this.PAGE_KEY, Constants.ACTION_KEYS.EDIT)) {
      this.pendingEditRoleId = null;
      return;
    }
    const targetId = this.pendingEditRoleId;
    const found = this.roles.find(r => r.id === targetId);
    if (found) {
      this.pendingEditRoleId = null;
      this.editRole(found);
      return;
    }
    this.userService.getRoles(100, 0).subscribe({
      next: res => {
        const match = (res.data || []).find(r => r.id === targetId);
        if (match && this.pendingEditRoleId === targetId) {
          this.pendingEditRoleId = null;
          this.editRole(match);
        }
      }
    });
  }

  switchTab(tab: 'roles' | 'matrix') {
    this.activeTab = tab;
    if (tab === 'matrix') {
      this.loadCompareMatrix();
    } else {
      this.loadRoleSummaries();
    }
  }

  setCompareViewMode(mode: 'grouped' | 'focus') {
    this.compareViewMode = mode;
    if (mode === 'focus' && !this.focusedRoleId && this.compareRoles.length > 0) {
      const firstEditable = this.compareRoles.find(r => !r.isProtected);
      this.focusedRoleId = (firstEditable || this.compareRoles[0]).roleId;
    }
  }

  get focusedRole(): AllRolesHeaderItem | null {
    if (!this.focusedRoleId) return null;
    return this.compareRoles.find(r => r.roleId === this.focusedRoleId) || null;
  }

  get activeRolesCount(): number {
    return this.roles.filter(r => r.isActive).length;
  }

  get editableRolesCount(): number {
    return this.compareRoles.filter(r => !r.isProtected).length;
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

  getOrderedSummaryPages(summary: RolePermissionSummaryItem): string[] {
    const order = Constants.RBAC.ROUTE_BY_PAGE.map(item => item.page);
    return [...(summary.pages || [])].sort((a, b) => {
      const ia = order.indexOf(a);
      const ib = order.indexOf(b);
      if (ia === -1 && ib === -1) return a.localeCompare(b);
      if (ia === -1) return 1;
      if (ib === -1) return -1;
      return ia - ib;
    });
  }

  getSummaryPercent(summary: RolePermissionSummaryItem): number {
    if (summary.isProtected) return 100;
    if (!summary.totalCount) return 0;
    return Math.round((summary.grantedCount / summary.totalCount) * 100);
  }

  getPageLabel(pageName: string): string {
    return Constants.RBAC.PAGE_LABELS[pageName] || pageName;
  }

  getPageIcon(pageName: string): string {
    return Constants.RBAC.PAGE_ICONS[pageName] || '📄';
  }

  getPageIconUrl(pageName: string): string | null {
    return Constants.RBAC.PAGE_ICON_URLS[pageName] || null;
  }

  getShortActionLabel(actionName: string): string {
    const map: Record<string, string> = {
      VIEW: 'View',
      CREATE: 'Create',
      EDIT: 'Edit',
      DELETE: 'Delete',
      EXPORT: 'Export',
      UPLOAD: 'Upload'
    };
    return map[actionName.toUpperCase()] || actionName;
  }

  loadCompareMatrix() {
    this.compareLoading = true;
    this.permissionService.getAllRolesPermissionMatrix().subscribe({
      next: res => {
        this.compareRoles = this.sortRolesForDisplay(res.roles || []);
        this.compareRows = (res.permissions || []).map(row => ({
          ...row,
          roleAccess: { ...row.roleAccess }
        }));
        this.captureOriginalMap();
        this.rebuildCompareSections();
        if (!this.focusedRoleId || !this.compareRoles.some(r => r.roleId === this.focusedRoleId)) {
          const firstEditable = this.compareRoles.find(r => !r.isProtected);
          this.focusedRoleId = firstEditable ? firstEditable.roleId : (this.compareRoles[0]?.roleId || null);
        }
        this.compareLoading = false;
      },
      error: () => {
        this.compareLoading = false;
      }
    });
  }

  private sortRolesForDisplay(list: AllRolesHeaderItem[]): AllRolesHeaderItem[] {
    return [...list].sort((a, b) => {
      if (a.isProtected && !b.isProtected) return -1;
      if (!a.isProtected && b.isProtected) return 1;
      return (a.roleName || '').localeCompare(b.roleName || '');
    });
  }

  private captureOriginalMap() {
    const next = new Map<string, boolean>();
    for (const row of this.compareRows) {
      for (const role of this.compareRoles) {
        if (role.isProtected) continue;
        next.set(`${row.pageActionId}:${role.roleId}`, row.roleAccess[String(role.roleId)] === true);
      }
    }
    this.compareOriginalMap = next;
  }

  get compareChangedCount(): number {
    let changed = 0;
    for (const row of this.compareRows) {
      for (const role of this.compareRoles) {
        if (role.isProtected) continue;
        const orig = this.compareOriginalMap.get(`${row.pageActionId}:${role.roleId}`) === true;
        const curr = row.roleAccess[String(role.roleId)] === true;
        if (orig !== curr) changed++;
      }
    }
    return changed;
  }

  get compareHasUnsavedChanges(): boolean {
    return this.compareChangedCount > 0;
  }

  private rebuildCompareSections() {
    const moduleMap = new Map<string, CompareModuleGroup>();
    for (const row of this.compareRows) {
      let mod = moduleMap.get(row.pageName);
      if (!mod) {
        mod = {
          pageName: row.pageName,
          label: this.getPageLabel(row.pageName),
          icon: this.getPageIcon(row.pageName),
          routeUrl: row.routeUrl,
          rows: [],
          rowsByAction: {}
        };
        moduleMap.set(row.pageName, mod);
      }
      mod.rows.push(row);
      mod.rowsByAction[row.actionName.toUpperCase()] = row;
    }

    const actionRank = (name: string) => {
      const idx = (Constants.RBAC.ACTION_ORDER as readonly string[]).indexOf(name.toUpperCase());
      return idx === -1 ? 99 : idx;
    };

    for (const mod of moduleMap.values()) {
      mod.rows.sort((a, b) => actionRank(a.actionName) - actionRank(b.actionName));
    }

    const usedPages = new Set<string>();
    const sections: CompareSectionGroup[] = [];

    for (const sec of Constants.RBAC.MODULE_SECTIONS) {
      const modules: CompareModuleGroup[] = [];
      for (const page of sec.pages) {
        const mod = moduleMap.get(page);
        if (mod) {
          modules.push(mod);
          usedPages.add(page);
        }
      }
      if (modules.length > 0) {
        sections.push({ key: sec.key, label: sec.label, modules });
      }
    }

    const remaining: CompareModuleGroup[] = [];
    for (const [page, mod] of moduleMap.entries()) {
      if (!usedPages.has(page)) {
        remaining.push(mod);
      }
    }
    if (remaining.length > 0) {
      sections.push({ key: 'OTHER', label: 'Other Modules', modules: remaining });
    }

    this.compareSections = sections;
    this.updateFilteredCompareSections();
  }

  onCompareFilterChange() {
    this.updateFilteredCompareSections();
  }

  clearCompareSearch() {
    this.compareSearch = '';
    this.updateFilteredCompareSections();
  }

  private updateFilteredCompareSections() {
    const q = this.compareSearch.trim().toLowerCase();
    const action = this.compareActionFilter;

    this.filteredCompareSections = this.compareSections
      .map(sec => {
        const modules = sec.modules
          .map(mod => {
            const textMatch = !q
              || mod.label.toLowerCase().includes(q)
              || mod.pageName.toLowerCase().includes(q)
              || (mod.routeUrl || '').toLowerCase().includes(q)
              || mod.rows.some(r => r.actionName.toLowerCase().includes(q));
            if (!textMatch) return null;

            const filteredRows = action === 'ALL'
              ? mod.rows
              : mod.rows.filter(r => r.actionName.toUpperCase() === action);
            if (filteredRows.length === 0) return null;

            return { ...mod, rows: filteredRows };
          })
          .filter((m): m is CompareModuleGroup => m !== null);

        if (modules.length === 0) return null;
        return { ...sec, modules };
      })
      .filter((s): s is CompareSectionGroup => s !== null);
  }

  trackBySection(_index: number, sec: CompareSectionGroup): string {
    return sec.key;
  }

  trackByModule(_index: number, mod: CompareModuleGroup): string {
    return mod.pageName;
  }

  trackByRole(_index: number, role: AllRolesHeaderItem): number {
    return role.roleId;
  }

  trackByMatrixRow(_index: number, row: AllRolesMatrixRow): number {
    return row.pageActionId;
  }

  toggleSection(key: string) {
    if (this.collapsedSections.has(key)) {
      this.collapsedSections.delete(key);
    } else {
      this.collapsedSections.add(key);
    }
  }

  isSectionCollapsed(key: string): boolean {
    return this.collapsedSections.has(key);
  }

  expandAllSections() {
    this.collapsedSections.clear();
  }

  collapseAllSections() {
    this.compareSections.forEach(s => this.collapsedSections.add(s.key));
  }

  isCompareChecked(row: AllRolesMatrixRow, roleId: number): boolean {
    return row.roleAccess[String(roleId)] === true;
  }

  isCompareCellDirty(row: AllRolesMatrixRow, roleId: number): boolean {
    if (!this.compareOriginalMap.has(`${row.pageActionId}:${roleId}`)) return false;
    const orig = this.compareOriginalMap.get(`${row.pageActionId}:${roleId}`) === true;
    const curr = row.roleAccess[String(roleId)] === true;
    return orig !== curr;
  }

  toggleCompareCell(row: AllRolesMatrixRow, role: AllRolesHeaderItem) {
    if (role.isProtected || !this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT)) {
      return;
    }
    const key = String(role.roleId);
    row.roleAccess[key] = !row.roleAccess[key];
  }

  isModuleAllForRole(mod: CompareModuleGroup, role: AllRolesHeaderItem): boolean {
    if (role.isProtected) return true;
    const key = String(role.roleId);
    return mod.rows.length > 0 && mod.rows.every(r => r.roleAccess[key] === true);
  }

  isModulePartialForRole(mod: CompareModuleGroup, role: AllRolesHeaderItem): boolean {
    if (role.isProtected) return false;
    const key = String(role.roleId);
    const count = mod.rows.filter(r => r.roleAccess[key] === true).length;
    return count > 0 && count < mod.rows.length;
  }

  getModuleGrantedCountForRole(mod: CompareModuleGroup, roleId: number): number {
    const key = String(roleId);
    return mod.rows.filter(r => r.roleAccess[key] === true).length;
  }

  toggleModuleAllForRole(mod: CompareModuleGroup, role: AllRolesHeaderItem) {
    if (role.isProtected || !this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT)) {
      return;
    }
    const key = String(role.roleId);
    const nextValue = !this.isModuleAllForRole(mod, role);
    mod.rows.forEach(r => {
      r.roleAccess[key] = nextValue;
    });
  }

  setRoleAllPermissions(role: AllRolesHeaderItem, allowed: boolean) {
    if (role.isProtected || !this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT)) {
      return;
    }
    const key = String(role.roleId);
    this.compareRows.forEach(r => {
      r.roleAccess[key] = allowed;
    });
  }

  getCompareRoleGrantedCount(roleId: number): number {
    const key = String(roleId);
    return this.compareRows.filter(row => row.roleAccess[key] === true).length;
  }

  getCompareRolePercent(role: AllRolesHeaderItem): number {
    if (role.isProtected) return 100;
    if (this.compareRows.length === 0) return 0;
    return Math.round((this.getCompareRoleGrantedCount(role.roleId) / this.compareRows.length) * 100);
  }

  resetCompareChanges() {
    for (const row of this.compareRows) {
      for (const role of this.compareRoles) {
        if (role.isProtected) continue;
        const orig = this.compareOriginalMap.get(`${row.pageActionId}:${role.roleId}`) === true;
        row.roleAccess[String(role.roleId)] = orig;
      }
    }
  }

  saveCompareMatrix() {
    if (!this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT) || this.compareSaving) {
      return;
    }
    const payload: Record<string, number[]> = {};
    for (const role of this.compareRoles) {
      if (role.isProtected) continue;
      const key = String(role.roleId);
      payload[key] = this.compareRows
        .filter(row => row.roleAccess[key] === true)
        .map(row => row.pageActionId);
    }
    this.compareSaving = true;
    this.permissionService.saveAllRolesPermissionMatrix(payload).subscribe({
      next: res => {
        this.compareRoles = this.sortRolesForDisplay(res.roles || []);
        this.compareRows = (res.permissions || []).map(row => ({
          ...row,
          roleAccess: { ...row.roleAccess }
        }));
        this.captureOriginalMap();
        this.rebuildCompareSections();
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
    this.openDropdownRoleName = this.openDropdownRoleName === roleName ? null : roleName;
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
          label: this.getPageLabel(row.pageName),
          icon: this.getPageIcon(row.pageName),
          routeUrl: row.routeUrl,
          actions: {}
        };
        map.set(row.pageName, group);
      }
      group.actions[row.actionName] = row;
    }

    const order = Constants.RBAC.ROUTE_BY_PAGE.map(item => item.page);
    this.roleMatrixGroups = Array.from(map.values()).sort((a, b) => {
      const ia = order.indexOf(a.pageName);
      const ib = order.indexOf(b.pageName);
      if (ia === -1 && ib === -1) return a.label.localeCompare(b.label);
      if (ia === -1) return 1;
      if (ib === -1) return -1;
      return ia - ib;
    });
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
