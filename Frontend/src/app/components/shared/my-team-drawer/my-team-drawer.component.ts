import { Component, EventEmitter, HostListener, Input, OnChanges, OnDestroy, Output, SimpleChanges, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Constants } from '../../../utils/constant';
import { FormsModule } from '@angular/forms';
import {
  MyTeamResponse,
  MyTeamService,
  TeamMemberNode,
  TeamNotifPagePref
} from '../../../services/my-team.service';
import { AppSettingsService } from '../../../services/app-settings.service';
import { LocalDateTimePipe } from '../../../pipes/local-date-time.pipe';
import { parseServerTimestamp } from '../../../utils/date-time.util';

const AVATAR_PALETTE = [
  '#2563eb', '#0891b2', '#7c3aed', '#059669', '#d97706', '#dc2626', '#4f46e5', '#0d9488'
];

@Component({
  selector: 'app-my-team-drawer',
  standalone: true,
  imports: [CommonModule, FormsModule, LocalDateTimePipe],
  templateUrl: './my-team-drawer.component.html',
  styleUrl: './my-team-drawer.component.css'
})
export class MyTeamDrawerComponent implements OnChanges, OnDestroy {
  private readonly appSettingsService = inject(AppSettingsService);
  private readonly myTeamService = inject(MyTeamService);

  @Input() open = false;
  @Input() loading = false;
  @Input() team: MyTeamResponse | null = null;
  @Output() closeDrawer = new EventEmitter<void>();
  @Output() refreshTeam = new EventEmitter<void>();
  @Output() prefsModalChange = new EventEmitter<boolean>();

  collapsedIds = new Set<number>();
  private tick = 0;
  private timer: ReturnType<typeof setInterval> | null = null;

