import { Component, OnInit, OnDestroy, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import {
  ActivityLogEntry,
  ActivityLogFilters,
  ActivityLogService
} from '../../../services/activity-log.service';
import { Project, ProjectService } from '../../../services/project.service';
import { PermissionService } from '../../../services/permission.service';
import { ToastService } from '../../../services/toast.service';
import { RealtimeService } from '../../../services/realtime.service';
import { formatIstDateTime } from '../../../utils/date-time.util';
import { Constants } from '../../../utils/constant';

interface DiffField {
  field: string;
  label: string;
  oldValue?: string | null;
  newValue?: string | null;
}

@Component({
  selector: 'app-activity-log',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './activity-log.component.html',
  styleUrl: './activity-log.component.css'
})
export class ActivityLogComponent implements OnInit, OnDestroy {
  private readonly activityLogService = inject(ActivityLogService);
  private readonly projectService = inject(ProjectService);
  private readonly permissionService = inject(PermissionService);
  private readonly router = inject(Router);
  private readonly toastService = inject(ToastService);
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;

  readonly pageSizes = Constants.PAGINATION.OPTIONS;
  logs: ActivityLogEntry[] = [];
  filtersMeta: ActivityLogFilters = { users: [], modules: [], actions: [] };

  searchText = '';
  fromDate = '';
  toDate = '';
  selectedUser = '';
  selectedModule = '';
  selectedAction = '';
  selectedProjectId: number | null = null;
  projectOptions: Project[] = [];

  page = 0;
  size = 25;
  total = 0;
  totalPages = 0;
  isLoading = false;

  selectedLog: ActivityLogEntry | null = null;
  selectedDiffs: DiffField[] = [];

  ngOnInit(): void {
    this.loadFilterOptions();
    this.loadLogs();
    this.wsSub = this.realtimeService.events$.subscribe(ev => {
      if (ev.topics?.includes('ALL') || ev.topics?.includes('USERS')) {
        this.loadLogs(false);
      }
    });
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  loadFilterOptions(): void {
    this.activityLogService.getFilterOptions().subscribe({
      next: res => {
        this.filtersMeta = res || { users: [], modules: [], actions: [] };
      },
      error: () => {
        this.filtersMeta = { users: [], modules: [], actions: [] };
      }
    });
    this.projectService.getAllProjects(500, 0).subscribe({
      next: (res: any) => {
        this.projectOptions = Array.isArray(res) ? res : (res?.content || res?.data || []);
      },
      error: () => { this.projectOptions = []; }
    });
  }

  loadLogs(resetPage: boolean = false): void {
    if (resetPage) {
      this.page = 0;
    }
    this.isLoading = true;
    this.activityLogService.search({
      fromDate: this.fromDate || undefined,
      toDate: this.toDate || undefined,
      username: this.selectedUser || undefined,
      module: this.selectedModule || undefined,
      action: this.selectedAction || undefined,
      projectId: this.selectedProjectId || undefined,
      search: this.searchText || undefined,
      page: this.page,
      size: this.size
    }).subscribe({
      next: res => {
        this.logs = res.data || [];
        this.total = res.total || 0;
        this.page = res.page || 0;
        this.totalPages = res.totalPages || 0;
        this.isLoading = false;
      },
      error: () => {
        this.isLoading = false;
        this.toastService.error('Failed to load activity logs.');
      }
    });
  }

  clearFilters(): void {
    this.searchText = '';
    this.fromDate = '';
    this.toDate = '';
    this.selectedUser = '';
    this.selectedModule = '';
    this.selectedAction = '';
    this.selectedProjectId = null;
    this.loadLogs(true);
  }

  formatIst(ts: string): string {
    return `${formatIstDateTime(ts, true)} IST`;
  }

  getActionClass(action: string): string {
    const a = (action || '').toUpperCase();
    if (a === 'CREATE' || a === 'AWARD') return 'badge-create';
    if (a === 'DELETE') return 'badge-delete';
    if (a === 'SUBMIT' || a === 'UPLOAD') return 'badge-submit';
    if (a === 'ROLLBACK') return 'badge-rollback';
    return 'badge-update';
  }

  openDetail(entry: ActivityLogEntry): void {
    this.selectedLog = entry;
    this.selectedDiffs = this.parseChanges(entry.changesJson);
  }

  closeDetail(): void {
    this.selectedLog = null;
    this.selectedDiffs = [];
  }

  openRecord(entry: ActivityLogEntry, event?: Event): void {
    if (event) {
      event.stopPropagation();
    }
    if (!entry.targetRoute) {
      this.toastService.info('No direct page link available for this entry.');
      return;
    }
    if (!this.permissionService.canViewPage(entry.moduleKey)) {
      this.toastService.warning('You do not have permission to open this module.');
      return;
    }
    this.router.navigateByUrl(entry.targetRoute);
  }

  changePage(delta: number): void {
    const target = this.page + delta;
    if (target < 0 || (this.totalPages > 0 && target >= this.totalPages)) {
      return;
    }
    this.page = target;
    this.loadLogs();
  }

  private parseChanges(raw?: string | null): DiffField[] {
    if (!raw) return [];
    try {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed?.fields)) {
        return parsed.fields as DiffField[];
      }
      return [];
    } catch {
      return [];
    }
  }
}
