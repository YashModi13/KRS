import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { NotificationFocusService, FocusedNotificationContext } from '../../../services/notification-focus.service';
import { LocalDateTimePipe } from '../../../pipes/local-date-time.pipe';

@Component({
  selector: 'app-notification-context-banner',
  standalone: true,
  imports: [CommonModule, LocalDateTimePipe],
  templateUrl: './notification-context-banner.component.html',
  styleUrl: './notification-context-banner.component.css'
})
export class NotificationContextBannerComponent {
  readonly focusService = inject(NotificationFocusService);
  isExpanded = true;

  toggleExpand(): void {
    this.isExpanded = !this.isExpanded;
  }

  dismiss(): void {
    this.isExpanded = true;
    this.focusService.clear();
  }

  getActionLabel(ctx: FocusedNotificationContext): string {
    const action = (ctx.metadata?.action || '').toUpperCase();
    if (action === 'CREATE') return 'CREATED';
    if (action === 'DELETE') return 'DELETED';
    if (action === 'UPDATE') return 'UPDATED';
    return 'UPDATE';
  }

  getActionClass(ctx: FocusedNotificationContext): string {
    const action = (ctx.metadata?.action || '').toUpperCase();
    if (action === 'CREATE') return 'act-create';
    if (action === 'DELETE') return 'act-delete';
    return 'act-update';
  }
}
