import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {
  DbBackupConfig,
  DbBackupHistory,
  DbBackupService,
  DbBackupSummary
} from '../../../services/db-backup.service';
import { PermissionService } from '../../../services/permission.service';
import { ToastService } from '../../../services/toast.service';
import { ConfirmDialogService } from '../../../services/confirm-dialog.service';
import { LocalDateTimePipe } from '../../../pipes/local-date-time.pipe';
import { Constants } from '../../../utils/constant';

@Component({
  selector: 'app-db-backup',
  standalone: true,
  imports: [CommonModule, FormsModule, LocalDateTimePipe],
  templateUrl: './db-backup.component.html',
  styleUrl: './db-backup.component.css'
})
export class DbBackupComponent implements OnInit, OnDestroy {
  private readonly dbBackupService = inject(DbBackupService);
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  readonly permissionService = inject(PermissionService);

  readonly PAGE_KEY = Constants.PAGE_KEYS.DB_BACKUP;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly LABELS = Constants.DB_BACKUP;

  summary: DbBackupSummary | null = null;
  history: DbBackupHistory[] = [];
  historyFilter: 'ALL' | 'DOWNLOAD' | 'SCHEDULED_BACKUP' | 'UPLOAD' | 'AUTO_BACKUP' | 'FAILED' = 'ALL';
  showTablesList = false;

  schedulerConfig: DbBackupConfig = {
    schedulerEnabled: false,
    frequency: Constants.DB_BACKUP.DEFAULT_FREQUENCY,
    scheduleTime: Constants.DB_BACKUP.DEFAULT_TIME,
    dayOfWeek: Constants.DB_BACKUP.DEFAULT_DAY,
    intervalHours: Constants.DB_BACKUP.DEFAULT_INTERVAL_HOURS,
    timezone: Constants.DB_BACKUP.DEFAULT_TIMEZONE
  };
  isSavingConfig = false;
  isRunningScheduledNow = false;

  selectedFile: File | null = null;
  createSafetyBackup = true;
  isDownloading = false;
  isRestoring = false;
  isLoadingHistory = false;
  selectedErrorLog: DbBackupHistory | null = null;

