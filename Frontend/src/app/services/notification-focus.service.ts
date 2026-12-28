import { Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import { AuditMetadata, formatNotificationMessage, parseAuditMetadata } from '../utils/notification-route.util';

export interface FocusedNotificationContext {
  id?: number;
  title: string;
  message: string;
  type: string;
  priority?: string;
  createdBy?: string | null;
  createdAt?: string | null;
  targetUrl: string;
  metadata: AuditMetadata | null;
}

@Injectable({ providedIn: 'root' })
export class NotificationFocusService {
  private readonly activeSubject = new BehaviorSubject<FocusedNotificationContext | null>(null);
  readonly active$ = this.activeSubject.asObservable();

  setFocused(source: {
    id?: number;
    title?: string | null;
    message?: string | null;
    type?: string | null;
    priority?: string;
    createdBy?: string | null;
    createdAt?: string | null;
    metadataJson?: string | null;
  }, targetUrl: string): void {
    this.activeSubject.next({
      id: source.id,
      title: source.title?.trim() || 'Notification Update',
      message: formatNotificationMessage(source.message),
      type: (source.type || 'GENERAL').toUpperCase(),
      priority: source.priority,
      createdBy: source.createdBy ?? null,
      createdAt: source.createdAt ?? null,
      targetUrl,
      metadata: parseAuditMetadata(source.metadataJson)
    });
  }

  clear(): void {
    this.activeSubject.next(null);
  }
}
