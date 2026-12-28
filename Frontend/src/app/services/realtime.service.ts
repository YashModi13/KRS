import { Injectable, NgZone, inject } from '@angular/core';
import { BehaviorSubject, Observable, Subject, Subscription } from 'rxjs';
import { debounceTime, filter } from 'rxjs/operators';
import { RestUrl } from '../utils/rest-url';
import { Constants } from '../utils/constant';
import { LoadingService } from './loading.service';
import { PermissionService } from './permission.service';

export interface RealtimeNotificationPayload {
  id?: number;
  title?: string | null;
  message?: string;
  type?: string;
  priority?: string;
  targetRoute?: string | null;
  entityType?: string | null;
  entityId?: string | null;
  metadataJson?: string | null;
  createdBy?: string | null;
  createdAt?: string | null;
}

export interface RealtimeEvent {
  type: 'DATA_CHANGED' | 'CONNECTED' | 'PING' | 'PONG' | string;
  topics?: string[];
  method?: string;
  path?: string;
  actor?: string;
  timestamp?: string;
  payload?: RealtimeNotificationPayload | null;
}

export type WsConnectionState = 'connected' | 'connecting' | 'disconnected';

@Injectable({
  providedIn: 'root'
})
export class RealtimeService {
  private readonly zone = inject(NgZone);
  private readonly loadingService = inject(LoadingService);
  private readonly permissionService = inject(PermissionService);

  private socket: WebSocket | null = null;
  private activeToken: string | null = null;
  private manuallyClosed = false;
  private reconnectAttempt = 0;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private pingTimer: ReturnType<typeof setInterval> | null = null;

  private readonly eventSubject = new Subject<RealtimeEvent>();
  private readonly stateSubject = new BehaviorSubject<WsConnectionState>('disconnected');

  readonly events$ = this.eventSubject.asObservable();
  readonly connectionState$ = this.stateSubject.asObservable();
  readonly notificationPopups$ = this.events$.pipe(
    filter(evt => evt.type === 'DATA_CHANGED' && !!evt.payload?.message)
  );

  connect(token: string | null): void {
    if (!token) {
      this.disconnect();
      return;
    }
    if (this.socket && this.activeToken === token &&
        (this.socket.readyState === WebSocket.OPEN || this.socket.readyState === WebSocket.CONNECTING)) {
      return;
    }
    this.cleanupSocket();
    this.activeToken = token;
    this.manuallyClosed = false;
    this.openSocket(token);
  }

  disconnect(): void {
    this.manuallyClosed = true;
    this.activeToken = null;
    this.reconnectAttempt = 0;
    this.clearTimers();
    this.cleanupSocket();
    this.stateSubject.next('disconnected');
  }

  onTopics(...topics: string[]): Observable<RealtimeEvent> {
    const requested = new Set(topics.map(t => t.toUpperCase()));
    return this.events$.pipe(
      filter(evt => evt.type === 'DATA_CHANGED'),
      filter(evt => this.matchesTopics(evt.topics, requested)),
      debounceTime(Constants.WEBSOCKET.DEBOUNCE_MS)
    );
  }

  onTopicsSilent(
    topics: string[],
    handler: (evt: RealtimeEvent) => void,
    requiredViewPage?: string
  ): Subscription {
    return this.onTopics(...topics).subscribe(evt => {
      if (requiredViewPage && !this.permissionService.canViewPage(requiredViewPage)) {
        return;
      }
      this.loadingService.runSilently(() => handler(evt));
    });
  }

  private matchesTopics(eventTopics: string[] | undefined, requested: Set<string>): boolean {
    if (!eventTopics || eventTopics.length === 0) {
      return false;
    }
    for (const topic of eventTopics) {
      const upper = topic.toUpperCase();
      if (upper === Constants.WEBSOCKET.TOPICS.ALL || requested.has(upper)) {
        return true;
      }
    }
    return false;
  }

  private openSocket(token: string): void {
    if (this.manuallyClosed) {
      return;
    }
    this.stateSubject.next('connecting');
    const url = `${RestUrl.WS_URL}?token=${encodeURIComponent(token)}`;
    let ws: WebSocket;
    try {
      ws = new WebSocket(url);
    } catch {
      this.scheduleReconnect();
      return;
    }
    this.socket = ws;

    ws.onopen = () => {
      this.zone.run(() => {
        this.reconnectAttempt = 0;
        this.stateSubject.next('connected');
        this.startPingLoop();
      });
    };

    ws.onmessage = (msgEvent: MessageEvent) => {
      this.handleMessage(msgEvent.data);
    };

    ws.onclose = () => {
      this.zone.run(() => {
        this.stopPingLoop();
        if (this.socket === ws) {
          this.socket = null;
        }
        this.stateSubject.next('disconnected');
        if (!this.manuallyClosed && this.activeToken) {
          this.scheduleReconnect();
        }
      });
    };

    ws.onerror = () => {
      // onclose immediately follows onerror and handles reconnection
    };
  }

  private handleMessage(raw: unknown): void {
    if (typeof raw !== 'string' || !raw.trim()) {
      return;
    }
    let parsed: RealtimeEvent;
    try {
      parsed = JSON.parse(raw) as RealtimeEvent;
    } catch {
      return;
    }
    if (parsed.type === 'PING') {
      this.sendSafe('PONG');
      return;
    }
    if (parsed.type === 'PONG' || parsed.type === 'CONNECTED') {
      return;
    }
    this.zone.run(() => {
      this.eventSubject.next(parsed);
    });
  }

  private sendSafe(message: string): void {
    if (this.socket && this.socket.readyState === WebSocket.OPEN) {
      try {
        this.socket.send(message);
      } catch {
        // Ignore send errors on closing socket
      }
    }
  }

  private startPingLoop(): void {
    this.stopPingLoop();
    this.pingTimer = setInterval(() => {
      this.sendSafe('PING');
    }, Constants.WEBSOCKET.PING_INTERVAL_MS);
  }

  private stopPingLoop(): void {
    if (this.pingTimer) {
      clearInterval(this.pingTimer);
      this.pingTimer = null;
    }
  }

  private scheduleReconnect(): void {
    if (this.reconnectTimer || this.manuallyClosed || !this.activeToken) {
      return;
    }
    const delay = Math.min(
      Constants.WEBSOCKET.RECONNECT_BASE_MS * Math.pow(2, this.reconnectAttempt),
      Constants.WEBSOCKET.RECONNECT_MAX_MS
    );
    this.reconnectAttempt++;
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      if (!this.manuallyClosed && this.activeToken) {
        this.openSocket(this.activeToken);
      }
    }, delay);
  }

  private clearTimers(): void {
    this.stopPingLoop();
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }

  private cleanupSocket(): void {
    this.stopPingLoop();
    if (this.socket) {
      const old = this.socket;
      this.socket = null;
      old.onopen = null;
      old.onmessage = null;
      old.onclose = null;
      old.onerror = null;
      try {
        if (old.readyState === WebSocket.OPEN || old.readyState === WebSocket.CONNECTING) {
          old.close();
        }
      } catch {
        // Socket already closed
      }
    }
  }
}
