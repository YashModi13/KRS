import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { UserService, User, Role, ManagerCandidate } from '../../../services/user.service';
import { Subject } from 'rxjs';
import { debounceTime } from 'rxjs/operators';
import { Constants } from '../../../utils/constant';
import { AuthService } from '../../../services/auth.service';
import { PermissionService, UserMatrixRow } from '../../../services/permission.service';
import { ActivatedRoute, Router } from '@angular/router';
import { ToastService } from '../../../services/toast.service';

interface UserMatrixPageGroup {
  pageName: string;
  label: string;
  routeUrl: string;
  actions: Record<string, UserMatrixRow>;
}

@Component({
  selector: 'app-user-management',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './user-management.component.html',
  styleUrls: ['./user-management.component.css']
})
export class UserManagementComponent implements OnInit, OnDestroy {
  private readonly realtimeService = inject(RealtimeService);
  private readonly route = inject(ActivatedRoute);
  private queryParamSub?: Subscription;
  private pendingEditUserId: number | null = null;
  private wsSub?: Subscription;
  users: User[] = [];
  totalUsers: number = 0;
  limit: number = 10;
  offset: number = 0;
  
  roles: Role[] = [];
  managers: ManagerCandidate[] = [];
  
  addingUser: Partial<User> | null = null;
  editingUser: User | null = null;
  changingPasswordUser: User | null = null;
  confirmPassword = '';
  showNewPassword = false;
  showConfirmPassword = false;
  isCopied = false;
  openDropdownUsername: string | null = null;
  isRoleDropdownOpen: boolean = false;
  
  isUsernameValidating = false;
  isEmailValidating = false;
  usernameError: string | null = null;
  emailError: string | null = null;
  usernameTimeout: any;
  emailTimeout: any;
  passwordValidation = {
    length: false,
    upper: false,
    lower: false,
    number: false,
    special: false,
    match: false
  };

  sortColumn: string = 'username';
  sortDirection: 'asc' | 'desc' = 'asc';

  filters: any = {
    username: '',
    email: '',
    status: '',
    roleId: '',
    reportedToUserId: ''
  };

  private filterSubject = new Subject<void>();

  // User Permission Override Modal State
  readonly actionOrder = Constants.RBAC.ACTION_ORDER;
  readonly superAdminNote = Constants.RBAC.SUPER_ADMIN_NOTE;
  readonly PAGE_KEY = Constants.PAGE_KEYS.USER_MANAGEMENT;
  readonly ACTION = Constants.ACTION_KEYS;
  permissionUser: User | null = null;
  userMatrixRows: UserMatrixRow[] = [];
  userMatrixGroups: UserMatrixPageGroup[] = [];
  userMatrixRoles: string[] = [];
  userMatrixSuperAdmin = false;
  userMatrixLoading = false;
  userMatrixSaving = false;
  userMatrixSearch = '';

  constructor(
    private userService: UserService,
    private authService: AuthService,
    public permissionService: PermissionService,
    private router: Router,
    private toastService: ToastService
  ) {}

  ngOnInit() {
    this.filterSubject.pipe(
      debounceTime(400)
    ).subscribe(() => {
      this.offset = 0;
      this.loadUsers();
    });

    this.loadUsers();
    this.loadRoles();
    this.loadManagers();

    this.queryParamSub = this.route.queryParams.subscribe(params => {
      const editId = Number(params['editId']);
      if (editId > 0) {
        this.pendingEditUserId = editId;
        this.tryOpenPendingEditUser();
        this.router.navigate([], { queryParams: { editId: null }, queryParamsHandling: 'merge', replaceUrl: true });
      }
    });

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent(
      [T.USERS, T.ROLES, T.PERMISSIONS],
      () => {
        this.loadUsers();
        this.loadRoles();
        this.loadManagers();
      },
      Constants.PAGE_KEYS.USER_MANAGEMENT
    );
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
    this.queryParamSub?.unsubscribe();
  }

  private tryOpenPendingEditUser(): void {
    if (!this.pendingEditUserId) {
      return;
    }
    if (!this.permissionService.can(Constants.PAGE_KEYS.USER_MANAGEMENT, Constants.ACTION_KEYS.EDIT)) {
      this.pendingEditUserId = null;
      return;
    }
    const targetId = this.pendingEditUserId;
    const found = this.users.find(u => u.id === targetId);
    if (found) {
      this.pendingEditUserId = null;
      this.editUser(found);
      return;
    }
    this.userService.getUsers(100, 0).subscribe({
      next: res => {
        const match = (res.data || []).find(u => u.id === targetId);
        if (match && this.pendingEditUserId === targetId) {
          this.pendingEditUserId = null;
          this.editUser(match);
        }
      }
    });
  }

