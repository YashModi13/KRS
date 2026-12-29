import { Component, HostListener, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {
  EmailAdminService,
  EmailConfig,
  EmailLog,
  EmailQuotaSummary,
  EmailTemplate
} from '../../../services/email-admin.service';
import { AppSettingsService } from '../../../services/app-settings.service';
import { AuthService } from '../../../services/auth.service';
import { PermissionService } from '../../../services/permission.service';
import { ToastService } from '../../../services/toast.service';
import { ConfirmDialogService } from '../../../services/confirm-dialog.service';
import { LocalDateTimePipe } from '../../../pipes/local-date-time.pipe';
import { SandboxedEmailHtmlDirective } from '../../../directives/sandboxed-email-html.directive';
import { Constants } from '../../../utils/constant';

@Component({
  selector: 'app-email-settings',
  standalone: true,
  imports: [CommonModule, FormsModule, LocalDateTimePipe, SandboxedEmailHtmlDirective],
  templateUrl: './email-settings.component.html',
  styleUrl: './email-settings.component.css'
})
export class EmailSettingsComponent implements OnInit, OnDestroy {
  private readonly realtimeService = inject(RealtimeService);
  private wsSub?: Subscription;
  private settingsSub?: Subscription;
  private readonly appSettingsService = inject(AppSettingsService);
  private readonly emailAdminService = inject(EmailAdminService);
  private readonly authService = inject(AuthService);
  private readonly permissionService = inject(PermissionService);
  private readonly toastService = inject(ToastService);
  private readonly confirmDialog = inject(ConfirmDialogService);

  readonly Constants = Constants;
  readonly placeholderTokens = [
    '{{LOGO_URL}}',
    '{{APP_NAME}}',
    '{{ORG_TITLE}}',
    '{{USERNAME}}',
    '{{OTP_CODE}}',
    '{{EXPIRY_MINUTES}}',
    '{{YEAR}}'
  ];
  activeTab: 'config' | 'templates' | 'logs' = 'config';

  isAuthorized = false;
  quota: EmailQuotaSummary | null = null;
  config: EmailConfig = {
    brevoEnabled: true,
    brevoApiUrl: 'https://api.brevo.com/v3/smtp/email',
    senderName: Constants.APP.NAME,
    senderEmail: '',
    dailyLimit: Constants.EMAIL_ADMIN.DEFAULT_DAILY_LIMIT,
    otpExpiryMinutes: 10,
    otpMaxAttempts: 5,
    resendCooldownSeconds: 60,
    logoUrl: ''
  };
  testEmailAddress = '';

  templates: EmailTemplate[] = [];
  editingTemplate: EmailTemplate | null = null;
  isCreatingTemplate = false;
  previewViewport: 'desktop' | 'mobile' = 'desktop';
  previewSrcDoc = '';
  previewSubject = '';
  modalPreviewTemplate: EmailTemplate | null = null;

  logs: EmailLog[] = [];
  logStatusFilter: 'ALL' | 'SENT' | 'FAILED' | 'LIMIT_REACHED' = 'ALL';
  logSearch = '';
  totalLogs = 0;
  logLimit = Constants.PAGINATION.DEFAULT_LIMIT;
  logOffset = 0;
  readonly logPageSizeOptions = Constants.PAGINATION.OPTIONS;

  selectedLogModal: EmailLog | null = null;
  logPreviewViewport: 'desktop' | 'mobile' = 'desktop';

  get canCreate(): boolean {
    return this.authService.isSuperAdmin()
      || this.permissionService.can(Constants.PAGE_KEYS.EMAIL_SETTINGS, Constants.ACTION_KEYS.CREATE);
  }

  get canEdit(): boolean {
    return this.authService.isSuperAdmin()
      || this.permissionService.can(Constants.PAGE_KEYS.EMAIL_SETTINGS, Constants.ACTION_KEYS.EDIT);
  }

  get canDelete(): boolean {
    return this.authService.isSuperAdmin()
      || this.permissionService.can(Constants.PAGE_KEYS.EMAIL_SETTINGS, Constants.ACTION_KEYS.DELETE);
  }

  ngOnInit(): void {
    this.isAuthorized = this.authService.isSuperAdmin()
      || this.permissionService.can(Constants.PAGE_KEYS.EMAIL_SETTINGS, Constants.ACTION_KEYS.VIEW);
    if (!this.isAuthorized) {
      return;
    }
    this.loadQuota();
    this.loadConfig();
    this.loadTemplates();
    this.loadLogs();

    this.settingsSub = this.appSettingsService.settings$.subscribe(() => {
      if (this.editingTemplate) {
        this.updatePreview(this.editingTemplate);
      } else if (this.modalPreviewTemplate) {
        this.updatePreview(this.modalPreviewTemplate);
      }
    });

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.EMAIL_SETTINGS], () => {
      this.loadQuota();
      this.loadLogs();
      if (!this.editingTemplate && !this.isCreatingTemplate) {
        this.loadTemplates();
      }
    }, Constants.PAGE_KEYS.EMAIL_SETTINGS);
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
    this.settingsSub?.unsubscribe();
    this.setBodyScrollLocked(false);
  }

  @HostListener('document:keydown.escape')
  onEscapePressed(): void {
    if (this.selectedLogModal) {
      this.closeLogMailModal();
    } else if (this.modalPreviewTemplate) {
      this.closePreviewModal();
    }
  }

  private setBodyScrollLocked(locked: boolean): void {
    if (typeof document !== 'undefined' && document.body) {
      document.body.style.overflow = locked ? 'hidden' : '';
    }
  }

  setTab(tab: 'config' | 'templates' | 'logs'): void {
    this.activeTab = tab;
    if (tab === 'logs') {
      this.loadLogs();
    } else if (tab === 'templates') {
      this.loadTemplates();
    } else {
      this.loadQuota();
      this.loadConfig();
    }
  }

  loadQuota(): void {
    this.emailAdminService.getQuota().subscribe({
      next: res => { this.quota = res; }
    });
  }

  loadConfig(): void {
    this.emailAdminService.getConfig().subscribe({
      next: res => { this.config = { ...res }; }
    });
  }

  saveConfig(): void {
    this.emailAdminService.updateConfig(this.config).subscribe({
      next: res => {
        this.config = { ...res };
        this.loadQuota();
      }
    });
  }

  sendTestEmail(): void {
    const email = this.testEmailAddress.trim();
    if (!email) {
      this.toastService.error('Please enter a recipient email address.');
      return;
    }
    this.emailAdminService.sendTestEmail(email).subscribe({
      next: () => {
        this.loadQuota();
        this.loadLogs();
      },
      error: () => {
        this.loadQuota();
        this.loadLogs();
      }
    });
  }

  loadTemplates(): void {
    this.emailAdminService.getTemplates().subscribe({
      next: list => { this.templates = list || []; }
    });
  }

  openNewTemplate(): void {
    this.isCreatingTemplate = true;
    this.editingTemplate = {
      templateCode: '',
      templateName: '',
      subject: '',
      htmlBody: '',
      description: '',
      placeholders: this.placeholderTokens.join(', '),
      isActive: true
    };
    this.updatePreview(this.editingTemplate);
  }

  openEditTemplate(tpl: EmailTemplate): void {
    this.isCreatingTemplate = false;
    this.editingTemplate = { ...tpl };
    this.updatePreview(this.editingTemplate);
  }

  openPreviewModal(tpl: EmailTemplate): void {
    this.modalPreviewTemplate = tpl;
    this.previewViewport = 'desktop';
    this.updatePreview(tpl);
    this.setBodyScrollLocked(true);
  }

  closePreviewModal(): void {
    this.modalPreviewTemplate = null;
    this.setBodyScrollLocked(!!this.selectedLogModal);
  }

  cancelEditTemplate(): void {
    this.editingTemplate = null;
    this.isCreatingTemplate = false;
    this.previewSrcDoc = '';
    this.previewSubject = '';
  }

  saveTemplate(): void {
    if (!this.editingTemplate) {
      return;
    }
    if (!this.editingTemplate.templateCode.trim() || !this.editingTemplate.subject.trim() || !this.editingTemplate.htmlBody.trim()) {
      this.toastService.error('Template code, subject, and HTML body are required.');
      return;
    }
    const req$ = (!this.isCreatingTemplate && this.editingTemplate.id)
      ? this.emailAdminService.updateTemplate(this.editingTemplate.id, this.editingTemplate)
      : this.emailAdminService.createTemplate(this.editingTemplate);

    req$.subscribe({
      next: () => {
        this.cancelEditTemplate();
        this.loadTemplates();
      }
    });
  }

  get hasCustomAppLogo(): boolean {
    return Boolean(this.appSettingsService.current.hasCustomLogo);
  }

  get effectiveLogoUrl(): string {
    if (this.hasCustomAppLogo) {
      return this.appSettingsService.getLogoUrl();
    }
    return this.config.logoUrl || Constants.SETTINGS.DEFAULT_LOGO_PATH;
  }

  get effectiveAppName(): string {
    return this.appSettingsService.current.appName || this.config.senderName || Constants.APP.NAME;
  }

  get effectiveOrgTitle(): string {
    return this.appSettingsService.current.organizationTitle || Constants.APP.SUBTITLE;
  }

  isSystemOtpTemplate(code?: string | null): boolean {
    const normalized = (code || '').toUpperCase();
    return normalized === 'LOGIN_OTP' || normalized === 'PASSWORD_RESET_OTP';
  }

  async deleteTemplate(tpl: EmailTemplate): Promise<void> {
    if (!tpl.id || this.isSystemOtpTemplate(tpl.templateCode)) {
      return;
    }
    const confirmed = await this.confirmDialog.confirm({
      title: Constants.CONFIRM_DIALOG.DELETE_TITLE,
      message: `Delete email template "${tpl.templateCode}"?`,
      confirmText: 'Delete',
      variant: 'danger'
    });
    if (confirmed) {
      this.emailAdminService.deleteTemplate(tpl.id).subscribe({
        next: () => this.loadTemplates()
      });
    }
  }

  renderSample(text: string): string {
    const sample = Constants.EMAIL_ADMIN.SAMPLE_PREVIEW_VARS;
    return (text || '')
      .replace(/\{\{APP_NAME\}\}/g, this.effectiveAppName)
      .replace(/\{\{ORG_TITLE\}\}/g, this.effectiveOrgTitle)
      .replace(/\{\{LOGO_URL\}\}/g, this.effectiveLogoUrl)
      .replace(/\{\{USERNAME\}\}/g, sample.USERNAME)
      .replace(/\{\{OTP_CODE\}\}/g, sample.OTP_CODE)
      .replace(/\{\{EXPIRY_MINUTES\}\}/g, sample.EXPIRY_MINUTES)
      .replace(/\{\{YEAR\}\}/g, String(new Date().getFullYear()));
  }

  updatePreview(tpl: EmailTemplate): void {
    this.previewSubject = this.renderSample(tpl.subject || tpl.templateCode);
    this.previewSrcDoc = this.renderSample(tpl.htmlBody || '');
  }

  insertPlaceholder(token: string, textarea?: HTMLTextAreaElement): void {
    if (!this.editingTemplate) {
      return;
    }
    const current = this.editingTemplate.htmlBody || '';
    if (textarea && typeof textarea.selectionStart === 'number') {
      const start = textarea.selectionStart;
      const end = textarea.selectionEnd ?? start;
      this.editingTemplate.htmlBody = current.slice(0, start) + token + current.slice(end);
      setTimeout(() => {
        textarea.focus();
        textarea.setSelectionRange(start + token.length, start + token.length);
      }, 0);
    } else {
      this.editingTemplate.htmlBody = `${current}${token}`;
    }
    this.updatePreview(this.editingTemplate);
  }

  get quotaPercent(): number {
    if (!this.quota || !this.quota.dailyLimit) {
      return 0;
    }
    return Math.min(100, Math.round((this.quota.sentToday / this.quota.dailyLimit) * 100));
  }

  get filteredLogs(): EmailLog[] {
    const q = this.logSearch.trim().toLowerCase();
    return this.logs.filter(log => {
      if (this.logStatusFilter !== 'ALL' && log.status !== this.logStatusFilter) {
        return false;
      }
      if (!q) {
        return true;
      }
      return (log.recipientEmail || '').toLowerCase().includes(q)
        || (log.templateCode || '').toLowerCase().includes(q)
        || (log.subject || '').toLowerCase().includes(q);
    });
  }

  loadLogs(): void {
    this.emailAdminService.getLogs(this.logLimit, this.logOffset).subscribe({
      next: res => {
        this.logs = res.data || [];
        this.totalLogs = res.total || 0;
      }
    });
  }

  get logCurrentPage(): number {
    return Math.floor(this.logOffset / this.logLimit) + 1;
  }

  get logTotalPages(): number {
    return Math.max(1, Math.ceil(this.totalLogs / this.logLimit));
  }

  get logShowingStart(): number {
    return this.totalLogs === 0 ? 0 : this.logOffset + 1;
  }

  get logShowingEnd(): number {
    return Math.min(this.logOffset + this.logLimit, this.totalLogs);
  }

  onLogLimitChange(newLimit: number): void {
    this.logLimit = Number(newLimit) || Constants.PAGINATION.DEFAULT_LIMIT;
    this.logOffset = 0;
    this.loadLogs();
  }

  openLogMailModal(log: EmailLog): void {
    this.selectedLogModal = log;
    this.logPreviewViewport = 'desktop';
    this.setBodyScrollLocked(true);
  }

  closeLogMailModal(): void {
    this.selectedLogModal = null;
    this.setBodyScrollLocked(!!this.modalPreviewTemplate);
  }

  prevLogsPage(): void {
    if (this.logOffset >= this.logLimit) {
      this.logOffset -= this.logLimit;
      this.loadLogs();
    }
  }

  nextLogsPage(): void {
    if (this.logOffset + this.logLimit < this.totalLogs) {
      this.logOffset += this.logLimit;
      this.loadLogs();
    }
  }
}
