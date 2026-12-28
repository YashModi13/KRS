import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { SystemErrorLogService, SystemErrorLog } from '../../../services/system-error-log.service';
import { Constants } from '../../../utils/constant';
import { ToastService } from '../../../services/toast.service';
import { PermissionService } from '../../../services/permission.service';
import { ConfirmDialogService } from '../../../services/confirm-dialog.service';
import { LocalDateTimePipe } from '../../../pipes/local-date-time.pipe';
import { Subject } from 'rxjs';
import { debounceTime } from 'rxjs/operators';

@Component({
  selector: 'app-system-error-logs',
  standalone: true,
  imports: [CommonModule, FormsModule, LocalDateTimePipe],
  templateUrl: './system-error-logs.component.html',
  styleUrl: './system-error-logs.component.css'
})
export class SystemErrorLogsComponent implements OnInit, OnDestroy {
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;
  private errorLogService = inject(SystemErrorLogService);
  private toastService = inject(ToastService);
  private confirmDialog = inject(ConfirmDialogService);
  readonly permissionService = inject(PermissionService);
  readonly Constants = Constants;
  readonly PAGE_KEY = Constants.PAGE_KEYS.ERROR_LOGS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly Math = Math;

  errorLogs: SystemErrorLog[] = [];
  totalElements = 0;
  totalPages = 0;

  // Filters & Pagination State
  limit = Constants.PAGINATION.DEFAULT_LIMIT;
  offset = Constants.PAGINATION.DEFAULT_OFFSET;
  pageIndex = 0;
  searchQuery = '';
  selectedStatusCode: number = 0;
  isLoading = false;

  // Selected Log Drawer / Modal
  selectedLog: SystemErrorLog | null = null;
  isCopied = false;

  private searchSubject = new Subject<void>();

  ngOnInit(): void {
    this.searchSubject.pipe(
      debounceTime(400)
    ).subscribe(() => {
      this.pageIndex = 0;
      this.offset = 0;
      this.loadErrorLogs();
    });

    this.loadErrorLogs();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.ERROR_LOGS], () => {
      this.loadErrorLogs();
    }, this.PAGE_KEY);
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  onSearchInput(): void {
    this.searchSubject.next();
  }

  onFilterChange(): void {
    this.pageIndex = 0;
    this.offset = 0;
    this.loadErrorLogs();
  }

  onLimitChange(): void {
    this.pageIndex = 0;
    this.offset = 0;
    this.loadErrorLogs();
  }

  loadErrorLogs(): void {
    this.isLoading = true;
    this.errorLogService.getErrorLogs(this.pageIndex, this.limit, this.searchQuery, this.selectedStatusCode).subscribe({
      next: (res) => {
        this.isLoading = false;
        this.errorLogs = res.content || [];
        this.totalElements = res.totalElements ?? res.page?.totalElements ?? this.errorLogs.length;
        const computedPages = this.limit > 0 ? Math.ceil(this.totalElements / this.limit) : 1;
        this.totalPages = res.totalPages ?? res.page?.totalPages ?? Math.max(1, computedPages);
      },
      error: (err) => {
        this.isLoading = false;
        console.error('Failed to fetch system error logs', err);
        this.toastService.error('Failed to load system error logs');
      }
    });
  }

  get showingText(): string {
    if (this.totalElements === 0) {
      return 'Showing 0 of 0 error records';
    }
    const start = this.pageIndex * this.limit + 1;
    const end = Math.min((this.pageIndex + 1) * this.limit, this.totalElements);
    const totalP = Math.max(1, this.totalPages);
    return `Showing ${start}–${end} of ${this.totalElements} · Page ${this.pageIndex + 1} of ${totalP}`;
  }

  get isPrevDisabled(): boolean {
    return this.pageIndex <= 0;
  }

  get isNextDisabled(): boolean {
    return (this.pageIndex + 1) >= this.totalPages;
  }

  prevPage(): void {
    if (!this.isPrevDisabled) {
      this.pageIndex--;
      this.offset = this.pageIndex * this.limit;
      this.loadErrorLogs();
    }
  }

  nextPage(): void {
    if (!this.isNextDisabled) {
      this.pageIndex++;
      this.offset = this.pageIndex * this.limit;
      this.loadErrorLogs();
    }
  }

  viewLogDetails(log: SystemErrorLog): void {
    this.selectedLog = log;
    this.isCopied = false;
  }

  closeLogDetails(): void {
    this.selectedLog = null;
    this.isCopied = false;
  }

  copyStackTrace(): void {
    if (!this.selectedLog?.stackTrace) {
      this.toastService.error('No stack trace available to copy');
      return;
    }
    navigator.clipboard.writeText(this.selectedLog.stackTrace).then(() => {
      this.isCopied = true;
      this.toastService.success('Stack trace copied to clipboard!');
      setTimeout(() => {
        this.isCopied = false;
      }, 2000);
    }).catch(err => {
      console.error('Failed to copy stack trace: ', err);
      this.toastService.error('Failed to copy to clipboard');
    });
  }

  copyFullLog(): void {
    if (!this.selectedLog) return;
    const fullText = `[${this.selectedLog.errorType || 'Exception'}]
Status: ${this.selectedLog.statusCode || 500}
Endpoint: ${this.selectedLog.httpMethod || 'GET'} ${this.selectedLog.endpoint || '-'}
User: ${this.selectedLog.userName || 'system'}
Timestamp: ${this.selectedLog.timestamp || '-'}
Message: ${this.selectedLog.message || 'No message'}

--- Stack Trace ---
${this.selectedLog.stackTrace || 'No stack trace recorded.'}`;

    navigator.clipboard.writeText(fullText).then(() => {
      this.toastService.success('Full error log details copied to clipboard!');
    }).catch(err => {
      console.error('Failed to copy error log: ', err);
      this.toastService.error('Failed to copy to clipboard');
    });
  }

  async clearLogs(): Promise<void> {
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: 'Are you sure you want to clear all system error logs from database? This action cannot be undone.',
      confirmText: 'Clear All Logs',
      variant: 'danger'
    });
    if (!confirmed) {
      return;
    }
    this.errorLogService.clearLogs().subscribe({
      next: () => {
        this.toastService.success('System error logs cleared successfully');
        this.selectedLog = null;
        this.loadErrorLogs();
      },
      error: (err) => {
        console.error('Failed to clear error logs', err);
        this.toastService.error('Failed to clear error logs');
      }
    });
  }

  getStatusBadgeClass(status?: number): string {
    if (!status) return 'badge-grey';
    if (status >= 500) return 'badge-danger';
    if (status >= 400) return 'badge-amber';
    return 'badge-completed';
  }
}
