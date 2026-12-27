import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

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

export interface DbBackupHistory {
  id: number;
  operationType: 'DOWNLOAD' | 'UPLOAD' | 'AUTO_BACKUP' | string;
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
