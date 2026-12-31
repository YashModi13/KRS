import { Component, OnInit, OnDestroy, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { Subject, Subscription } from 'rxjs';
import { debounceTime, distinctUntilChanged, filter } from 'rxjs/operators';
import {
  ActivityLogEntry,
  ActivityLogFilters,
  ActivityLogService,
  ActivityLogSummary
} from '../../../services/activity-log.service';
import { PermissionService } from '../../../services/permission.service';
import { ToastService } from '../../../services/toast.service';
import { RealtimeService } from '../../../services/realtime.service';
import { LoadingService } from '../../../services/loading.service';
import { formatIstDateTime, getTodayIstIso } from '../../../utils/date-time.util';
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
  private readonly permissionService = inject(PermissionService);
  private readonly router = inject(Router);
  private readonly toastService = inject(ToastService);
  private readonly realtimeService = inject(RealtimeService);
  private readonly loadingService = inject(LoadingService);

  private readonly searchSubject = new Subject<string>();
  private wsSub?: Subscription;
  private searchSub?: Subscription;

  readonly pageSizes = Constants.PAGINATION.OPTIONS;
  readonly ICONS = Constants.ICONS;

  logs: ActivityLogEntry[] = [];
  filtersMeta: ActivityLogFilters = { users: [], modules: [], actions: [], projects: [] };
  summary: ActivityLogSummary = { total: 0, created: 0, updated: 0, deleted: 0 };

  searchText = '';
  fromDate = '';
  toDate = '';
  selectedUser = '';
  selectedModule = '';
  selectedAction = '';
  selectedProjectId: number | null = null;
  activePreset: 'all' | 'today' | '7d' | '30d' | 'custom' = 'all';

  page = 0;
  size = 25;
  total = 0;
  totalPages = 0;
  isLoading = false;

  selectedLog: ActivityLogEntry | null = null;
  selectedDiffs: DiffField[] = [];

  ngOnInit(): void {
    this.searchSub = this.searchSubject.pipe(
      debounceTime(320),
      distinctUntilChanged()
    ).subscribe(() => this.loadLogs(true));

    this.loadFilterOptions();
    this.loadLogs();

    this.wsSub = this.realtimeService.events$.pipe(
      filter(ev => ev.type === 'DATA_CHANGED'),
      filter(ev => (ev.topics || []).some(t => t !== 'PRESENCE' && t !== 'NOTIFICATIONS')),
      debounceTime(500)
    ).subscribe(() => {
      this.loadingService.runSilently(() => {
        this.loadFilterOptions();
        this.loadLogs(false);
      });
    });
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
    this.searchSub?.unsubscribe();
  }

  get hasActiveFilters(): boolean {
    return !!this.searchText.trim()
      || !!this.fromDate
      || !!this.toDate
      || !!this.selectedUser
      || !!this.selectedModule
      || !!this.selectedAction
      || this.selectedProjectId !== null;
  }

  get showingFrom(): number {
    return this.total === 0 ? 0 : this.page * this.size + 1;
  }

  get showingTo(): number {
    return Math.min((this.page + 1) * this.size, this.total);
  }

  get displayTotalPages(): number {
    return Math.max(1, this.totalPages);
  }

  get visiblePages(): number[] {
    const totalP = this.displayTotalPages;
    const maxButtons = 5;
    let start = Math.max(0, this.page - Math.floor(maxButtons / 2));
    const end = Math.min(totalP - 1, start + maxButtons - 1);
    start = Math.max(0, end - maxButtons + 1);
    const pages: number[] = [];
    for (let i = start; i <= end; i++) {
      pages.push(i);
    }
    return pages;
  }

  loadFilterOptions(): void {
    this.activityLogService.getFilterOptions().subscribe({
      next: res => {
        this.filtersMeta = {
          users: res?.users || [],
          modules: res?.modules || [],
          actions: res?.actions || [],
          projects: res?.projects || [],
          summary: res?.summary
        };
        if (res?.summary) {
          this.summary = res.summary;
        }
      },
      error: () => {
        this.filtersMeta = { users: [], modules: [], actions: [], projects: [] };
      }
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

  refreshAll(): void {
    this.loadFilterOptions();
    this.loadLogs(false);
  }

  onSearchInput(): void {
    this.searchSubject.next(this.searchText);
  }

  applyDatePreset(preset: 'all' | 'today' | '7d' | '30d'): void {
    this.activePreset = preset;
    const todayIso = getTodayIstIso();
    if (preset === 'all') {
      this.fromDate = '';
      this.toDate = '';
    } else if (preset === 'today') {
      this.fromDate = todayIso;
      this.toDate = todayIso;
    } else {
      const daysBack = preset === '7d' ? 6 : 29;
      this.fromDate = this.shiftIsoDate(todayIso, -daysBack);
      this.toDate = todayIso;
    }
    this.loadLogs(true);
  }

  onManualDateChange(): void {
    this.activePreset = (this.fromDate || this.toDate) ? 'custom' : 'all';
    this.loadLogs(true);
  }

  clearFilters(): void {
    this.searchText = '';
    this.fromDate = '';
    this.toDate = '';
    this.selectedUser = '';
    this.selectedModule = '';
    this.selectedAction = '';
    this.selectedProjectId = null;
    this.activePreset = 'all';
    this.loadLogs(true);
  }

  formatIst(ts: string): string {
    return `${formatIstDateTime(ts, true)} IST`;
  }

  formatIstDate(ts: string): string {
    const full = formatIstDateTime(ts, false);
    return full.split(',')[0] || full;
  }

  formatIstTime(ts: string): string {
    const full = formatIstDateTime(ts, true);
    const parts = full.split(',');
    return parts.length > 1 ? `${parts[1].trim()} IST` : full;
  }

  getUserInitial(name?: string | null): string {
    const trimmed = (name || '?').trim();
    return trimmed ? trimmed.charAt(0).toUpperCase() : '?';
  }

  getDiffCount(entry: ActivityLogEntry): number {
    return this.parseChanges(entry.changesJson).length;
  }

  getActionClass(action: string): string {
    const a = (action || '').toUpperCase();
    if (a === 'CREATE' || a === 'AWARD') return 'badge-create';
    if (a === 'DELETE') return 'badge-delete';
    if (a === 'SUBMIT' || a === 'UPLOAD') return 'badge-submit';
    if (a === 'ROLLBACK') return 'badge-rollback';
    return 'badge-update';
  }

  isMobileDevice(device?: string | null): boolean {
    const d = (device || '').toLowerCase();
    return d.includes('android') || d.includes('ios') || d.includes('iphone') || d.includes('ipad');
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

  goToPage(target: number): void {
    const maxPage = Math.max(0, this.totalPages - 1);
    if (target < 0 || target > maxPage || target === this.page) {
      return;
    }
    this.page = target;
    this.loadLogs();
  }

  changePage(delta: number): void {
    this.goToPage(this.page + delta);
  }

  private shiftIsoDate(dateIso: string, deltaDays: number): string {
    const [y, m, d] = dateIso.split('-').map(Number);
    const dt = new Date(Date.UTC(y, m - 1, d + deltaDays));
    return dt.toISOString().slice(0, 10);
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
