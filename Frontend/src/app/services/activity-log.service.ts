import { Injectable, inject } from '@angular/core';
import { HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export interface ActivityLogEntry {
  id: number;
  userId?: number | null;
  username: string;
  action: string;
  moduleKey: string;
  moduleLabel: string;
  projectId?: number | null;
  projectRef?: string | null;
  tenderId?: string | null;
  recordId?: string | null;
  recordLabel?: string | null;
  description?: string | null;
  changesJson?: string | null;
  targetRoute?: string | null;
  browserDevice?: string | null;
  ipAddress?: string | null;
  createdAt: string;
}

export interface ActivityLogResponse {
  data: ActivityLogEntry[];
  total: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface ActivityLogSummary {
  total: number;
  created: number;
  updated: number;
  deleted: number;
}

export interface ActivityLogProjectOption {
  id: number;
  label: string;
}

export interface ActivityLogFilters {
  users: string[];
  modules: string[];
  actions: string[];
  projects?: ActivityLogProjectOption[];
  summary?: ActivityLogSummary;
}

export interface ActivityLogQuery {
  fromDate?: string;
  toDate?: string;
  username?: string;
  module?: string;
  action?: string;
  projectId?: number | null;
  search?: string;
  page?: number;
  size?: number;
}

@Injectable({ providedIn: 'root' })
export class ActivityLogService {
  private readonly krsService = inject(KrsService);

  search(query: ActivityLogQuery): Observable<ActivityLogResponse> {
    let params = new HttpParams()
      .set('page', String(query.page ?? 0))
      .set('size', String(query.size ?? 25));

    if (query.fromDate) params = params.set('fromDate', query.fromDate);
    if (query.toDate) params = params.set('toDate', query.toDate);
    if (query.username) params = params.set('username', query.username);
    if (query.module) params = params.set('module', query.module);
    if (query.action) params = params.set('action', query.action);
    if (query.projectId) params = params.set('projectId', String(query.projectId));
    if (query.search) params = params.set('search', query.search.trim());

    return this.krsService.get<ActivityLogResponse>(RestUrl.ACTIVITY_LOGS.BASE, params);
  }

  getFilterOptions(): Observable<ActivityLogFilters> {
    return this.krsService.get<ActivityLogFilters>(RestUrl.ACTIVITY_LOGS.FILTERS);
  }
}