  ngOnInit(): void {
    this.refreshAll();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.DB_BACKUP], () => {
      this.refreshAll();
    }, this.PAGE_KEY);
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  get canEdit(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT);
  }

  get canExport(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EXPORT);
  }

  get canRunScheduledNow(): boolean {
    return this.canExport || this.canEdit;
  }

  get canUpload(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.UPLOAD);
  }

  get canDelete(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.DELETE);
  }

  get filteredHistory(): DbBackupHistory[] {
    if (this.historyFilter === 'ALL') {
      return this.history;
    }
    if (this.historyFilter === 'FAILED') {
      return this.history.filter(h => h.status === 'FAILED');
    }
    return this.history.filter(h => h.operationType === this.historyFilter);
  }

  get totalRestoresCount(): number {
    return this.history.filter(h => h.operationType === 'UPLOAD').length;
  }

  get totalScheduledCount(): number {
    return this.history.filter(h => h.operationType === 'SCHEDULED_BACKUP').length;
  }

  refreshAll(): void {
    this.loadSummary();
    this.loadConfig();
    this.loadHistory();
  }

  loadConfig(): void {
    this.dbBackupService.getConfig().subscribe({
      next: cfg => {
        if (cfg) {
          this.schedulerConfig = {
            ...cfg,
            schedulerEnabled: Boolean(cfg.schedulerEnabled),
            frequency: cfg.frequency || this.LABELS.DEFAULT_FREQUENCY,
            scheduleTime: cfg.scheduleTime || this.LABELS.DEFAULT_TIME,
            dayOfWeek: cfg.dayOfWeek || this.LABELS.DEFAULT_DAY,
            intervalHours: cfg.intervalHours || this.LABELS.DEFAULT_INTERVAL_HOURS,
            timezone: cfg.timezone || this.LABELS.DEFAULT_TIMEZONE
          };
        }
      },
      error: () => {
        // Keep current defaults when config load fails
      }
    });
  }

  saveSchedulerConfig(): void {
    if (!this.canEdit || this.isSavingConfig) {
      return;
    }
    this.isSavingConfig = true;
    this.dbBackupService.updateConfig(this.schedulerConfig).subscribe({
      next: res => {
        this.isSavingConfig = false;
        if (res?.config) {
          this.schedulerConfig = { ...res.config };
        }
      },
      error: () => {
        this.isSavingConfig = false;
      }
    });
  }

  runScheduledBackupNow(): void {
    if (!this.canRunScheduledNow || this.isRunningScheduledNow) {
      return;
    }
    this.isRunningScheduledNow = true;
    this.dbBackupService.runScheduledBackupNow().subscribe({
      next: () => {
        this.isRunningScheduledNow = false;
        this.loadConfig();
        this.loadHistory();
      },
      error: () => {
        this.isRunningScheduledNow = false;
        this.loadConfig();
        this.loadHistory();
      }
    });
  }

  loadSummary(): void {
    this.dbBackupService.getSummary().subscribe({
      next: res => {
        this.summary = res;
      },
      error: () => {
        this.summary = null;
      }
    });
  }

  loadHistory(): void {
    this.isLoadingHistory = true;
    this.dbBackupService.getHistory().subscribe({
      next: rows => {
        this.history = rows || [];
        this.isLoadingHistory = false;
      },
      error: () => {
        this.isLoadingHistory = false;
      }
    });
  }

  downloadFullSql(): void {
    if (!this.canExport || this.isDownloading) {
      return;
    }
    this.isDownloading = true;
    this.dbBackupService.downloadFullBackup().subscribe({
      next: (blob) => {
        this.isDownloading = false;
        const ts = this.buildTimestampSuffix();
        this.triggerBlobDownload(blob, `krs_backup_${ts}.sql`);
        this.toastService.success(this.LABELS.BACKUP_DOWNLOADED_MSG);
        this.loadHistory();
      },
      error: (err) => {
        this.isDownloading = false;
        this.loadHistory();
        const blob = err?.error;
        if (blob instanceof Blob && blob.type.includes('json')) {
          blob.text().then(text => {
            try {
              const parsed = JSON.parse(text);
              this.toastService.error(parsed?.message || 'Failed to generate database backup.');
            } catch {
              this.toastService.error('Failed to generate database backup.');
            }
          });
          return;
        }
        this.toastService.error(err?.error?.message || 'Failed to generate database backup.');
      }
    });
  }

  downloadHistorySnapshot(item: DbBackupHistory): void {
    if (!this.canExport || !item.id) {
      return;
    }
    this.dbBackupService.downloadHistoryBackup(item.id).subscribe({
      next: (blob) => {
        this.triggerBlobDownload(blob, item.fileName || 'krs_backup.sql');
      },
      error: () => {
        this.toastService.error(Constants.FILE_UPLOAD.DOWNLOAD_FAILED_MSG);
      }
    });
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    if (!file.name.toLowerCase().endsWith('.sql')) {
      this.toastService.error(this.LABELS.SQL_ONLY_MSG);
      return;
    }
    if (file.size > Constants.FILE_UPLOAD.MAX_SIZE_BYTES) {
      this.toastService.error(Constants.FILE_UPLOAD.TOO_LARGE_MSG);
      return;
    }
    this.selectedFile = file;
  }

  clearSelectedFile(): void {
    this.selectedFile = null;
  }

  async restoreDatabase(): Promise<void> {
    if (!this.canUpload || !this.selectedFile || this.isRestoring) {
      return;
    }
    const message = this.LABELS.RESTORE_CONFIRM_MSG.replace('{{FILE}}', this.selectedFile.name);
    const confirmed = await this.confirmDialog.confirm({
      title: this.LABELS.RESTORE_CONFIRM_TITLE,
      message,
      confirmText: 'Restore Database',
      cancelText: 'Cancel',
      variant: 'danger'
    });
    if (!confirmed) {
      return;
    }

    this.isRestoring = true;
    this.dbBackupService.restoreBackup(this.selectedFile, this.createSafetyBackup).subscribe({
      next: () => {
        this.isRestoring = false;
        this.selectedFile = null;
        this.refreshAll();
      },
      error: () => {
        this.isRestoring = false;
        this.loadHistory();
      }
    });
  }

  async deleteHistoryItem(item: DbBackupHistory): Promise<void> {
    if (!this.canDelete || !item.id) {
      return;
    }
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: this.LABELS.DELETE_HISTORY_MSG,
      confirmText: 'Delete',
      cancelText: 'Cancel',
      variant: 'danger'
    });
    if (!confirmed) {
      return;
    }
    this.dbBackupService.deleteHistory(item.id).subscribe({
      next: () => {
        this.loadHistory();
      }
    });
  }

  openErrorModal(item: DbBackupHistory): void {
    this.selectedErrorLog = item;
  }

  closeErrorModal(): void {
    this.selectedErrorLog = null;
  }

  formatFileSize(bytes?: number): string {
    const val = Number(bytes || 0);
    if (val < 1024) return `${val} B`;
    if (val < 1024 * 1024) return `${(val / 1024).toFixed(1)} KB`;
    return `${(val / (1024 * 1024)).toFixed(2)} MB`;
  }

  getOperationLabel(op?: string): string {
    if (op === 'UPLOAD') return 'Restore Upload';
    if (op === 'AUTO_BACKUP') return 'Safety Backup';
    if (op === 'SCHEDULED_BACKUP') return 'Scheduled Auto';
    return 'SQL Download';
  }

  getOperationClass(op?: string): string {
    if (op === 'UPLOAD') return 'dbb-op-badge upload';
    if (op === 'AUTO_BACKUP') return 'dbb-op-badge auto';
    if (op === 'SCHEDULED_BACKUP') return 'dbb-op-badge scheduled';
    return 'dbb-op-badge download';
  }

  private triggerBlobDownload(blob: Blob, filename: string): void {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 10000);
  }

  private buildTimestampSuffix(): string {
    const d = new Date();
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}_${pad(d.getHours())}${pad(d.getMinutes())}${pad(d.getSeconds())}`;
  }
}
