import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export interface DepositRow {
  id?: number;
  projectId: number;
  tenderId?: string;
  packageNo?: string;
  projectName: string;
  depositType: 'EMD' | 'RM_FIRST' | 'RM_LAST' | 'SD' | 'ADDITIONAL_SD' | 'WITHHELD' | string;
  amount: number;
  status: 'Received' | 'Pending' | 'Not Received' | string;
  releaseDate?: string | null;
  remarks?: string | null;
  completionDateActual?: string | null;
  liabilityPeriodYears?: number | null;
  liabilityPeriodMonths?: number | null;
  liabilityEndDate?: string | null;
  timeRemainingText?: string;
  daysRemaining?: number;
  alertLevel?: 'NONE' | 'UPCOMING_60' | 'UPCOMING_30' | 'DUE' | 'OVERDUE' | string;
  rmPercent?: number | null;
  releaseCondition?: string | null;
  sdMode?: string | null;
  sdRefNo?: string | null;
  sdBankName?: string | null;
  sdBgType?: string | null;
  sdBgAmount?: number | null;
  sdMmPercent?: number | null;
  sdMmFdrAmount?: number | null;
  sdMmFdrNo?: string | null;
  sdMmFdrDate?: string | null;
  emdConvertedToSd?: boolean;
  emdConversionDate?: string | null;
  dlpCalculatedFrom?: string | null;
}

export interface DepositsResponse {
  data: DepositRow[];
  totalReceived: number;
  totalPending: number;
  totalNotReceived: number;
  alerts: DepositRow[];
}

export interface UpdateDepositPayload {
  depositType: string;
  status: string;
  releaseDate?: string | null;
  amount?: number | null;
  remarks?: string | null;
}

@Injectable({
  providedIn: 'root'
})
export class DepositService {
  private readonly krsService = inject(KrsService);

  getAll(filters?: { projectId?: number | string; depositType?: string; status?: string }): Observable<DepositsResponse> {
    const params: Record<string, any> = {};
    if (filters?.projectId) params['projectId'] = filters.projectId;
    if (filters?.depositType && filters.depositType !== 'ALL') params['depositType'] = filters.depositType;
    if (filters?.status && filters.status !== 'ALL') params['status'] = filters.status;
    return this.krsService.get<DepositsResponse>(RestUrl.DEPOSITS, params);
  }

  getLiabilityAlerts(): Observable<DepositRow[]> {
    return this.krsService.get<DepositRow[]>(RestUrl.DEPOSITS_ALERTS);
  }

  updateDeposit(projectId: number, payload: UpdateDepositPayload): Observable<DepositRow> {
    return this.krsService.put<DepositRow>(RestUrl.DEPOSITS_PROJECT(projectId), payload, 'Deposit updated and synced with project!');
  }
}
