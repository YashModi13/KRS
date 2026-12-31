import { Routes } from '@angular/router';
import { LoginComponent } from './components/login/login.component';
import { DashboardComponent } from './components/dashboard/dashboard.component';
import { ProjectsComponent } from './components/projects/projects.component';
import { NewTendersComponent } from './components/new-tenders/new-tenders.component';
import { DepositsComponent } from './components/deposits/deposits.component';
import { RaBillsComponent } from './components/ra-bills/ra-bills.component';
import { ApprovalsComponent } from './components/approvals/approvals.component';
import { EotComponent } from './components/eot/eot.component';
import { CompletionComponent } from './components/completion/completion.component';
import { UserManagementComponent } from './components/admin/user-management/user-management.component';
import { RoleManagementComponent } from './components/admin/role-management/role-management.component';
import { SettingsComponent } from './components/settings/settings.component';
import { DailyTasksComponent } from './components/daily-tasks/daily-tasks.component';
import { SystemErrorLogsComponent } from './components/admin/system-error-logs/system-error-logs.component';
import { MasterDataComponent } from './components/admin/master-data/master-data.component';
import { EmailSettingsComponent } from './components/admin/email-settings/email-settings.component';
import { DbBackupComponent } from './components/admin/db-backup/db-backup.component';
import { ActivityLogComponent } from './components/admin/activity-log/activity-log.component';
import { authGuard } from './auth.guard';
import { permissionGuard } from './permission.guard';
import { Constants } from './utils/constant';

export const routes: Routes = [
  { path: 'login', component: LoginComponent },
  { path: 'dashboard', component: DashboardComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.DASHBOARD } },
  { path: 'daily-tasks', component: DailyTasksComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.DAILY_TASKS } },
  { path: 'new-tenders', component: NewTendersComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.NEW_TENDERS } },
  { path: 'projects', component: ProjectsComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.PROJECTS } },
  { path: 'ra-bills', component: RaBillsComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.RA_BILLS } },
  { path: 'deposits', component: DepositsComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.DEPOSITS } },
  { path: 'approvals', component: ApprovalsComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.APPROVALS } },
  { path: 'eot', component: EotComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.TIME_EXTENSIONS } },
  { path: 'completion', component: CompletionComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.COMPLETION } },
  { path: 'admin/users', component: UserManagementComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.USER_MANAGEMENT } },
  { path: 'admin/roles', component: RoleManagementComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.ROLE_MANAGEMENT } },
  { path: 'admin/master-data', component: MasterDataComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.MASTER_DATA } },
  { path: 'admin/error-logs', component: SystemErrorLogsComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.ERROR_LOGS } },
  { path: 'admin/email-settings', component: EmailSettingsComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.EMAIL_SETTINGS } },
  { path: 'admin/db-backup', component: DbBackupComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.DB_BACKUP } },
  { path: 'admin/activity-log', component: ActivityLogComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.ACTIVITY_LOG } },
  { path: 'settings', component: SettingsComponent, canActivate: [authGuard, permissionGuard], data: { page: Constants.PAGE_KEYS.SETTINGS } },
  { path: '', redirectTo: '/dashboard', pathMatch: 'full' },
  { path: '**', redirectTo: '/dashboard' }
];
