import { Component, ElementRef, HostListener, inject, OnInit, ViewChild } from '@angular/core';
import { RouterOutlet, RouterLink, RouterLinkActive, Router, NavigationEnd } from '@angular/router';
import { CommonModule } from '@angular/common';
import { filter } from 'rxjs/operators';
import { AuthService } from './services/auth.service';
import { NotificationService, Notification } from './services/notification.service';
import { ToastService, Toast } from './services/toast.service';
import { ThemeService } from './services/theme.service';
import { LoadingService } from './services/loading.service';
import { PermissionService } from './services/permission.service';
import { ConfirmDialogService, ConfirmDialogState } from './services/confirm-dialog.service';
import { RealtimeService, RealtimeNotificationPayload, WsConnectionState } from './services/realtime.service';
import { AppSettingsService } from './services/app-settings.service';
import { NotificationSoundService } from './services/notification-sound.service';
import { LocalDateTimePipe } from './pipes/local-date-time.pipe';
import { NotificationContextBannerComponent } from './components/shared/notification-context-banner/notification-context-banner.component';
import { MyTeamDrawerComponent } from './components/shared/my-team-drawer/my-team-drawer.component';
import { AiChatDrawerComponent } from './components/shared/ai-chat-drawer/ai-chat-drawer.component';
import { AiAssistantService, AiStatus } from './services/ai-assistant.service';
import { MyTeamService, MyTeamResponse } from './services/my-team.service';
import { NotificationFocusService } from './services/notification-focus.service';
import { parseServerTimestamp } from './utils/date-time.util';
import {
  formatNotificationMessage,
  parseAuditMetadata,
  resolveDynamicNotificationIcon,
  resolveNotificationTarget,
  AuditMetadata,
  NotificationTarget
} from './utils/notification-route.util';
import { Constants } from './utils/constant';
import { Subscription } from 'rxjs';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, CommonModule, LocalDateTimePipe, NotificationContextBannerComponent, MyTeamDrawerComponent, AiChatDrawerComponent],
  templateUrl: './app.component.html'
})
export class AppComponent implements OnInit {
  authService = inject(AuthService);
  notificationService = inject(NotificationService);
  notificationFocusService = inject(NotificationFocusService);
  myTeamService = inject(MyTeamService);
  aiAssistantService = inject(AiAssistantService);
  toastService = inject(ToastService);
  themeService = inject(ThemeService);
  loadingService = inject(LoadingService);
  permissionService = inject(PermissionService);
  confirmDialogService = inject(ConfirmDialogService);
  realtimeService = inject(RealtimeService);
  appSettingsService = inject(AppSettingsService);
  soundService = inject(NotificationSoundService);
  router = inject(Router);
  readonly PAGE = Constants.PAGE_KEYS;
  readonly ICONS = Constants.ICONS;

  isMyTeamOpen = false;
  isMyTeamLoading = false;
  isMyTeamPrefsOpen = false;
  myTeamData: MyTeamResponse | null = null;
  isAiChatOpen = false;
  aiStatus: AiStatus | null = null;
  logoUrl = Constants.SETTINGS.DEFAULT_LOGO_PATH;
  wsState: WsConnectionState = 'disconnected';
  private wsSubs: Subscription[] = [];

  livePopups: Array<{
    uid: string;
    id?: number;
    title: string;
    message: string;
    type: string;
    priority: string;
    targetRoute?: string | null;
    entityType?: string | null;
    entityId?: string | null;
    metadataJson?: string | null;
    actionLabel?: string | null;
    resolvedUrl?: string | null;
    createdBy?: string | null;
    createdAt?: string | null;
    durationMs: number;
    remainingMs: number;
    paused: boolean;
    startedAt: number;
    timer: ReturnType<typeof setTimeout> | null;
  }> = [];
  private readonly shownPopupIds = new Set<number>();

  loadingMessage = Constants.LOADING.DEFAULT_MESSAGE;
  confirmState: ConfirmDialogState | null = null;

  toast: Toast | null = null;

  title = '';
  subTitle = '';

  @ViewChild('notifList') private notifListRef?: ElementRef<HTMLElement>;

  isSidebarCollapsed = false;
  isNotifOpen = false;
  notifications: Notification[] = [];
  unreadCount = 0;
  loggedInUser = '';
  loggedInRole = '';

