import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RaBill, RaBillRateSettings } from './project.service';
import { RestUrl } from '../utils/rest-url';

export interface RaBillProjectSummary {
  projectId: number;
  tenderId?: string;
  noticeNo?: string;
  packageNo?: string;
  nameOfWork?: string;
  departmentName?: string;
  workOrderNumber?: string;
  workOrderDate?: string;
  tenderedCost?: number;
  estimatedTenderCost?: number;
  workAwardedStatus?: string;
  status?: string;
  billCount: number;
  totalGrossBilled: number;
  remainingTenderedCost: number;
  totalNetPaid: number;
  withheldBalance: number;
  latestBillNumber?: string | null;
  latestBillDate?: string | null;
  latestBillFinal?: boolean;
}

export interface RaBillGlobalSummary {
  activeProjects: number;
  projectsBilled: number;
  totalBills: number;
  totalGrossBilled: number;
  totalNetPayment: number;
  totalWithheldBalance: number;
  allProjectsBilled?: number;
  allBillsCount?: number;
  allGrossBilled?: number;
  allNetPayment?: number;
  allWithheldBalance?: number;
}

export interface RaBillActiveProjectsResponse {
  data: RaBillProjectSummary[];
  total: number;
  summary: RaBillGlobalSummary;
}

@Injectable({ providedIn: 'root' })
export class RaBillService {
  private readonly krsService = inject(KrsService);
  private readonly http = inject(HttpClient);

  getActiveProjectsWithBills(paramsObj: { scope?: string; search?: string; limit?: number; offset?: number }): Observable<RaBillActiveProjectsResponse> {
    let params = new HttpParams()
      .set('scope', paramsObj.scope || 'active')
      .set('limit', String(paramsObj.limit ?? 25))
      .set('offset', String(paramsObj.offset ?? 0));
    if (paramsObj.search?.trim()) {
      params = params.set('search', paramsObj.search.trim());
    }
    return this.krsService.get<RaBillActiveProjectsResponse>(RestUrl.RA_BILLS.ACTIVE_PROJECTS, params);
  }

  getAllRaBills(filters?: { projectId?: number | null; status?: string; search?: string }): Observable<RaBill[]> {
    let params = new HttpParams();
    if (filters?.projectId) {
      params = params.set('projectId', filters.projectId.toString());
    }
    if (filters?.status?.trim()) {
      params = params.set('status', filters.status.trim());
    }
    if (filters?.search?.trim()) {
      params = params.set('search', filters.search.trim());
    }
    return this.krsService.get<RaBill[]>(RestUrl.RA_BILLS.BASE, params);
  }

  getByProject(projectId: number): Observable<RaBill[]> {
    return this.krsService.get<RaBill[]>(RestUrl.RA_BILLS.BY_PROJECT(projectId));
  }

  getNextTemplate(projectId: number): Observable<RaBill> {
    return this.krsService.get<RaBill>(RestUrl.RA_BILLS.NEXT_TEMPLATE(projectId));
  }

  getById(id: number): Observable<RaBill> {
    return this.krsService.get<RaBill>(RestUrl.RA_BILLS.DETAIL(id));
  }

  createBill(projectId: number, bill: RaBill): Observable<RaBill> {
    return this.krsService.post<RaBill>(
      RestUrl.RA_BILLS.BY_PROJECT(projectId),
      bill,
      'RA Bill submitted successfully'
    );
  }

  updateBill(id: number, bill: RaBill): Observable<RaBill> {
    return this.krsService.put<RaBill>(
      RestUrl.RA_BILLS.DETAIL(id),
      bill,
      'RA Bill updated successfully'
    );
  }

  deleteBill(id: number): Observable<{ success: boolean }> {
    return this.krsService.delete<{ success: boolean }>(
      RestUrl.RA_BILLS.DETAIL(id),
      'RA Bill deleted successfully'
    );
  }

  uploadBillCopy(id: number, file: File): Observable<RaBill> {
    const formData = new FormData();
    formData.append('file', file);
    return this.krsService.post<RaBill>(
      RestUrl.RA_BILLS.UPLOAD(id),
      formData,
      'RA Bill copy uploaded successfully'
    );
  }

  removeBillCopy(id: number): Observable<RaBill> {
    return this.krsService.delete<RaBill>(
      RestUrl.RA_BILLS.FILE(id),
      'RA Bill copy removed'
    );
  }

  getDownloadUrl(id: number, inline: boolean = false): string {
    return `${RestUrl.API_BASE_URL}${RestUrl.RA_BILLS.DOWNLOAD(id)}${inline ? '?inline=true' : ''}`;
  }

  downloadBillCopy(id: number, inline: boolean = false): Observable<Blob> {
    return this.http.get(this.getDownloadUrl(id, inline), { responseType: 'blob' });
  }

  getDefaultRates(): Observable<RaBillRateSettings> {
    return this.krsService.get<RaBillRateSettings>(RestUrl.RA_BILLS.DEFAULT_RATES);
  }

  updateDefaultRates(settings: RaBillRateSettings): Observable<RaBillRateSettings> {
    return this.krsService.put<RaBillRateSettings>(
      RestUrl.RA_BILLS.DEFAULT_RATES,
      settings,
      'Default RA Bill % rates updated'
    );
  }
}
