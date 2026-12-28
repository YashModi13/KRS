import { Injectable, inject } from '@angular/core';
import { BehaviorSubject, Observable } from 'rxjs';
import { tap } from 'rxjs/operators';
import { KrsService } from './krs.service';
import { RestUrl } from '../utils/rest-url';
import { Constants } from '../utils/constant';

export interface AppSettings {
  appName: string;
  organizationTitle: string;
  defaultFiscalYear: string;
  loginTagline: string;
  loginFooter: string;
  notificationSound: string;
  hasCustomLogo: boolean;
  updatedBy?: string | null;
  updatedAt?: string | null;
  serverTimeZone?: string | null;
  serverUtcOffset?: string | null;
}

@Injectable({
  providedIn: 'root'
})
export class AppSettingsService {
  private readonly krsService = inject(KrsService);

  private readonly defaultSettings: AppSettings = {
    appName: Constants.APP.NAME,
    organizationTitle: Constants.APP.SUBTITLE,
    defaultFiscalYear: Constants.SETTINGS.DEFAULT_FISCAL_YEAR,
    loginTagline: Constants.SETTINGS.DEFAULT_LOGIN_TAGLINE,
    loginFooter: Constants.SETTINGS.DEFAULT_LOGIN_FOOTER,
    notificationSound: Constants.NOTIFICATION_POPUP.DEFAULT_SOUND_PRESET,
    hasCustomLogo: false
  };

  private readonly settingsSubject = new BehaviorSubject<AppSettings>({ ...this.defaultSettings });
  readonly settings$ = this.settingsSubject.asObservable();

  get current(): AppSettings {
    return this.settingsSubject.value;
  }

  getLogoUrl(settings?: AppSettings | null): string {
    const s = settings ?? this.current;
    if (s.hasCustomLogo) {
      const version = s.updatedAt ? encodeURIComponent(String(s.updatedAt)) : '1';
      return `${RestUrl.API_BASE_URL}${RestUrl.APP_SETTINGS.PUBLIC_LOGO}?v=${version}`;
    }
    return Constants.SETTINGS.DEFAULT_LOGO_PATH;
  }

  loadPublicSettings(): Observable<AppSettings> {
    return this.krsService.get<AppSettings>(RestUrl.APP_SETTINGS.PUBLIC).pipe(
      tap(res => this.applySettings(res))
    );
  }

  loadSettings(): Observable<AppSettings> {
    return this.krsService.get<AppSettings>(RestUrl.APP_SETTINGS.BASE).pipe(
      tap(res => this.applySettings(res))
    );
  }

  updateSettings(payload: Partial<AppSettings>): Observable<{ settings: AppSettings; message: string }> {
    return this.krsService.put<{ settings: AppSettings; message: string }>(
      RestUrl.APP_SETTINGS.BASE,
      payload,
      Constants.SETTINGS.SAVED_MSG
    ).pipe(
      tap(res => {
        if (res?.settings) {
          this.applySettings(res.settings);
        }
      })
    );
  }

  uploadLogo(file: File): Observable<{ settings: AppSettings; message: string }> {
    const formData = new FormData();
    formData.append('file', file);
    return this.krsService.post<{ settings: AppSettings; message: string }>(
      RestUrl.APP_SETTINGS.LOGO,
      formData,
      Constants.SETTINGS.LOGO_UPLOADED_MSG
    ).pipe(
      tap(res => {
        if (res?.settings) {
          this.applySettings(res.settings);
        }
      })
    );
  }

  resetLogo(): Observable<{ settings: AppSettings; message: string }> {
    return this.krsService.delete<{ settings: AppSettings; message: string }>(
      RestUrl.APP_SETTINGS.LOGO,
      Constants.SETTINGS.LOGO_RESET_MSG
    ).pipe(
      tap(res => {
        if (res?.settings) {
          this.applySettings(res.settings);
        }
      })
    );
  }

  private applySettings(incoming?: Partial<AppSettings> | null): void {
    if (!incoming) {
      return;
    }
    const merged: AppSettings = {
      appName: incoming.appName?.trim() || Constants.APP.NAME,
      organizationTitle: incoming.organizationTitle?.trim() || Constants.APP.SUBTITLE,
      defaultFiscalYear: incoming.defaultFiscalYear?.trim() || Constants.SETTINGS.DEFAULT_FISCAL_YEAR,
      loginTagline: incoming.loginTagline?.trim() || Constants.SETTINGS.DEFAULT_LOGIN_TAGLINE,
      loginFooter: incoming.loginFooter?.trim() || Constants.SETTINGS.DEFAULT_LOGIN_FOOTER,
      notificationSound: incoming.notificationSound?.trim() || Constants.NOTIFICATION_POPUP.DEFAULT_SOUND_PRESET,
      hasCustomLogo: Boolean(incoming.hasCustomLogo),
      updatedBy: incoming.updatedBy ?? null,
      updatedAt: incoming.updatedAt ?? null,
      serverTimeZone: incoming.serverTimeZone ?? this.current.serverTimeZone ?? null,
      serverUtcOffset: incoming.serverUtcOffset ?? this.current.serverUtcOffset ?? null
    };
    this.settingsSubject.next(merged);
    if (typeof document !== 'undefined') {
      document.title = `${merged.appName} — ${merged.organizationTitle}`;
    }
  }
}