  // Per-member notification preference modal state
  editingMember: TeamMemberNode | null = null;
  isPrefsLoading = false;
  isPrefsSaving = false;
  prefMuteAll = false;
  prefPages: TeamNotifPagePref[] = [];

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['open']) {
      if (this.open) {
        this.startTicker();
      } else {
        this.stopTicker();
      }
    }
  }

  ngOnDestroy(): void {
    this.stopTicker();
  }

  @HostListener('document:keydown.escape')
  onEsc(): void {
    if (this.editingMember) {
      this.closePrefsModal();
    }
  }

  get allExpanded(): boolean {
    return this.collapsedIds.size === 0;
  }

  get hasNestedParents(): boolean {
    if (!this.team?.root) {
      return false;
    }
    return this.team.root.children.some(child => child.directCount > 0);
  }

  toggleExpandAll(): void {
    if (!this.team?.root) {
      return;
    }
    if (this.collapsedIds.size > 0) {
      this.collapsedIds.clear();
      return;
    }
    const next = new Set<number>();
    const collect = (node: TeamMemberNode) => {
      if (!node.isSelf && node.directCount > 0) {
        next.add(node.id);
      }
      node.children.forEach(collect);
    };
    collect(this.team.root);
    this.collapsedIds = next;
  }

  toggleNode(nodeId: number): void {
    if (this.collapsedIds.has(nodeId)) {
      this.collapsedIds.delete(nodeId);
    } else {
      this.collapsedIds.add(nodeId);
    }
  }

  onNodeSpace(node: TeamMemberNode, event: Event): void {
    if (node.directCount > 0) {
      event.preventDefault();
      this.toggleNode(node.id);
    }
  }

  isExpanded(nodeId: number): boolean {
    return !this.collapsedIds.has(nodeId);
  }

  openPrefsModal(node: TeamMemberNode, event: Event): void {
    event.stopPropagation();
    this.editingMember = node;
    this.prefsModalChange.emit(true);
    this.isPrefsLoading = true;
    this.prefMuteAll = false;
    this.prefPages = [];

    this.myTeamService.getMemberPrefs(node.id).subscribe({
      next: res => {
        this.prefMuteAll = !!res.muteAll;
        this.prefPages = (res.pages || []).map(p => ({ ...p }));
        this.isPrefsLoading = false;
      },
      error: () => {
        this.isPrefsLoading = false;
        this.closePrefsModal();
      }
    });
  }

  closePrefsModal(): void {
    this.editingMember = null;
    this.prefPages = [];
    this.prefMuteAll = false;
    this.prefsModalChange.emit(false);
  }

  enableAllPrefs(): void {
    this.prefMuteAll = false;
    this.prefPages.forEach(p => {
      p.allowCreate = true;
      p.allowUpdate = true;
      p.allowDelete = true;
    });
  }

  muteAllMatrix(): void {
    this.prefPages.forEach(p => {
      p.allowCreate = false;
      p.allowUpdate = false;
      p.allowDelete = false;
    });
  }

  isRowAllEnabled(row: TeamNotifPagePref): boolean {
    return row.allowCreate && row.allowUpdate && row.allowDelete;
  }

  getPrefIconUrl(row: TeamNotifPagePref): string | null {
    const map = Constants.RBAC.PAGE_ICON_URLS;
    const key = (row.pageKey || '').toUpperCase().trim();
    if (key && map[key]) return map[key];
    const lbl = (row.label || '').toLowerCase().trim();
    if (lbl.includes('rab fdr') || lbl.includes('ra bill')) return Constants.ICONS.RA_BILLS;
    if (lbl.includes('tender')) return Constants.ICONS.NEW_TENDERS;
    if (lbl.includes('project')) return Constants.ICONS.PROJECTS;
    if (lbl.includes('deposit')) return Constants.ICONS.DEPOSITS;
    if (lbl.includes('user')) return Constants.ICONS.USER_MANAGEMENT;
    if (lbl.includes('role')) return Constants.ICONS.ROLE_MANAGEMENT;
    if (lbl.includes('master')) return Constants.ICONS.MASTER_DATA;
    if (lbl.includes('email') || lbl.includes('2fa')) return Constants.ICONS.EMAIL_SETTINGS;
    if (lbl.includes('backup')) return Constants.ICONS.DB_BACKUP;
    if (lbl.includes('error') || lbl.includes('activity')) return Constants.ICONS.ERROR_LOGS;
    if (lbl.includes('setting')) return Constants.ICONS.SETTINGS;
    if (lbl.includes('dashboard')) return Constants.ICONS.DASHBOARD;
    return null;
  }

  toggleRow(row: TeamNotifPagePref): void {
    const next = !this.isRowAllEnabled(row);
    row.allowCreate = next;
    row.allowUpdate = next;
    row.allowDelete = next;
  }

  savePrefs(): void {
    if (!this.editingMember) {
      return;
    }
    const disabledRules: Array<{ pageKey: string; actionType: 'CREATE' | 'UPDATE' | 'DELETE' | 'ALL' }> = [];
    if (!this.prefMuteAll) {
      for (const row of this.prefPages) {
        if (!row.allowCreate && !row.allowUpdate && !row.allowDelete) {
          disabledRules.push({ pageKey: row.pageKey, actionType: 'ALL' });
        } else {
          if (!row.allowCreate) disabledRules.push({ pageKey: row.pageKey, actionType: 'CREATE' });
          if (!row.allowUpdate) disabledRules.push({ pageKey: row.pageKey, actionType: 'UPDATE' });
          if (!row.allowDelete) disabledRules.push({ pageKey: row.pageKey, actionType: 'DELETE' });
        }
      }
    }

    const memberId = this.editingMember.id;
    this.isPrefsSaving = true;
    this.myTeamService.saveMemberPrefs(memberId, {
      muteAll: this.prefMuteAll,
      disabledRules
    }).subscribe({
      next: () => {
        this.isPrefsSaving = false;
        this.closePrefsModal();
        this.refreshTeam.emit();
      },
      error: () => {
        this.isPrefsSaving = false;
      }
    });
  }

  getInitials(username: string): string {
    const clean = (username || '?').trim();
    if (!clean) {
      return '?';
    }
    const parts = clean.split(/[\s._-]+/).filter(Boolean);
    if (parts.length >= 2) {
      return (parts[0][0] + parts[1][0]).toUpperCase();
    }
    return clean.slice(0, 2).toUpperCase();
  }

  getAvatarColor(username: string): string {
    let hash = 0;
    const text = username || '';
    for (let i = 0; i < text.length; i++) {
      hash = (hash * 31 + text.charCodeAt(i)) | 0;
    }
    return AVATAR_PALETTE[Math.abs(hash) % AVATAR_PALETTE.length];
  }

  formatLastSeenBadge(node: TeamMemberNode): string {
    void this.tick;
    if (node.online) {
      return 'Live';
    }
    if (!node.lastSeenAt) {
      return 'Offline';
    }
    const dt = parseServerTimestamp(node.lastSeenAt, this.appSettingsService.current.serverUtcOffset);
    if (!dt) {
      return 'Offline';
    }
    const diffSec = Math.max(0, Math.floor((Date.now() - dt.getTime()) / 1000));
    if (diffSec < 60) return 'Just now';
    const mins = Math.floor(diffSec / 60);
    if (mins < 60) return `${mins}m ago`;
    const hrs = Math.floor(mins / 60);
    if (hrs < 24) return `${hrs}h ago`;
    const days = Math.floor(hrs / 24);
    if (days < 30) return `${days}d ago`;
    const months = Math.floor(days / 30);
    return `${months}mo ago`;
  }

  trackById(_index: number, node: TeamMemberNode): number {
    return node.id;
  }

  private startTicker(): void {
    this.stopTicker();
    this.timer = setInterval(() => {
      this.tick++;
    }, 30000);
  }

  private stopTicker(): void {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }
}