  limit = 50;
  offset = 0;
  isLoading = false;
  hasMore = true;

  activeNotifFilter: 'all' | 'unread' | 'read' = 'all';
  private readonly expandedNotifIds = new Set<number>();
  private readonly stickyUnreadIds = new Set<number>();
  private readonly archivedNotifIds = new Set<number>();
  private readonly pendingReadOverrides = new Map<number, boolean>();

  get computedUnreadCount(): number {
    const unreadInList = this.notifications.filter(n => !n.isRead).length;
    return Math.max(this.unreadCount, unreadInList);
  }

  get readNotificationsCount(): number {
    return this.notifications.filter(n => n.isRead).length;
  }

  get filteredNotifications(): Notification[] {
    if (this.activeNotifFilter === 'unread') {
      return this.notifications.filter(n => !n.isRead || this.stickyUnreadIds.has(n.id));
    }
    if (this.activeNotifFilter === 'read') {
      return this.notifications.filter(n => n.isRead);
    }
    return this.notifications;
  }

  trackByNotifId(_index: number, notif: Notification): number {
    return notif.id;
  }

  setNotifFilter(filter: 'all' | 'unread' | 'read') {
    this.activeNotifFilter = filter;
    this.stickyUnreadIds.clear();
  }

  ngOnInit() {
    this.title = Constants.APP.NAME;
    this.subTitle = Constants.APP.SUBTITLE;

    this.appSettingsService.settings$.subscribe(cfg => {
      this.title = cfg.appName;
      this.subTitle = cfg.organizationTitle;
      this.logoUrl = this.appSettingsService.getLogoUrl(cfg);
      this.updateFavicon(this.logoUrl);
    });
    this.appSettingsService.loadPublicSettings().subscribe({
      error: () => {
        // Keep built-in defaults if public settings fetch fails
      }
    });

    this.toastService.toast$.subscribe(t => this.toast = t);
    this.confirmDialogService.state$.subscribe(state => this.confirmState = state);
    this.realtimeService.connectionState$.subscribe(state => this.wsState = state);
    this.notificationService.unreadCount$.subscribe(count => this.unreadCount = count);

    // Subscribe to reactive authState$ changes
    this.authService.authState$.subscribe(isLoggedIn => {
      this.refreshUserData(isLoggedIn);
    });

    // Also refresh on navigation end
    this.router.events.pipe(
      filter(event => event instanceof NavigationEnd)
    ).subscribe(() => {
      if (this.authService.isLoggedIn()) {
        this.refreshUserData(true);
      }
    });
  }

  refreshUserData(isLoggedIn: boolean) {
    if (isLoggedIn) {
      this.loggedInUser = this.authService.getUsername();
      this.loggedInRole = this.authService.getRole();
      
      const savedUserTheme = this.loggedInUser ? localStorage.getItem(`krs_theme_${this.loggedInUser}`) : null;
      this.themeService.applyUserTheme(savedUserTheme, this.loggedInUser);
      this.soundService.initForUser(this.loggedInUser);

      if (!this.permissionService.isLoaded) {
        this.permissionService.loadMyPermissions().subscribe();
      }

      this.realtimeService.connect(this.authService.getToken());
      this.ensureRealtimeSubscriptions();

      this.notificationService.fetchUnreadCount();
      this.notificationService.loadModuleRulesMeta();
      this.loadMyTeam(true);
      this.loadAiStatus();
      
      if (this.notifications.length === 0) {
        this.offset = 0;
        this.hasMore = true;
        this.loadMoreNotifications();
      }
    } else {
      this.loggedInUser = '';
      this.loggedInRole = '';
      this.notifications = [];
      this.unreadCount = 0;
      this.expandedNotifIds.clear();
      this.stickyUnreadIds.clear();
      this.archivedNotifIds.clear();
      this.pendingReadOverrides.clear();
      this.isMyTeamOpen = false;
      this.myTeamData = null;
      this.isAiChatOpen = false;
      this.aiStatus = null;
      this.clearRealtimeSubscriptions();
      this.notificationFocusService.clear();
      this.realtimeService.disconnect();
      this.permissionService.clearPermissions();
      this.themeService.resetToDefaultTheme();
    }
  }

