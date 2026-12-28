import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';
import { Constants } from '../utils/constant';

export interface DbTableStat {
  tableName: string;
  rowCount: number;
}

export interface DbBackupSummary {
  schema: string;
  tableCount: number;
  totalRows: number;
  storageMode: 'EXTERNAL_S3' | 'LOCAL_DISK' | string;
  tables: DbTableStat[];
}

export interface DbBackupConfig {
  id?: number;
  schedulerEnabled: boolean;
  frequency: 'DAILY' | 'WEEKLY' | 'HOURLY' | string;
  scheduleTime: string;
  dayOfWeek: string;
  intervalHours: number;
  timezone: string;
  lastRunAt?: string | null;
  lastRunStatus?: 'SUCCESS' | 'FAILED' | string | null;
  lastRunMessage?: string | null;
  nextRunAt?: string | null;
  updatedBy?: string | null;
  updatedAt?: string | null;
}

export interface DbBackupHistory {
  id: number;
  operationType: 'DOWNLOAD' | 'UPLOAD' | 'AUTO_BACKUP' | 'SCHEDULED_BACKUP' | string;
  fileName: string;
  fileSizeBytes: number;
  fileStoragePath?: string | null;
  tableCount?: number;
  rowCount?: number;
  statementsExecuted?: number;
  status: 'SUCCESS' | 'FAILED' | string;
  message?: string;
  errorDetails?: string | null;
  performedBy?: string;
  createdAt: string;
}

@Injectable({
  providedIn: 'root'
})
export class DbBackupService {
  private readonly krsService = inject(KrsService);
  private readonly http = inject(HttpClient);

  getSummary(): Observable<DbBackupSummary> {
    return this.krsService.get<DbBackupSummary>(RestUrl.DB_BACKUP.SUMMARY);
  }

  getHistory(): Observable<DbBackupHistory[]> {
    return this.krsService.get<DbBackupHistory[]>(RestUrl.DB_BACKUP.HISTORY);
  }

  getConfig(): Observable<DbBackupConfig> {
    return this.krsService.get<DbBackupConfig>(RestUrl.DB_BACKUP.CONFIG);
  }

  updateConfig(config: DbBackupConfig): Observable<{ config: DbBackupConfig; message: string }> {
    return this.krsService.put<{ config: DbBackupConfig; message: string }>(
      RestUrl.DB_BACKUP.CONFIG,
      config,
      Constants.DB_BACKUP.SCHEDULER_SAVED_MSG
    );
  }

  runScheduledBackupNow(): Observable<DbBackupHistory> {
    return this.krsService.post<DbBackupHistory>(
      RestUrl.DB_BACKUP.RUN_SCHEDULED_NOW,
      {},
      Constants.DB_BACKUP.SCHEDULER_RUN_SUCCESS_MSG
    );
  }

  downloadFullBackup(): Observable<Blob> {
    return this.http.get(`${RestUrl.API_BASE_URL}${RestUrl.DB_BACKUP.DOWNLOAD}`, { responseType: 'blob' });
  }

  downloadHistoryBackup(id: number): Observable<Blob> {
    return this.http.get(`${RestUrl.API_BASE_URL}${RestUrl.DB_BACKUP.HISTORY_DOWNLOAD(id)}`, { responseType: 'blob' });
  }

  restoreBackup(file: File, createSafetyBackup: boolean): Observable<DbBackupHistory> {
    const formData = new FormData();
    formData.append('file', file);
    formData.append('createSafetyBackup', String(createSafetyBackup));
    return this.krsService.post<DbBackupHistory>(
      RestUrl.DB_BACKUP.RESTORE,
      formData,
      'Database restored successfully from SQL backup!'
    );
  }

  deleteHistory(id: number): Observable<{ success: boolean }> {
    return this.krsService.delete<{ success: boolean }>(
      RestUrl.DB_BACKUP.HISTORY_DELETE(id),
      'Backup history record deleted.'
    );
  }
}
