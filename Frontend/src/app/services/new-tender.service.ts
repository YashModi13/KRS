import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export interface NewTender {
  id?: number;
  departmentName?: string;
  dateOfSub?: string;
  packageNo?: string;
  noticeNo?: string;
  tenderId?: string;
  nameOfWork?: string;
  relatedTo?: string;
  refPerson?: string;
  tenderFeeNo?: string;
  tenderFee?: number;
  tfDdInFavourOf?: string;
  emdNo?: string;
  emdAmt?: number;
  emdDdInFavourOf?: string;
  emdStatus?: string;
  emdValidityDate?: string;
  emdReleaseDate?: string;
  estimatedTenderCost?: number;
  tenderedCost?: number;
  aboveBelowPercentage?: number;
  submissionStatus?: string;
  lastSubmissionDatetime?: string;
  submittedOn?: string;
  tenderResult?: string;
  ourPosition?: string;
  awardedProjectId?: number | null;
  savedProjectId?: number | null;
  remarks?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface NewTenderSummary {
  totalEntries?: number;
  totalFilled: number;
  notSubmittedCount?: number;
  awarded: number;
  movedToProjectsCount?: number;
  notAwarded: number;
  resultPending: number;
  awardPercentage: number;
  notAwardedEmdPendingCount?: number;
  notAwardedEmdPendingAmount?: number;
}

export interface SubmissionReminder {
  id: number;
  tenderId?: string | null;
  packageNo?: string | null;
  noticeNo?: string | null;
  packageOrNotice?: string | null;
  tenderName: string;
  departmentName?: string;
  submissionStatus?: string;
  lastSubmissionDatetime?: string | null;
  minutesLeft: number;
  daysLeft?: number | null;
  overdue: boolean;
  lastDayToday?: boolean;
  dueIn7Days?: boolean;
  level: 'OVERDUE' | 'LAST_DAY_TODAY' | 'DUE_1D' | 'DUE_3D' | 'DUE_7D' | 'UPCOMING' | 'NO_DATE' | string;
  timeLeftText: string;
}

export interface NewTenderListResponse {
  data: NewTender[];
  summary: NewTenderSummary;
  reminders?: SubmissionReminder[];
}

export interface TenderImportPreviewRow {
  rowNumber: number;
  status: 'VALID' | 'DUPLICATE' | 'ERROR';
  messages: string[];
  data: NewTender;
}

export interface TenderImportPreviewResponse {
  totalRows: number;
  validCount: number;
  duplicateCount: number;
  errorCount: number;
  rows: TenderImportPreviewRow[];
}

export interface TenderImportConfirmResponse {
  savedCount: number;
  skippedCount: number;
  errors: string[];
  message: string;
}

export interface RollbackPreview {
  projectId: number;
  tenderId: string;
  hasProjectData: boolean;
  warnings: string[];
}

@Injectable({
  providedIn: 'root'
})
export class NewTenderService {
  private readonly krsService = inject(KrsService);
  private readonly http = inject(HttpClient);

  getAll(): Observable<NewTenderListResponse> {
    return this.krsService.get<NewTenderListResponse>(RestUrl.NEW_TENDERS);
  }

  getSubmissionReminders(includeAll: boolean = false): Observable<SubmissionReminder[]> {
    const params = includeAll ? new HttpParams().set('includeAll', 'true') : undefined;
    return this.krsService.get<SubmissionReminder[]>(RestUrl.NEW_TENDER_REMINDERS, params);
  }

  exportExcel(filters: { resultFilter?: string; emdFilter?: string; search?: string }): Observable<Blob> {
    let params = new HttpParams();
    if (filters.resultFilter && filters.resultFilter !== 'ALL') {
      params = params.set('resultFilter', filters.resultFilter);
    }
    if (filters.emdFilter && filters.emdFilter !== 'ALL') {
      params = params.set('emdFilter', filters.emdFilter);
    }
    if (filters.search?.trim()) {
      params = params.set('search', filters.search.trim());
    }
    return this.http.get(`${RestUrl.API_BASE_URL}${RestUrl.NEW_TENDER_EXPORT}`, { params, responseType: 'blob' });
  }

  downloadSampleTemplate(): Observable<Blob> {
    return this.http.get(`${RestUrl.API_BASE_URL}${RestUrl.NEW_TENDER_TEMPLATE}`, { responseType: 'blob' });
  }

  previewImport(file: File): Observable<TenderImportPreviewResponse> {
    const formData = new FormData();
    formData.append('file', file);
    return this.krsService.post<TenderImportPreviewResponse>(RestUrl.NEW_TENDER_IMPORT_PREVIEW, formData, null);
  }

  confirmImport(rows: NewTender[]): Observable<TenderImportConfirmResponse> {
    return this.krsService.post<TenderImportConfirmResponse>(RestUrl.NEW_TENDER_IMPORT_CONFIRM, rows, null);
  }

  create(tender: NewTender): Observable<NewTender> {
    return this.krsService.post<NewTender>(RestUrl.NEW_TENDERS, tender, 'New tender saved successfully!');
  }

  update(id: number, tender: NewTender): Observable<NewTender> {
    return this.krsService.put<NewTender>(RestUrl.NEW_TENDER_DETAIL(id), tender, 'Tender updated successfully!');
  }

  awardAndMove(id: number): Observable<{ tender: NewTender; projectId: number; restored?: boolean; message: string }> {
    return this.krsService.post(RestUrl.NEW_TENDER_AWARD(id), {}, 'Tender awarded and moved to Projects!');
  }

  getRollbackPreview(projectId: number): Observable<RollbackPreview> {
    return this.krsService.get<RollbackPreview>(RestUrl.NEW_TENDER_ROLLBACK_PREVIEW(projectId));
  }

  rollbackProject(projectId: number): Observable<{ success: boolean; tenderId: number; message: string }> {
    return this.krsService.post(RestUrl.NEW_TENDER_ROLLBACK(projectId), {}, 'Moved back to New Tender!');
  }

  delete(id: number): Observable<{ success: boolean }> {
    return this.krsService.delete<{ success: boolean }>(RestUrl.NEW_TENDER_DETAIL(id), 'Tender deleted successfully!');
  }
}
