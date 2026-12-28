import { Injectable, inject } from '@angular/core';
import { HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';

export interface EmailConfig {
  id?: number;
  brevoEnabled: boolean;
  brevoApiUrl: string;
  senderName: string;
  senderEmail: string;
  dailyLimit: number;
  otpExpiryMinutes: number;
  otpMaxAttempts: number;
  resendCooldownSeconds: number;
  logoUrl: string;
  updatedAt?: string;
}

export interface EmailQuotaSummary {
  sentToday: number;
  failedToday: number;
  limitReachedToday: number;
  dailyLimit: number;
  remainingToday: number;
  brevoEnabled: boolean;
  apiKeyConfigured: boolean;
  apiKeyMasked: string;
  date: string;
}

export interface EmailTemplate {
  id?: number;
  templateCode: string;
  templateName: string;
  subject: string;
  htmlBody: string;
  description?: string;
  placeholders?: string;
  isActive: boolean;
  createdAt?: string;
  updatedAt?: string;
}

export interface EmailLog {
  id: number;
  templateCode?: string;
  recipientEmail: string;
  subject?: string;
  bodyHtml?: string | null;
  status: 'SENT' | 'FAILED' | 'LIMIT_REACHED';
  errorMessage?: string;
  providerMessageId?: string;
  sentDate: string;
  triggeredBy?: string;
  createdAt: string;
}

export interface EmailLogsResponse {
  data: EmailLog[];
  total: number;
}

@Injectable({ providedIn: 'root' })
export class EmailAdminService {
  private readonly krsService = inject(KrsService);

  getConfig(): Observable<EmailConfig> {
    return this.krsService.get<EmailConfig>(RestUrl.EMAIL_ADMIN.CONFIG);
  }

  updateConfig(config: EmailConfig): Observable<EmailConfig> {
    return this.krsService.put<EmailConfig>(RestUrl.EMAIL_ADMIN.CONFIG, config, 'Email configuration saved!');
  }

  getQuota(): Observable<EmailQuotaSummary> {
    return this.krsService.get<EmailQuotaSummary>(RestUrl.EMAIL_ADMIN.QUOTA);
  }

  sendTestEmail(email: string): Observable<{ message: string }> {
    return this.krsService.post<{ message: string }>(RestUrl.EMAIL_ADMIN.TEST, { email }, 'Test email sent!');
  }

  getTemplates(): Observable<EmailTemplate[]> {
    return this.krsService.get<EmailTemplate[]>(RestUrl.EMAIL_ADMIN.TEMPLATES);
  }

  createTemplate(template: EmailTemplate): Observable<EmailTemplate> {
    return this.krsService.post<EmailTemplate>(RestUrl.EMAIL_ADMIN.TEMPLATES, template, 'Email template created!');
  }

  updateTemplate(id: number, template: EmailTemplate): Observable<EmailTemplate> {
    return this.krsService.put<EmailTemplate>(RestUrl.EMAIL_ADMIN.TEMPLATE_DETAIL(id), template, 'Email template updated!');
  }

  deleteTemplate(id: number): Observable<{ success: boolean }> {
    return this.krsService.delete<{ success: boolean }>(RestUrl.EMAIL_ADMIN.TEMPLATE_DETAIL(id), 'Email template deleted!');
  }

  getLogs(limit: number = 20, offset: number = 0): Observable<EmailLogsResponse> {
    const params = new HttpParams()
      .set('limit', String(limit))
      .set('offset', String(offset));
    return this.krsService.get<EmailLogsResponse>(RestUrl.EMAIL_ADMIN.LOGS, params);
  }
}