  onFilterChange() {
    this.filterSubject.next();
  }

  loadUsers() {
    const apiFilters = {
      ...this.filters,
      sortBy: this.sortColumn,
      sortDir: this.sortDirection
    };
    this.userService.getUsers(this.limit, this.offset, apiFilters).subscribe(res => {
      this.users = res.data;
      this.totalUsers = res.total;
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
    this.loadUsers();
  }

  changePageLimit(newLimit: number) {
    this.limit = newLimit;
    this.offset = 0;
    this.loadUsers();
  }

  nextPage() {
    if (this.offset + this.limit < this.totalUsers) {
      this.offset += this.limit;
      this.loadUsers();
    }
  }

  prevPage() {
    if (this.offset >= this.limit) {
      this.offset -= this.limit;
      this.loadUsers();
    }
  }

  loadRoles() {
    this.userService.getRoles(100, 0).subscribe(res => this.roles = res.data);
  }

  loadManagers(): void {
    this.userService.getReportingCandidates().subscribe({
      next: rows => {
        this.managers = rows || [];
      },
      error: () => {
        this.managers = [];
      }
    });
  }

  getManagerOptions(excludeUserId?: number | null): ManagerCandidate[] {
    if (!excludeUserId) {
      return this.managers;
    }
    return this.managers.filter(m => m.id !== excludeUserId);
  }

  isSuperAdminRoleList(roles?: Role[]): boolean {
    if (!roles || roles.length === 0) {
      return false;
    }
    return roles.some(r => {
      const normalized = (r?.name || '').replace(/^ROLE_/i, '').trim().toUpperCase();
      return normalized === Constants.AUTH.SUPER_ADMIN_ROLE;
    });
  }

  isReportedToRequired(target: Partial<User> | null): boolean {
    if (!target) {
      return false;
    }
    return !this.isSuperAdminRoleList(target.roles);
  }

  isReportedToMissing(target: Partial<User> | null): boolean {
    return this.isReportedToRequired(target) && !target?.reportedToUserId;
  }

  editUser(user: User) {
    this.editingUser = {
      ...user,
      reportedToUserId: user.reportedToUserId ?? null,
      roles: [...user.roles]
    };
    this.loadManagers();
  }

  cancelEdit() {
    this.editingUser = null;
    this.usernameError = null;
    this.emailError = null;
    this.isRoleDropdownOpen = false;
  }

  get isCurrentSuperAdmin(): boolean {
    return this.authService.isSuperAdmin();
  }

  toggleRole(role: Role) {
    if (!this.isCurrentSuperAdmin) {
      return;
    }
    if (this.editingUser) {
      this.editingUser.roles = [role];
    } else if (this.addingUser) {
      this.addingUser.roles = [role];
    }
    this.isRoleDropdownOpen = false;
  }

  saveUser() {
    if (!this.editingUser || this.usernameError || this.emailError || this.isUsernameValidating || this.isEmailValidating) return;
    if (!this.editingUser.roles || this.editingUser.roles.length === 0) {
      this.toastService.error('Please assign a role to the user');
      return;
    }
    if (this.isReportedToMissing(this.editingUser)) {
      this.toastService.error(Constants.USER_MANAGEMENT.REPORTED_TO_REQUIRED_MSG);
      return;
    }

    // Check if the user being edited is the currently logged-in user
    const originalUser = this.users.find(u => u.id === this.editingUser!.id);
    const wasSelf = !!(originalUser && originalUser.username === this.authService.getUsername());
    const oldRoleIds = (originalUser?.roles || []).map(r => r.id).filter(Boolean).sort().join(',');
    const newRoleIds = (this.editingUser.roles || []).map(r => r.id).filter(Boolean).sort().join(',');
    const usernameChanged = !!originalUser && originalUser.username !== this.editingUser.username;
    const roleChanged = !!originalUser && oldRoleIds !== newRoleIds;
    const mustRelogin = wasSelf && (usernameChanged || roleChanged);

    const payload: Partial<User> = {
      id: this.editingUser.id,
      username: this.editingUser.username,
      email: this.editingUser.email,
      twoFactorEnabled: this.editingUser.twoFactorEnabled,
      isActive: this.editingUser.isActive
    };
    if (this.isCurrentSuperAdmin) {
      payload.roles = this.editingUser.roles;
      payload.reportedToUserId = this.editingUser.reportedToUserId ?? null;
      payload.updateReportedTo = true;
    }

    this.userService.updateUser(this.editingUser.id, payload, null).subscribe({
      next: () => {
        if (mustRelogin) {
          // Username or role changed for the currently logged-in user, so the JWT token is stale.
          this.authService.logout();
          this.toastService.success(Constants.MESSAGES.SUCCESS.PROFILE_CHANGED_SELF);
          this.router.navigate(['/login']);
        } else {
          this.toastService.success(Constants.MESSAGES.SUCCESS.DEFAULT_UPDATE);
          this.loadUsers();
          this.loadManagers();
          this.editingUser = null;
          this.isRoleDropdownOpen = false;
        }
      }
    });
  }

  validateUsername() {
    clearTimeout(this.usernameTimeout);
    this.usernameError = null;
    this.isUsernameValidating = false;
    const userToValidate = this.addingUser || this.editingUser;
    
    if (!userToValidate?.username || userToValidate.username.trim() === '') {
      this.usernameError = 'Username is required';
      return;
    }
    
    this.isUsernameValidating = true;
    this.usernameTimeout = setTimeout(() => {
      this.userService.checkUsernameExists(userToValidate!.username!, userToValidate!.id).subscribe(exists => {
        this.isUsernameValidating = false;
        if (exists) {
          this.usernameError = 'Username already exists';
        }
      });
    }, 500);
  }

  validateEmail() {
    clearTimeout(this.emailTimeout);
    this.emailError = null;
    this.isEmailValidating = false;
    const userToValidate = this.addingUser || this.editingUser;
    
    if (!userToValidate?.email || userToValidate.email.trim() === '') {
      this.emailError = 'Email is required';
      return;
    }
    
    const emailRegex = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
    if (!emailRegex.test(userToValidate.email)) {
      this.emailError = 'Invalid email format';
      return;
    }

    this.isEmailValidating = true;
    this.emailTimeout = setTimeout(() => {
      this.userService.checkEmailExists(userToValidate!.email!, userToValidate!.id).subscribe(exists => {
        this.isEmailValidating = false;
        if (exists) {
          this.emailError = 'Email already exists';
        }
      });
    }, 500);
  }

  openChangePassword(user: User) {
    this.changingPasswordUser = { ...user, password: '' };
    this.confirmPassword = '';
    this.showNewPassword = false;
    this.showConfirmPassword = false;
    this.validatePassword();
  }

  cancelChangePassword() {
    this.changingPasswordUser = null;
    this.confirmPassword = '';
  }

  validatePassword() {
    const userToValidate = this.changingPasswordUser || this.addingUser;
    const p = userToValidate?.password || '';
    this.passwordValidation.length = p.length >= 8;
    this.passwordValidation.upper = /[A-Z]/.test(p);
    this.passwordValidation.lower = /[a-z]/.test(p);
    this.passwordValidation.number = /[0-9]/.test(p);
    this.passwordValidation.special = /[!@#$%^&*(),.?":{}|<>]/.test(p);
    this.passwordValidation.match = p === this.confirmPassword && p.length > 0;
  }

  get isPasswordValid(): boolean {
    return this.passwordValidation.length && 
           this.passwordValidation.upper && 
           this.passwordValidation.lower && 
           this.passwordValidation.number && 
           this.passwordValidation.special && 
           this.passwordValidation.match;
  }

  generatePassword() {
    const upper = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ';
    const lower = 'abcdefghijklmnopqrstuvwxyz';
    const num = '0123456789';
    const special = '!@#$%^&*()_+';
    const all = upper + lower + num + special;
    
    const randIndex = (max: number): number => {
      const arr = new Uint32Array(1);
      crypto.getRandomValues(arr);
      return arr[0] % max;
    };

    const chars: string[] = [
      upper[randIndex(upper.length)],
      lower[randIndex(lower.length)],
      num[randIndex(num.length)],
      special[randIndex(special.length)]
    ];

    for (let i = 0; i < 8; i++) {
      chars.push(all[randIndex(all.length)]);
    }

    // Fisher-Yates shuffle using CSPRNG
    for (let i = chars.length - 1; i > 0; i--) {
      const j = randIndex(i + 1);
      [chars[i], chars[j]] = [chars[j], chars[i]];
    }

    const pass = chars.join('');
    
    if (this.changingPasswordUser) {
      this.changingPasswordUser.password = pass;
    } else if (this.addingUser) {
      this.addingUser.password = pass;
    }
    
    this.confirmPassword = pass;
    this.validatePassword();
  }

  copyCredentials() {
    const userToShare = this.changingPasswordUser || this.addingUser;
    if (!userToShare || !userToShare.password) return;
    
    const baseUrl = window.location.origin;
    const rolesStr = (userToShare.roles || []).map(r => r.name).join(', ') || 'User';
    const pwd = userToShare.password;
    
    const message = Constants.USER_MANAGEMENT.CREDENTIALS_SHARE_TEMPLATE
      .replace('{{APP_NAME}}', Constants.APP.NAME)
      .replace('{{URL}}', baseUrl)
      .replace('{{USERNAME}}', userToShare.username || '')
      .replace('{{EMAIL}}', userToShare.email || '')
      .replace('{{PASSWORD}}', pwd)
      .replace('{{ROLES}}', rolesStr);
    
    const setSuccess = () => {
      this.isCopied = true;
      this.toastService.success('User credentials copied to clipboard!');
      setTimeout(() => this.isCopied = false, 2500);
    };

    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(message).then(setSuccess).catch(() => {
        this.fallbackCopyText(message);
        setSuccess();
      });
    } else {
      this.fallbackCopyText(message);
      setSuccess();
    }
  }

  private fallbackCopyText(text: string) {
    const textArea = document.createElement('textarea');
    textArea.value = text;
    textArea.style.position = 'fixed';
    textArea.style.opacity = '0';
    document.body.appendChild(textArea);
    textArea.focus();
    textArea.select();
    try {
      document.execCommand('copy');
    } catch (err) {
      // Clipboard fallback unavailable in restricted browser contexts
    }
    document.body.removeChild(textArea);
  }

  savePassword() {
    if (!this.changingPasswordUser || !this.isPasswordValid) return;
    const userId = this.changingPasswordUser.id;
    const password = this.changingPasswordUser.password!;
    const usernameChanged = this.changingPasswordUser.username;
    
    this.userService.changePassword(userId, password).subscribe({
      next: () => {
        // Check if the user changed their own password
        if (this.authService.getUsername() === usernameChanged) {
          this.authService.logout();
          this.toastService.success(Constants.MESSAGES.SUCCESS.PASSWORD_CHANGED_SELF);
          this.router.navigate(['/login']);
        } else {
          this.loadUsers();
          this.changingPasswordUser = null;
          this.confirmPassword = '';
        }
      },
      error: () => {}
    });
  }

  openAddUser() {
    if (!this.isCurrentSuperAdmin) {
      this.toastService.error('Only SUPER_ADMIN can create users with roles and reporting hierarchy.');
      return;
    }
    this.addingUser = {
      username: '',
      email: '',
      password: '',
      roles: [],
      isActive: true,
      twoFactorEnabled: false,
      reportedToUserId: null
    };
    this.loadManagers();
    this.usernameError = null;
    this.emailError = null;
    this.confirmPassword = '';
    this.showNewPassword = false;
    this.showConfirmPassword = false;
    this.validatePassword();
  }

  cancelAdd() {
    this.addingUser = null;
    this.usernameError = null;
    this.emailError = null;
  }

  createUser() {
    if (!this.addingUser || !this.isPasswordValid || this.usernameError || this.emailError || this.isUsernameValidating || this.isEmailValidating) return;
    
    // Check if roles are selected
    if (!this.addingUser.roles || this.addingUser.roles.length === 0) {
      this.toastService.error("Please assign a role to the user");
      return;
    }
    if (this.isReportedToMissing(this.addingUser)) {
      this.toastService.error(Constants.USER_MANAGEMENT.REPORTED_TO_REQUIRED_MSG);
      return;
    }

    this.userService.createUser(this.addingUser as User).subscribe({
      next: () => {
        this.filters = { username: '', email: '', status: '', roleId: '', reportedToUserId: '' };
        this.sortColumn = 'username';
        this.sortDirection = 'asc';
        this.offset = 0;
        this.loadUsers();
        this.loadManagers();
        this.addingUser = null;
      }
    });
  }

  toggleActive(user: User) {
    const updated = { ...user, isActive: !user.isActive };
    this.userService.updateUser(updated.id, updated).subscribe(() => {
      this.loadUsers();
    });
  }

  toggleTwoFactor(user: User) {
    const nextValue = !user.twoFactorEnabled;
    if (nextValue && (!user.email || !user.email.trim())) {
      this.toastService.error('A valid email address is required to enable 2FA.');
      return;
    }
    this.userService.updateUser(user.id, { twoFactorEnabled: nextValue }).subscribe(() => {
      this.loadUsers();
    });
  }

  hasRole(roleId: number | undefined): boolean {
    const targetUser = this.editingUser || this.addingUser;
    if (!targetUser || roleId === undefined) return false;
    return targetUser.roles?.some(r => r.id === roleId) || false;
  }

  toggleDropdown(username: string, event: Event) {
    event.stopPropagation();
    if (this.openDropdownUsername === username) {
      this.openDropdownUsername = null;
    } else {
      this.openDropdownUsername = username;
    }
  }

  closeDropdown() {
    this.openDropdownUsername = null;
  }

  toggleRoleDropdown(event: Event) {
    event.stopPropagation();
    this.isRoleDropdownOpen = !this.isRoleDropdownOpen;
  }

  editPermissions(user: User) {
    if (!user.id) return;
    this.permissionUser = user;
    this.userMatrixLoading = true;
    this.userMatrixSearch = '';
    this.userMatrixRows = [];
    this.userMatrixGroups = [];
    this.userMatrixRoles = [];
    this.permissionService.getUserPermissionMatrix(user.id).subscribe({
      next: res => {
        this.userMatrixSuperAdmin = Boolean(res.isSuperAdmin);
        this.userMatrixRoles = res.roles || [];
        this.userMatrixRows = (res.permissions || []).map(p => ({ ...p }));
        this.rebuildUserMatrixGroups();
        this.userMatrixLoading = false;
      },
      error: () => {
        this.userMatrixLoading = false;
        this.permissionUser = null;
      }
    });
  }

  closePermissionsModal() {
    this.permissionUser = null;
    this.userMatrixRows = [];
    this.userMatrixGroups = [];
    this.userMatrixRoles = [];
    this.userMatrixSuperAdmin = false;
    this.userMatrixSearch = '';
  }

  private rebuildUserMatrixGroups() {
    const map = new Map<string, UserMatrixPageGroup>();
    for (const row of this.userMatrixRows) {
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
    this.userMatrixGroups = Array.from(map.values());
  }

  get filteredUserMatrixGroups(): UserMatrixPageGroup[] {
    const q = this.userMatrixSearch.trim().toLowerCase();
    if (!q) {
      return this.userMatrixGroups;
    }
    return this.userMatrixGroups.filter(g =>
      g.label.toLowerCase().includes(q) || g.pageName.toLowerCase().includes(q) || (g.routeUrl || '').toLowerCase().includes(q)
    );
  }

  getPageIcon(pageName: string): string {
    return Constants.RBAC.PAGE_ICONS[pageName] || '📄';
  }

  getPageIconUrl(pageName: string): string | null {
    return Constants.RBAC.PAGE_ICON_URLS[pageName] || null;
  }

  getOverrideCount(): number {
    return this.userMatrixRows.filter(r => r.userOverride !== null).length;
  }

  cycleUserOverride(row: UserMatrixRow) {
    if (this.userMatrixSuperAdmin) return;
    if (row.userOverride === null) {
      row.userOverride = true;
    } else if (row.userOverride === true) {
      row.userOverride = false;
    } else {
      row.userOverride = null;
    }
    row.effectiveAllowed = row.userOverride !== null ? row.userOverride : row.roleGranted;
  }

  resetAllOverrides() {
    if (this.userMatrixSuperAdmin) return;
    this.userMatrixRows.forEach(row => {
      row.userOverride = null;
      row.effectiveAllowed = row.roleGranted;
    });
  }

  saveUserPermissions() {
    if (!this.permissionUser?.id || this.userMatrixSuperAdmin || this.userMatrixSaving) return;
    this.userMatrixSaving = true;
    const isSelf = this.permissionUser.username === this.authService.getUsername();
    const payload = this.userMatrixRows.map(row => ({
      pageActionId: row.pageActionId,
      isAllowed: row.userOverride
    }));
    this.permissionService.saveUserPermissions(this.permissionUser.id, payload).subscribe({
      next: () => {
        this.userMatrixSaving = false;
        if (isSelf) {
          this.permissionService.loadMyPermissions(true).subscribe();
        }
        this.closePermissionsModal();
      },
      error: () => {
        this.userMatrixSaving = false;
      }
    });
  }
}

