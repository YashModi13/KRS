import { Injectable, inject } from '@angular/core';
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
  tenderResult?: string;
  ourPosition?: string;
  awardedProjectId?: number | null;
  savedProjectId?: number | null;
  remarks?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface NewTenderSummary {
  totalFilled: number;
  awarded: number;
  notAwarded: number;
  resultPending: number;
  awardPercentage: number;
  notAwardedEmdPendingCount?: number;
  notAwardedEmdPendingAmount?: number;
}

export interface RollbackPreview {
  projectId: number;
  tenderId: string;
  hasProjectData: boolean;
  warnings: string[];
}

export interface NewTenderListResponse {
  data: NewTender[];
  summary: NewTenderSummary;
}

@Injectable({
  providedIn: 'root'
})
export class NewTenderService {
  private readonly krsService = inject(KrsService);

  getAll(): Observable<NewTenderListResponse> {
    return this.krsService.get<NewTenderListResponse>(RestUrl.NEW_TENDERS);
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