  private ensureRealtimeSubscriptions(): void {
    if (this.wsSubs.length > 0) {
      return;
    }
    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSubs.push(
      this.realtimeService.onTopicsSilent([T.NOTIFICATIONS], () => {
        this.notificationService.fetchUnreadCount();
        const fetchLimit = Math.min(200, Math.max(this.limit, this.notifications.length));
        this.notificationService.fetchNotifications(fetchLimit, 0).subscribe({
          next: data => {
            this.mergeIncomingNotifications(data || [], fetchLimit);
          }
        });
      }),
      this.realtimeService.onTopicsSilent([T.PERMISSIONS, T.ROLES, T.USERS], () => {
        this.permissionService.loadMyPermissions(true).subscribe({
          next: () => {
            this.redirectIfCurrentRouteRevoked();
            this.loadAiStatus();
          }
        });
      }),
      this.realtimeService.onTopicsSilent([T.APP_SETTINGS], () => {
        this.appSettingsService.loadPublicSettings().subscribe();
        this.loadAiStatus();
      }),
      this.realtimeService.onTopicsSilent([T.PRESENCE, T.USERS], () => {
        this.loadMyTeam(true);
      }),
      this.realtimeService.notificationPopups$.subscribe(evt => {
        if (evt.payload) {
          this.showLivePopup(evt.payload);
        }
      })
    );
  }

