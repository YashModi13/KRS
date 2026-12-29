import { Injectable, inject } from '@angular/core';
import { Observable, BehaviorSubject, tap, map } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';
import { NotificationModuleRuleMeta, setDynamicNotificationRules } from '../utils/notification-route.util';

export interface Notification {
  id: number;
  mappingId?: number;
  title?: string | null;
  message: string;
  type: string;
  priority?: string;
  targetRoute?: string | null;
  entityType?: string | null;
  entityId?: string | null;
  metadataJson?: string | null;
  createdBy?: string | null;
  isRead: boolean;
  read?: boolean;
  createdAt: string;
  readDate?: string | null;
  isExpanded?: boolean;
}

@Injectable({ providedIn: 'root' })
export class NotificationService {
  private readonly krsService = inject(KrsService);

  public notifications$ = new BehaviorSubject<Notification[]>([]);
  public unreadCount$ = new BehaviorSubject<number>(0);

  fetchNotifications(limit: number = 50, offset: number = 0): Observable<Notification[]> {
    return this.krsService.get<Notification[]>(RestUrl.NOTIFICATIONS.BASE, { limit, offset }).pipe(
      map(data => (data || []).map(n => {
        const readStatus = n.isRead !== undefined ? n.isRead : (n.read !== undefined ? n.read : false);
        return {
          ...n,
          isRead: readStatus,
          read: readStatus
        } as Notification;
      }))
    );
  }

  fetchUnreadCount(): void {
    this.krsService.get<number>(RestUrl.NOTIFICATIONS.UNREAD_COUNT).subscribe({
      next: count => this.unreadCount$.next(Number(count || 0)),
      error: () => {
        // Keep current unread count if silent refresh fails
      }
    });
  }

  loadModuleRulesMeta(): void {
    this.krsService.get<NotificationModuleRuleMeta[]>(RestUrl.NOTIFICATIONS.MODULE_RULES_META).subscribe({
      next: rules => setDynamicNotificationRules(rules || []),
      error: () => {
        // Fall back safely if rules endpoint is temporarily unavailable
      }
    });
  }

  markAsRead(id: number): Observable<unknown> {
    return this.krsService.put(RestUrl.NOTIFICATIONS.READ_SINGLE(id), {}, null).pipe(
      tap(() => this.fetchUnreadCount())
    );
  }

  markAsUnread(id: number): Observable<unknown> {
    return this.krsService.put(RestUrl.NOTIFICATIONS.UNREAD_SINGLE(id), {}, null).pipe(
      tap(() => this.fetchUnreadCount())
    );
  }

  markAllAsRead(): Observable<unknown> {
    return this.krsService.put(RestUrl.NOTIFICATIONS.READ_ALL, {}, null).pipe(
      tap(() => this.unreadCount$.next(0))
    );
  }

  archive(id: number): Observable<unknown> {
    return this.krsService.put(RestUrl.NOTIFICATIONS.ARCHIVE_SINGLE(id), {}, null).pipe(
      tap(() => this.fetchUnreadCount())
    );
  }
}
