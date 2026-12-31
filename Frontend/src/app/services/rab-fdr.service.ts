import { Injectable, inject } from '@angular/core';
import { HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export interface RabFdrRecord {
  id?: number;
  projectId: number;
  tenderId?: string;
  packageNo?: string;
  projectName?: string;
  departmentName?: string;
  raBillId?: number | null;
  raBillNo: string;
  raBillDate?: string | null;
  raBillAmount: number;
  fdrPercent: number;
  fdrAmount?: number;
  fdrNo?: string | null;
  bankName?: string | null;
  submissionDate?: string | null;
  maturityDate?: string | null;
  releaseDueDate?: string | null;
  releaseRuleLabel?: string | null;
  manualDueDateOverride?: boolean;
  status: 'Pending' | 'Submitted' | 'Released';
  actualReleaseDate?: string | null;
  remarks?: string | null;
  daysLeft?: number | null;
  alertStatus?: 'NONE' | 'UPCOMING' | 'OVERDUE';
}

export interface RabFdrSummary {
  totalCount: number;
  submittedAmount: number;
  submittedCount: number;
  pendingReleaseAmount: number;
  pendingReleaseCount: number;
  releasedAmount: number;
  releasedCount: number;
  upcomingAmount: number;
  upcomingCount: number;
  overdueAmount: number;
  overdueCount: number;
}

export interface RabFdrListResponse {
  data: RabFdrRecord[];
  summary: RabFdrSummary;
}

export interface DepartmentRabFdrRule {
  id?: number;
  departmentId?: number | null;
  departmentName: string;
  defaultFdrPercent: number;
  releaseBasis: string;
  releaseDays?: number;
  releaseMonths?: number;
  ruleDescription?: string;
  updatedAt?: string;
  updatedBy?: string;
}

@Injectable({ providedIn: 'root' })
export class RabFdrService {
  private readonly krsService = inject(KrsService);

  getAll(projectId?: number | null): Observable<RabFdrListResponse> {
    const params = projectId ? new HttpParams().set('projectId', String(projectId)) : undefined;
    return this.krsService.get<RabFdrListResponse>(RestUrl.RAB_FDRS.BASE, params);
  }

  create(payload: Partial<RabFdrRecord>): Observable<RabFdrRecord> {
    return this.krsService.post<RabFdrRecord>(RestUrl.RAB_FDRS.BASE, payload);
  }

  update(id: number, payload: Partial<RabFdrRecord>): Observable<RabFdrRecord> {
    return this.krsService.put<RabFdrRecord>(RestUrl.RAB_FDRS.DETAIL(id), payload);
  }

  delete(id: number): Observable<{ success: boolean }> {
    return this.krsService.delete<{ success: boolean }>(RestUrl.RAB_FDRS.DETAIL(id));
  }

  getRules(): Observable<DepartmentRabFdrRule[]> {
    return this.krsService.get<DepartmentRabFdrRule[]>(RestUrl.RAB_FDRS.RULES);
  }

  saveRule(rule: DepartmentRabFdrRule): Observable<DepartmentRabFdrRule> {
    return this.krsService.post<DepartmentRabFdrRule>(RestUrl.RAB_FDRS.RULES, rule);
  }

  deleteRule(id: number): Observable<{ success: boolean }> {
    return this.krsService.delete<{ success: boolean }>(RestUrl.RAB_FDRS.RULE_DETAIL(id));
  }
}