  private showLivePopup(payload: RealtimeNotificationPayload): void {
    if (!payload.message) {
      return;
    }
    if (payload.id != null) {
      if (this.shownPopupIds.has(payload.id)) {
        return;
      }
      this.shownPopupIds.add(payload.id);
      if (this.shownPopupIds.size > 100) {
        const first = this.shownPopupIds.values().next().value;
        if (first !== undefined) {
          this.shownPopupIds.delete(first);
        }
      }
    }

    const durationMs = Constants.NOTIFICATION_POPUP.DURATION_MS;
    const uid = `${payload.id ?? 'n'}_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
    const resolved = resolveNotificationTarget(payload, this.permissionService);
    const popup = {
      uid,
      id: payload.id,
      title: payload.title?.trim() || 'New Notification',
      message: formatNotificationMessage(payload.message),
      type: (payload.type || 'GENERAL').toUpperCase(),
      priority: (payload.priority || 'NORMAL').toUpperCase(),
      targetRoute: payload.targetRoute ?? null,
      entityType: payload.entityType ?? null,
      entityId: payload.entityId ?? null,
      metadataJson: payload.metadataJson ?? null,
      actionLabel: resolved?.label ?? null,
      resolvedUrl: resolved?.url ?? null,
      createdBy: payload.createdBy ?? null,
      createdAt: payload.createdAt ?? null,
      durationMs,
      remainingMs: durationMs,
      paused: false,
      startedAt: Date.now(),
      timer: null as ReturnType<typeof setTimeout> | null
    };

    popup.timer = setTimeout(() => this.dismissLivePopup(uid), durationMs);
    this.livePopups = [popup, ...this.livePopups];
    this.soundService.playChime(popup.priority);

    while (this.livePopups.length > Constants.NOTIFICATION_POPUP.MAX_VISIBLE) {
      const oldest = this.livePopups.pop();
      if (oldest?.timer) {
        clearTimeout(oldest.timer);
      }
    }
  }

  pauseLivePopup(uid: string): void {
    const popup = this.livePopups.find(p => p.uid === uid);
    if (!popup || popup.paused) {
      return;
    }
    popup.paused = true;
    const elapsed = Date.now() - popup.startedAt;
    popup.remainingMs = Math.max(400, popup.remainingMs - elapsed);
    if (popup.timer) {
      clearTimeout(popup.timer);
      popup.timer = null;
    }
  }

  resumeLivePopup(uid: string): void {
    const popup = this.livePopups.find(p => p.uid === uid);
    if (!popup || !popup.paused) {
      return;
    }
    popup.paused = false;
    popup.startedAt = Date.now();
    popup.timer = setTimeout(() => this.dismissLivePopup(uid), popup.remainingMs);
  }

  dismissLivePopup(uid: string, event?: Event): void {
    if (event) {
      event.stopPropagation();
    }
    const target = this.livePopups.find(p => p.uid === uid);
    if (target?.timer) {
      clearTimeout(target.timer);
    }
    this.livePopups = this.livePopups.filter(p => p.uid !== uid);
  }

  openLivePopup(popup: {
    uid: string;
    id?: number;
    title?: string;
    priority?: string;
    createdBy?: string | null;
    createdAt?: string | null;
    metadataJson?: string | null;
    resolvedUrl?: string | null;
    targetRoute?: string | null;
    entityType?: string | null;
    entityId?: string | null;
    message?: string;
    type?: string;
  }): void {
    if (popup.id) {
      this.notificationService.markAsRead(popup.id).subscribe();
      const match = this.notifications.find(n => n.id === popup.id);
      if (match && !match.isRead) {
        match.isRead = true;
        match.read = true;
      }
    }
    this.dismissLivePopup(popup.uid);
    const targetUrl = popup.resolvedUrl || resolveNotificationTarget(popup, this.permissionService)?.url;
    if (targetUrl) {
      this.notificationFocusService.setFocused(popup, targetUrl);
      this.router.navigateByUrl(targetUrl);
    } else {
      this.isNotifOpen = true;
    }
  }

  getNotificationTarget(notif: Notification): NotificationTarget | null {
    return resolveNotificationTarget(notif, this.permissionService);
  }

  getNotificationAudit(notif: Notification): AuditMetadata | null {
    return parseAuditMetadata(notif.metadataJson);
  }

  displayNotificationMessage(message: string | null | undefined): string {
    return formatNotificationMessage(message);
  }

  getPopupIcon(type: string): string {
    const upper = (type || '').toUpperCase();
    if (upper.includes('OVERDUE')) return '🚨';
    if (upper.includes('DB_BACKUP')) return '🗄️';
    if (upper.includes('RM') || upper.includes('SD')) return '🔒';
    if (upper.includes('APPROVAL')) return '📑';
    return '🔔';
  }

  onHeaderLogoError(): void {
    this.logoUrl = Constants.SETTINGS.DEFAULT_LOGO_PATH;
  }

  private updateFavicon(href: string): void {
    if (typeof document === 'undefined') {
      return;
    }
    const link = document.querySelector<HTMLLinkElement>('link[rel="icon"]');
    if (link && link.getAttribute('href') !== href) {
      link.setAttribute('href', href);
    }
  }

  private redirectIfCurrentRouteRevoked(): void {
    if (!this.authService.isLoggedIn() || this.authService.isSuperAdmin()) {
      return;
    }
    const activeRoute = this.getActiveRouteDataPage();
    if (!activeRoute || this.permissionService.canViewPage(activeRoute)) {
      return;
    }
    this.toastService.error(Constants.RBAC.ACCESS_DENIED_MSG);
    const fallback = this.permissionService.getFirstAllowedRoute();
    if (fallback) {
      this.router.navigate([fallback]);
    } else {
      this.toastService.error(Constants.RBAC.NO_ACCESS_MSG);
    }
  }

  private getActiveRouteDataPage(): string | null {
    let current = this.router.routerState.snapshot.root;
    while (current.firstChild) {
      current = current.firstChild;
    }
    return (current.data?.['page'] as string) || null;
  }

  private clearRealtimeSubscriptions(): void {
    this.wsSubs.forEach(s => s.unsubscribe());
    this.wsSubs = [];
    this.livePopups.forEach(p => {
      if (p.timer) {
        clearTimeout(p.timer);
      }
    });
    this.livePopups = [];
    this.shownPopupIds.clear();
  }

  private mergeIncomingNotifications(incoming: Notification[], fetchLimit: number): void {
    const listEl = this.notifListRef?.nativeElement;
    const prevScrollTop = listEl ? listEl.scrollTop : 0;
    const prevScrollHeight = listEl ? listEl.scrollHeight : 0;
    const existingIds = new Set(this.notifications.map(n => n.id));
    const existingById = new Map(this.notifications.map(n => [n.id, n]));

    const visibleIncoming = incoming.filter(item => !this.archivedNotifIds.has(item.id));
    const merged: Notification[] = visibleIncoming.map(item => {
      const prev = existingById.get(item.id);
      const overrideRead = this.pendingReadOverrides.get(item.id);
      const isRead = overrideRead !== undefined ? overrideRead : item.isRead;
      return {
        ...item,
        isRead,
        read: isRead,
        isExpanded: this.expandedNotifIds.has(item.id) || Boolean(prev?.isExpanded)
      };
    });

    // Count items genuinely prepended ahead of the user's previously visible top item
    const prevTopId = this.notifications[0]?.id;
    let prependedCount = 0;
    if (prevTopId !== undefined && merged.length > 0 && merged[0].id !== prevTopId) {
      for (const item of merged) {
        if (item.id === prevTopId) {
          break;
        }
        if (!existingIds.has(item.id)) {
          prependedCount++;
        }
      }
    }

    // Keep any extra already-loaded pages beyond the 200 refresh cap
    if (this.notifications.length > fetchLimit) {
      const mergedIds = new Set(merged.map(n => n.id));
      for (const existing of this.notifications) {
        if (!mergedIds.has(existing.id) && !this.archivedNotifIds.has(existing.id)) {
          merged.push(existing);
        }
      }
    }

    this.notifications = merged;
    this.offset = this.notifications.length;
    if (fetchLimit >= this.notifications.length) {
      this.hasMore = incoming.length >= fetchLimit;
    }

    if (listEl && this.isNotifOpen && prevScrollTop > 0 && prependedCount > 0) {
      requestAnimationFrame(() => {
        const delta = listEl.scrollHeight - prevScrollHeight;
        if (delta > 0) {
          listEl.scrollTop = prevScrollTop + delta;
        }
      });
    }
  }

  loadMoreNotifications() {
    if (this.isLoading || !this.hasMore) return;
    this.isLoading = true;
    
    this.notificationService.fetchNotifications(this.limit, this.offset).subscribe({
      next: data => {
        const rows = data || [];
        if (rows.length < this.limit) {
          this.hasMore = false;
        }
        const existingIds = new Set(this.notifications.map(n => n.id));
        const appended = rows
          .filter(n => !existingIds.has(n.id) && !this.archivedNotifIds.has(n.id))
          .map(n => ({
            ...n,
            isExpanded: this.expandedNotifIds.has(n.id)
          }));
        this.notifications = [...this.notifications, ...appended];
        this.offset = this.notifications.length;
        this.isLoading = false;
      },
      error: () => {
        this.isLoading = false;
      }
    });
  }

  onScroll(event: any) {
    const element = event.target;
    if (element.scrollHeight - element.scrollTop <= element.clientHeight + 20) {
      this.loadMoreNotifications();
    }
  }

  toggleSidebar() {
    this.isSidebarCollapsed = !this.isSidebarCollapsed;
  }

  toggleNotifications() {
    this.isNotifOpen = !this.isNotifOpen;
    if (this.isNotifOpen) {
      this.isMyTeamOpen = false;
    } else {
      this.stickyUnreadIds.clear();
    }
  }

  toggleMyTeam() {
    this.isMyTeamOpen = !this.isMyTeamOpen;
    if (this.isMyTeamOpen) {
      this.isNotifOpen = false;
      this.loadMyTeam(false);
    }
  }

  loadMyTeam(silent: boolean) {
    if (!this.authService.isLoggedIn()) {
      return;
    }
    const fetch = () => {
      this.myTeamService.getMyTeam().subscribe({
        next: res => {
          this.myTeamData = res;
          if (!res || res.totalReports <= 0) {
            this.isMyTeamOpen = false;
          }
          this.isMyTeamLoading = false;
        },
        error: () => {
          this.isMyTeamLoading = false;
        }
      });
    };
    if (silent) {
      this.loadingService.runSilently(fetch);
    } else {
      this.isMyTeamLoading = true;
      fetch();
    }
  }

  toggleNotification(notif: Notification) {
    if (typeof window !== 'undefined' && window.getSelection()?.toString().trim()) {
      return;
    }
    const nextExpanded = !notif.isExpanded;
    notif.isExpanded = nextExpanded;
    if (nextExpanded) {
      this.expandedNotifIds.add(notif.id);
    } else {
      this.expandedNotifIds.delete(notif.id);
      this.stickyUnreadIds.delete(notif.id);
    }
    if (!notif.isRead) {
      if (nextExpanded && this.activeNotifFilter === 'unread') {
        this.stickyUnreadIds.add(notif.id);
      }
      notif.isRead = true;
      notif.read = true;
      this.unreadCount = Math.max(0, this.unreadCount - 1);
      this.pendingReadOverrides.set(notif.id, true);
      this.notificationService.markAsRead(notif.id).subscribe({
        next: () => this.pendingReadOverrides.delete(notif.id),
        error: () => {
          this.pendingReadOverrides.delete(notif.id);
          notif.isRead = false;
          notif.read = false;
          this.stickyUnreadIds.delete(notif.id);
          this.unreadCount++;
        }
      });
    }
  }

  openNotificationTarget(notif: Notification, event: Event) {
    event.stopPropagation();
    if (!notif.isRead) {
      notif.isRead = true;
      notif.read = true;
      this.unreadCount = Math.max(0, this.unreadCount - 1);
      this.pendingReadOverrides.set(notif.id, true);
      this.notificationService.markAsRead(notif.id).subscribe({
        next: () => this.pendingReadOverrides.delete(notif.id),
        error: () => this.pendingReadOverrides.delete(notif.id)
      });
    }
    const target = resolveNotificationTarget(notif, this.permissionService);
    if (target) {
      this.stickyUnreadIds.clear();
      this.isNotifOpen = false;
      this.notificationFocusService.setFocused(notif, target.url);
      this.router.navigateByUrl(target.url);
    }
  }

  archiveNotification(notif: Notification, event: Event) {
    event.stopPropagation();
    this.archivedNotifIds.add(notif.id);
    this.expandedNotifIds.delete(notif.id);
    this.stickyUnreadIds.delete(notif.id);
    this.notifications = this.notifications.filter(n => n.id !== notif.id);
    if (!notif.isRead) {
      this.unreadCount = Math.max(0, this.unreadCount - 1);
    }
    this.notificationService.archive(notif.id).subscribe({
      error: () => this.archivedNotifIds.delete(notif.id)
    });
  }

  toggleSingleRead(notif: Notification, event: Event) {
    event.stopPropagation();
    this.stickyUnreadIds.delete(notif.id);
    if (notif.isRead) {
      notif.isRead = false;
      notif.read = false;
      this.unreadCount++;
      this.pendingReadOverrides.set(notif.id, false);
      this.notificationService.markAsUnread(notif.id).subscribe({
        next: () => this.pendingReadOverrides.delete(notif.id),
        error: () => {
          this.pendingReadOverrides.delete(notif.id);
          notif.isRead = true;
          notif.read = true;
          this.unreadCount = Math.max(0, this.unreadCount - 1);
        }
      });
    } else {
      notif.isRead = true;
      notif.read = true;
      this.unreadCount = Math.max(0, this.unreadCount - 1);
      this.pendingReadOverrides.set(notif.id, true);
      this.notificationService.markAsRead(notif.id).subscribe({
        next: () => this.pendingReadOverrides.delete(notif.id),
        error: () => {
          this.pendingReadOverrides.delete(notif.id);
          notif.isRead = false;
          notif.read = false;
          this.unreadCount++;
        }
      });
    }
  }

  markAllAsRead() {
    this.stickyUnreadIds.clear();
    this.notifications.forEach(n => {
      n.isRead = true;
      n.read = true;
      this.pendingReadOverrides.set(n.id, true);
    });
    this.unreadCount = 0;
    this.notificationService.markAllAsRead().subscribe({
      next: () => this.pendingReadOverrides.clear(),
      error: () => this.pendingReadOverrides.clear()
    });
  }

  timeAgo(dateString: string): string {
    const date = parseServerTimestamp(dateString, this.appSettingsService.current.serverUtcOffset);
    if (!date) {
      return '';
    }
    const seconds = Math.max(0, Math.floor((Date.now() - date.getTime()) / 1000));
    if (seconds < 60) return 'Just now';
    let interval = seconds / 31536000;
    if (interval >= 1) return Math.floor(interval) + (Math.floor(interval) === 1 ? ' year ago' : ' years ago');
    interval = seconds / 2592000;
    if (interval >= 1) return Math.floor(interval) + (Math.floor(interval) === 1 ? ' month ago' : ' months ago');
    interval = seconds / 86400;
    if (interval >= 1) return Math.floor(interval) + (Math.floor(interval) === 1 ? ' day ago' : ' days ago');
    interval = seconds / 3600;
    if (interval >= 1) return Math.floor(interval) + (Math.floor(interval) === 1 ? ' hour ago' : ' hours ago');
    interval = seconds / 60;
    return Math.floor(interval) + (Math.floor(interval) === 1 ? ' minute ago' : ' minutes ago');
  }

  loadAiStatus(): void {
    this.aiAssistantService.getStatus().subscribe({
      next: status => {
        this.aiStatus = status;
        if (!status.enabled) {
          this.isAiChatOpen = false;
        }
      },
      error: () => {
        // Keep previous status cleanly if status check fails transiently
      }
    });
  }

  toggleAiChat(): void {
    if (!this.aiStatus?.enabled) {
      return;
    }
    this.isAiChatOpen = !this.isAiChatOpen;
    if (this.isAiChatOpen) {
      this.isNotifOpen = false;
      this.isMyTeamOpen = false;
      this.loadAiStatus();
    }
  }

  logout() {
    const username = this.authService.getUsername();
    this.permissionService.clearPermissions();
    this.authService.logout();
    const msg = Constants.MESSAGES.SUCCESS.LOGOUT_SUCCESS.replace('{{USERNAME}}', username || 'User');
    this.toastService.success(msg);
    this.router.navigate(['/login']);
  }

  getNotifTypeClass(notif: Notification): string {
    const t = (notif.type || '').toUpperCase();
    const msg = (notif.message || '').toUpperCase();
    if (t.includes('OVERDUE') || msg.includes('OVERDUE')) return 'notif-type-overdue';
    if (t.includes('TIME_LIMIT') || msg.includes('TIME LIMIT') || msg.includes('DAYS LEFT')) return 'notif-type-timelimit';
    if (t.includes('RM') || t.includes('SD') || msg.includes('RETENTION') || msg.includes('SECURITY DEPOSIT')) return 'notif-type-finance';
    if (t.includes('APPROVAL') || msg.includes('RA BILL') || msg.includes('APPROV')) return 'notif-type-approval';
    if (t.includes('HINDRANCE') || msg.includes('HINDRANCE') || msg.includes('DISPUTE')) return 'notif-type-hindrance';
    if (t.includes('VISIT') || msg.includes('SITE VISIT') || msg.includes('INSPECT')) return 'notif-type-visit';
    if (t.includes('QUALITY') || msg.includes('MATERIAL')) return 'notif-type-quality';
    return 'notif-type-general';
  }

  getNotifIcon(notif: Notification): string {
    const dynamicIcon = resolveDynamicNotificationIcon(notif);
    if (dynamicIcon) {
      return dynamicIcon;
    }
    const cls = this.getNotifTypeClass(notif);
    switch (cls) {
      case 'notif-type-overdue': return '🚨';
      case 'notif-type-timelimit': return '⏳';
      case 'notif-type-finance': return '🔒';
      case 'notif-type-approval': return '📑';
      case 'notif-type-hindrance': return '⚠️';
      case 'notif-type-visit': return '🚗';
      case 'notif-type-quality': return '🧱';
      default: return '🔔';
    }
  }

  @HostListener('document:keydown.escape')
  onEscapeKey() {
    if (this.confirmState?.visible) {
      this.confirmDialogService.respond(false);
    } else if (this.isMyTeamPrefsOpen) {
      // Let MyTeamDrawerComponent close its inner modal on Escape first
      return;
    } else if (this.isMyTeamOpen) {
      this.isMyTeamOpen = false;
    } else if (this.isNotifOpen) {
      this.isNotifOpen = false;
    }
  }

  getNotifCategoryName(notif: Notification): string {
    const cls = this.getNotifTypeClass(notif);
    switch (cls) {
      case 'notif-type-overdue': return 'OVERDUE ALERT';
      case 'notif-type-timelimit': return 'TIME LIMIT WARNING';
      case 'notif-type-finance': return 'RM & SD RELEASE';
      case 'notif-type-approval': return 'RA BILL / APPROVAL';
      case 'notif-type-hindrance': return 'SITE HINDRANCE';
      case 'notif-type-visit': return 'SITE INSPECTION';
      case 'notif-type-quality': return 'QUALITY LAB TEST';
      default: return '';
    }
  }
}
