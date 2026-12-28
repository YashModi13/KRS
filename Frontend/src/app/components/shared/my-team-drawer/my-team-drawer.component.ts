import { Component, EventEmitter, Input, OnChanges, OnDestroy, Output, SimpleChanges, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MyTeamResponse, TeamMemberNode } from '../../../services/my-team.service';
import { AppSettingsService } from '../../../services/app-settings.service';
import { LocalDateTimePipe } from '../../../pipes/local-date-time.pipe';
import { parseServerTimestamp } from '../../../utils/date-time.util';

@Component({
  selector: 'app-my-team-drawer',
  standalone: true,
  imports: [CommonModule, LocalDateTimePipe],
  templateUrl: './my-team-drawer.component.html',
  styleUrl: './my-team-drawer.component.css'
})
export class MyTeamDrawerComponent implements OnChanges, OnDestroy {
  private readonly appSettingsService = inject(AppSettingsService);

  @Input() open = false;
  @Input() loading = false;
  @Input() team: MyTeamResponse | null = null;
  @Output() closeDrawer = new EventEmitter<void>();
  @Output() refreshTeam = new EventEmitter<void>();

  collapsedIds = new Set<number>();
  private tick = 0;
  private timer: ReturnType<typeof setInterval> | null = null;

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

  formatLastSeen(node: TeamMemberNode): string {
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
