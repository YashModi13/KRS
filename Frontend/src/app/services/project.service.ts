import { Injectable, inject } from '@angular/core';
import { HttpParams, HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export type TimeLimitUnit = 'Years' | 'Months' | 'Days';

export interface ProjectTimeLimitItem {
  id?: number;
  scope: string;
  duration: number | null;
  unit: TimeLimitUnit;
  sortOrder?: number;
}

export interface ProjectLocation {
  id?: number;
  tenderId?: string;
  villageName?: string;
  taluka?: string;
  district?: string;
  block?: string;
  schoolId?: string;
  schoolName?: string;
  head?: string;
  newAcr?: string;
  newMdmSqm?: string;
  newCwRmt?: string;
  gtb?: string;
  btb?: string;
  cwsnToilet?: string;
  shed?: string;
  repairing?: string;
  status?: string;
  physicalProgress?: number;
  financialProgress?: number;
  timeLimit?: string;
  timeLimitItems?: ProjectTimeLimitItem[];
  startDate?: string;
  closedDate?: string;
  isCompleted?: boolean;
  actualCompletionDate?: string | null;
}

export interface RaBillRateSettings {
  id?: number;
  cgstRate: number;
  sgstRate: number;
  rmRate: number;
  tdsRate: number;
  labourCessRate: number;
  cgstTdsRate: number;
  sgstTdsRate: number;
  updatedAt?: string;
}

export interface RaBill {
  id?: number;
  project?: Project;
  billSequenceNo?: number;
  isFinalBill?: boolean;
  rabFdrEnabled?: boolean;
  raBillNumber?: string;
  dateOfBill?: string;
  nameOfAgency?: string;
  nameOfWorkSnapshot?: string;
  panNumber?: string;
  bankName?: string;
  sitePossessionCsNo?: string;
  timePeriodSnapshot?: string;
  extensionTimePeriod?: string;
  securityDepositAmountSnapshot?: number;
  fdrNoDate?: string;
  lastBillPaidAmount?: number;
  dateOfLastPayment?: string;
  amountPaidUptoPreviousBills?: number;
  totalAmountOfCurrentRaBill?: number;
  totalAmountUptoThisBill?: number;
  grossBillAmount?: number;
  totalRaBillAmount?: number;
  totalGst?: number;
  cgst9Percent?: number;
  sgst9Percent?: number;
  netBillAmount?: number;
  rm5Percent?: number;
  tds2Percent?: number;
  labourCess1Percent?: number;
  cgst1Percent?: number;
  sgst1Percent?: number;
  cgstRate?: number;
  sgstRate?: number;
  rmRate?: number;
  tdsRate?: number;
  labourCessRate?: number;
  cgstTdsRate?: number;
  sgstTdsRate?: number;
  withheldAmount?: number;
  withheldRelease?: number;
  withheldStatus?: string;
  withheldReleaseDate?: string;
  archivedToNewTender?: boolean;
  sourceNewTenderId?: number | null;
  sdReleased?: boolean;
  sdReleaseDate?: string | null;
  sdMode?: string | null;
  sdRefNo?: string | null;
  sdBankName?: string | null;
  sdStatus?: string | null;
  sdBgType?: string | null;
  sdBgAmount?: number | null;
  sdBgDate?: string | null;
  sdMmPercent?: number | null;
  sdMmFdrAmount?: number | null;
  sdMmFdrNo?: string | null;
  sdMmFdrDate?: string | null;
  emdConvertedToSd?: boolean;
  emdConversionDate?: string | null;
  emdPreviousStatus?: string | null;
  sdBalanceAmount?: number | null;
  sdBalanceType?: string | null;
  sdBalanceRefNo?: string | null;
  sdBalanceBankName?: string | null;
  sdBalanceDate?: string | null;
  sitePossessionDate?: string | null;
  dlpCalculatedFrom?: string | null;
  negotiationDone?: string | null;
  quotedCost?: number | null;
  quotedAboveBelowPct?: number | null;
  negotiationDate?: string | null;
  negotiationLetterNo?: string | null;
  negotiatedAmount?: number | null;
  negotiatedAboveBelowPct?: number | null;
  finalContractAmount?: number | null;
  finalAboveBelowPct?: number | null;
  negotiationReductionAmount?: number | null;
  negotiationRounds?: ProjectNegotiationRound[];
  rmFirstPercent?: number | null;
  rmFirstReleaseCondition?: string | null;
  rmFirstDueDate?: string | null;
  rmFirstAmount?: number | null;
  rmFirstStatus?: string | null;
  rmFirstReleaseDate?: string | null;
  rmLastPercent?: number | null;
  rmLastReleaseCondition?: string | null;
  rmLastDueDate?: string | null;
  rmLastAmount?: number | null;
  rmLastStatus?: string | null;
  rmLastReleaseDate?: string | null;
  totalSitesCount?: number;
  completedSitesCount?: number;
  liquidityDamage?: number;
  netPayment?: number;
  invoiceSubmitted?: boolean;
  billCheckPersonName?: string;
  deptRaBillCopyFile?: string;
  billFileName?: string;
  billFileContentType?: string;
  billDeposited?: boolean;
  preAuditRemarks?: string;
  status?: string;
  passedDate?: string;
  paidDate?: string;
  remarks?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface Approval {
  id?: number;
  approvalType?: string;
  approvalNumber?: string;
  approvalDate?: string;
  amount?: number;
  timeLimitExtensionDate?: string;
  description?: string;
  approvalLetterFile?: string;
  status?: string;
}

export interface ProjectNegotiationRound {
  id?: number;
  roundNumber: number;
  roundDate?: string | null;
  letterNo?: string | null;
  negotiatedAmount?: number | null;
  negotiatedPct?: number | null;
  reductionAmount?: number | null;
  remarks?: string | null;
}

export interface Project {
  id?: number;
  dateOfSub?: string;
  departmentName?: string;
  tenderId?: string;
  noticeNo?: string;
  packageNo?: string;
  nameOfWork?: string;
  relatedTo?: string;
  tenderFee?: number;
  tenderFeeNo?: string;
  tfDdInFavourOf?: string;
  ddNo?: string;
  emdAmt?: number;
  emdNo?: string;
  emdDdInFavourOf?: string;
  emdStatus?: string;
  emdValidityDate?: string;
  emdReleaseDate?: string;
  liabilityPeriodYears?: number;
  liabilityPeriodMonths?: number | null;
  withheldStatus?: string;
  withheldReleaseDate?: string;
  archivedToNewTender?: boolean;
  sourceNewTenderId?: number | null;
  sdReleased?: boolean;
  sdReleaseDate?: string | null;
  sdMode?: string | null;
  sdRefNo?: string | null;
  sdBankName?: string | null;
  sdStatus?: string | null;
  sdBgType?: string | null;
  sdBgAmount?: number | null;
  sdBgDate?: string | null;
  sdMmPercent?: number | null;
  sdMmFdrAmount?: number | null;
  sdMmFdrNo?: string | null;
  sdMmFdrDate?: string | null;
  emdConvertedToSd?: boolean;
  emdConversionDate?: string | null;
  emdPreviousStatus?: string | null;
  sdBalanceAmount?: number | null;
  sdBalanceType?: string | null;
  sdBalanceRefNo?: string | null;
  sdBalanceBankName?: string | null;
  sdBalanceDate?: string | null;
  sitePossessionDate?: string | null;
  dlpCalculatedFrom?: string | null;
  negotiationDone?: string | null;
  quotedCost?: number | null;
  quotedAboveBelowPct?: number | null;
  negotiationDate?: string | null;
  negotiationLetterNo?: string | null;
  negotiatedAmount?: number | null;
  negotiatedAboveBelowPct?: number | null;
  finalContractAmount?: number | null;
  finalAboveBelowPct?: number | null;
  negotiationReductionAmount?: number | null;
  negotiationRounds?: ProjectNegotiationRound[];
  rmFirstPercent?: number | null;
  rmFirstReleaseCondition?: string | null;
  rmFirstDueDate?: string | null;
  rmFirstAmount?: number | null;
  rmFirstStatus?: string | null;
  rmFirstReleaseDate?: string | null;
  rmLastPercent?: number | null;
  rmLastReleaseCondition?: string | null;
  rmLastDueDate?: string | null;
  rmLastAmount?: number | null;
  rmLastStatus?: string | null;
  rmLastReleaseDate?: string | null;
  totalSitesCount?: number;
  completedSitesCount?: number;
  estimatedTenderCost?: number;
  tenderedCost?: number;
  aboveBelowPercentage?: number;
  /** Read-only, computed by backend SELECT query */
  variancePct?: number | null;
  refPerson?: string;
  workAwardedStatus?: string;
  workOrderNumber?: string;
  workOrderDate?: string;
  timeLimit?: string;
  timeLimitItems?: ProjectTimeLimitItem[];
  securityDepositAmount?: number;
  securityDepositDate?: string;
  securityDepositType?: string;
  securityDepositFile?: string;
  sdFdrNo?: string;
  remarks?: string;
  sdRabDeduction?: number;
  sdRabReturnAmount?: number;
  additionalDeduction?: string;
  workCompletedAmount?: number;
  pendingWorkAmount?: number;
  completionDateActual?: string;
  defectsLiabilityPeriod?: string;
  dlpEndedOn?: string;
  emdReturnStatus?: string;
  sdReturnStatus?: string;
  sdRmRabReturnStatus?: string;
  status?: string;
  retentionMoneyPerBill?: number;
  extraExcessAmount?: number;
  timeLimitExtension?: string;
  letterByKrsFile?: string;
  letterByDeptFile?: string;
  locations?: ProjectLocation[];
  raBills?: RaBill[];
  approvals?: Approval[];
}

export interface SubSiteTimeLimitAlert {
  projectId: number;
  tenderId?: string;
  projectName: string;
  subSiteName: string;
  targetDate: string;
  daysLeft: number;
  daysOver: number;
  expired: boolean;
  extended: boolean;
  progressPct: number;
}

export interface ProjectResponse {
  data: Project[];
  total: number;
}

@Injectable({ providedIn: 'root' })
export class ProjectService {
  private readonly krsService = inject(KrsService);

  getDashboardConfig(): Observable<{ maxTimeLimitDays: number }> {
    return this.krsService.get<{ maxTimeLimitDays: number }>(RestUrl.PROJECTS_CONFIG);
  }

  getSubSiteTimeLimits(): Observable<SubSiteTimeLimitAlert[]> {
    return this.krsService.get<SubSiteTimeLimitAlert[]>(RestUrl.PROJECTS_SUB_SITE_TIME_LIMITS);
  }

  getAllProjects(limit: number = 10, offset: number = 0, sortBy?: string, sortDir?: string, filters?: any): Observable<ProjectResponse> {
    let params = new HttpParams()
      .set('limit', limit.toString())
      .set('offset', offset.toString());

    if (sortBy) params = params.set('sortBy', sortBy);
    if (sortDir) params = params.set('sortDir', sortDir);

    if (filters) {
      Object.keys(filters).forEach(key => {
        if (filters[key] !== undefined && filters[key] !== null && filters[key] !== '') {
          params = params.set(key, filters[key]);
        }
      });
    }

    return this.krsService.get<ProjectResponse>(RestUrl.PROJECTS, params);
  }

  checkTenderIdExists(tenderId: string, excludeId?: number): Observable<{ exists: boolean }> {
    let params = new HttpParams().set('tenderId', tenderId);
    if (excludeId) {
      params = params.set('excludeId', excludeId.toString());
    }
    return this.krsService.get<{ exists: boolean }>(RestUrl.PROJECT_CHECK_TENDER_ID, params);
  }

  getProjectById(id: number): Observable<Project> {
    return this.krsService.get<Project>(`${RestUrl.PROJECTS}/${id}`);
  }

  createProject(project: Project): Observable<Project> {
    return this.krsService.post<Project>(RestUrl.PROJECTS, project);
  }

  updateProject(id: number, project: Project): Observable<Project> {
    return this.krsService.put<Project>(`${RestUrl.PROJECTS}/${id}`, project);
  }

  getProjectApprovals(projectId: number): Observable<{ approvals: Approval[]; tenderAmount: number; additionalAmount: number; totalEstAmount: number }> {
    return this.krsService.get(RestUrl.PROJECT_APPROVALS(projectId));
  }

  createApproval(projectId: number, approval: Approval): Observable<{ approvals: Approval[]; tenderAmount: number; additionalAmount: number; totalEstAmount: number }> {
    return this.krsService.post(RestUrl.PROJECT_APPROVALS(projectId), approval, 'Approval / Additional Amount added successfully!');
  }

  updateApproval(id: number, approval: Approval): Observable<{ approvals: Approval[]; tenderAmount: number; additionalAmount: number; totalEstAmount: number }> {
    return this.krsService.put(RestUrl.APPROVAL_DETAIL(id), approval, 'Approval entry updated successfully!');
  }

  deleteApproval(id: number): Observable<{ approvals: Approval[]; tenderAmount: number; additionalAmount: number; totalEstAmount: number }> {
    return this.krsService.delete(RestUrl.APPROVAL_DETAIL(id), 'Approval entry deleted successfully!');
  }

  deleteProject(id: number): Observable<void> {
    return this.krsService.delete<void>(`${RestUrl.PROJECTS}/${id}`);
  }

  addLocation(projectId: number, location: ProjectLocation): Observable<ProjectLocation> {
    return this.krsService.post<ProjectLocation>(RestUrl.PROJECT_LOCATIONS(projectId), location);
  }

  updateLocation(projectId: number, locationId: number, location: ProjectLocation): Observable<ProjectLocation> {
    return this.krsService.put<ProjectLocation>(RestUrl.PROJECT_LOCATION_DETAIL(projectId, locationId), location);
  }

  deleteLocation(projectId: number, locationId: number): Observable<void> {
    return this.krsService.delete<void>(RestUrl.PROJECT_LOCATION_DETAIL(projectId, locationId));
  }

  toggleLocationCompletion(
    projectId: number,
    locationId: number,
    isCompleted: boolean,
    actualCompletionDate?: string | null
  ): Observable<{ location: ProjectLocation; projectStatus: string }> {
    return this.http.patch<{ location: ProjectLocation; projectStatus: string }>(
      `${RestUrl.API_BASE_URL}${RestUrl.PROJECT_LOCATION_COMPLETION(projectId, locationId)}`,
      { isCompleted, actualCompletionDate: actualCompletionDate || null }
    );
  }

  // --- Document Management Methods ---
  getProjectDocuments(projectId: number): Observable<ProjectDocument[]> {
    return this.krsService.get<ProjectDocument[]>(RestUrl.PROJECT_DOCUMENTS(projectId));
  }

  uploadProjectDocument(projectId: number, file: File, documentName?: string, notes?: string): Observable<ProjectDocument> {
    const formData = new FormData();
    formData.append('file', file);
    if (documentName) {
      formData.append('documentName', documentName);
    }
    if (notes) {
      formData.append('notes', notes);
    }
    return this.krsService.post<ProjectDocument>(RestUrl.PROJECT_DOCUMENT_UPLOAD(projectId), formData, 'Document uploaded successfully');
  }

  getDownloadDocumentUrl(documentId: number, inline: boolean = false): string {
    return `${RestUrl.API_BASE_URL}${RestUrl.PROJECT_DOCUMENT_DOWNLOAD(documentId)}${inline ? '?inline=true' : ''}`;
  }

  downloadProjectDocument(documentId: number, inline: boolean = false): Observable<Blob> {
    return this.http.get(this.getDownloadDocumentUrl(documentId, inline), { responseType: 'blob' });
  }

  deleteProjectDocument(documentId: number): Observable<any> {
    return this.krsService.delete<any>(RestUrl.PROJECT_DOCUMENT_DELETE(documentId), 'Document deleted successfully');
  }

  // --- Bulk Excel Import & Export Methods ---
  private readonly http = inject(HttpClient);

  uploadExcel(file: File): Observable<ProjectUploadHistory> {
    const formData = new FormData();
    formData.append('file', file);
    return this.krsService.post<ProjectUploadHistory>(RestUrl.PROJECTS_EXCEL.UPLOAD, formData, 'Excel processing completed');
  }

  getUploadHistory(): Observable<ProjectUploadHistory[]> {
    return this.krsService.get<ProjectUploadHistory[]>(RestUrl.PROJECTS_EXCEL.HISTORY);
  }

  downloadTemplate(): Observable<Blob> {
    return this.http.get(`${RestUrl.API_BASE_URL}${RestUrl.PROJECTS_EXCEL.TEMPLATE}`, { responseType: 'blob' });
  }

  exportProjectsExcel(): Observable<Blob> {
    return this.http.get(`${RestUrl.API_BASE_URL}${RestUrl.PROJECTS_EXCEL.EXPORT}`, { responseType: 'blob' });
  }

  downloadUploadHistoryExport(id: number, type: string = 'ALL'): Observable<Blob> {
    return this.http.get(`${RestUrl.API_BASE_URL}${RestUrl.PROJECTS_EXCEL.HISTORY}/${id}/export?type=${type}`, { responseType: 'blob' });
  }
}

export interface ProjectUploadHistory {
  id?: number;
  filename?: string;
  uploadedBy?: string;
  uploadTime?: string;
  totalRows?: number;
  successCount?: number;
  failedCount?: number;
  status?: string; // 'SUCCESS', 'PARTIAL_SUCCESS', 'FAILED'
  errorDetails?: string; // JSON string array of row errors
  createdAt?: string;
  updatedAt?: string;
}

export interface ProjectDocument {
  id?: number;
  documentName?: string;
  fileName?: string;
  notes?: string;
  uploadedDate?: string;
  locationPath?: string;
  storageType?: 'S3' | 'LOCAL';
  createdDate?: string;
  createdBy?: string;
  updateDate?: string;
  updatedBy?: string;
  isActive?: boolean;
}
