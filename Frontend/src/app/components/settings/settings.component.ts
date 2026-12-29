import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RaBillRateSettings } from '../../services/project.service';
import { RaBillService } from '../../services/ra-bill.service';
import { AppSettings, AppSettingsService } from '../../services/app-settings.service';
import { NotificationSoundService } from '../../services/notification-sound.service';
import { ToastService } from '../../services/toast.service';
import { PermissionService } from '../../services/permission.service';
import { ConfirmDialogService } from '../../services/confirm-dialog.service';
import { LocalDateTimePipe } from '../../pipes/local-date-time.pipe';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-settings',
  standalone: true,
  imports: [CommonModule, FormsModule, LocalDateTimePipe],
  templateUrl: './settings.component.html',
  styleUrl: './settings.component.css'
})
export class SettingsComponent implements OnInit, OnDestroy {
  private readonly raBillService = inject(RaBillService);
  private readonly appSettingsService = inject(AppSettingsService);
  private readonly soundService = inject(NotificationSoundService);
  private readonly realtimeService = inject(RealtimeService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly toastService = inject(ToastService);
  readonly permissionService = inject(PermissionService);

  private wsSub?: Subscription;
  readonly PAGE_KEY = Constants.PAGE_KEYS.SETTINGS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly SETTINGS_CONST = Constants.SETTINGS;
  readonly fiscalYearOptions = Constants.SETTINGS.FISCAL_YEARS;
  readonly soundPresets = Constants.NOTIFICATION_POPUP.SOUND_PRESETS;

  activeSection: 'all' | 'branding' | 'sound' | 'rates' = 'all';
  appSettings: AppSettings = { ...this.appSettingsService.current };
  isLoadingAppSettings = false;
  isSavingAppSettings = false;
  isUploadingLogo = false;
  logoLoadFallback = false;

  rates: RaBillRateSettings = {
    cgstRate: 9,
    sgstRate: 9,
    rmRate: 5,
    tdsRate: 2,
    labourCessRate: 1,
    cgstTdsRate: 1,
    sgstTdsRate: 1
  };
  isLoadingRates = false;
  isSavingRates = false;

  ngOnInit(): void {
    this.loadAppSettings();
    this.loadDefaultRates();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.SETTINGS, T.APP_SETTINGS], () => {
      this.loadAppSettings();
      this.loadDefaultRates();
    }, this.PAGE_KEY);
  }

  ngOnDestroy(): void {
    this.wsSub?.unsubscribe();
  }

  get canEdit(): boolean {
    return this.permissionService.can(this.PAGE_KEY, this.ACTION.EDIT);
  }

  get logoPreviewUrl(): string {
    if (this.logoLoadFallback) {
      return Constants.SETTINGS.DEFAULT_LOGO_PATH;
    }
    return this.appSettingsService.getLogoUrl(this.appSettings);
  }

  onLogoError(): void {
    this.logoLoadFallback = true;
  }

  selectSoundPreset(presetKey: string): void {
    this.soundService.previewSound(presetKey);
    if (!this.canEdit) {
      return;
    }
    this.appSettings.notificationSound = presetKey;
  }

  loadAppSettings(): void {
    this.isLoadingAppSettings = true;
    this.appSettingsService.loadSettings().subscribe({
      next: (res) => {
        this.appSettings = { ...res };
        this.logoLoadFallback = false;
        this.isLoadingAppSettings = false;
      },
      error: () => {
        this.isLoadingAppSettings = false;
      }
    });
  }

  saveAppSettings(): void {
    if (!this.canEdit || this.isSavingAppSettings) {
      return;
    }
    if (!this.appSettings.appName?.trim()) {
      this.toastService.error(this.SETTINGS_CONST.NAME_REQUIRED_MSG);
      return;
    }
    if (!this.appSettings.organizationTitle?.trim()) {
      this.toastService.error(this.SETTINGS_CONST.ORG_REQUIRED_MSG);
      return;
    }
    this.isSavingAppSettings = true;
    this.appSettingsService.updateSettings(this.appSettings).subscribe({
      next: (res) => {
        if (res?.settings) {
          this.appSettings = { ...res.settings };
        }
        this.isSavingAppSettings = false;
      },
      error: () => {
        this.isSavingAppSettings = false;
      }
    });
  }

  onLogoFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file || !this.canEdit || this.isUploadingLogo) {
      return;
    }
    if (!this.SETTINGS_CONST.LOGO_ALLOWED_TYPES.includes(file.type.toLowerCase())) {
      this.toastService.error(this.SETTINGS_CONST.LOGO_INVALID_TYPE_MSG);
      return;
    }
    if (file.size > this.SETTINGS_CONST.LOGO_MAX_SIZE_BYTES) {
      this.toastService.error(this.SETTINGS_CONST.LOGO_TOO_LARGE_MSG);
      return;
    }
    this.isUploadingLogo = true;
    this.appSettingsService.uploadLogo(file).subscribe({
      next: (res) => {
        if (res?.settings) {
          this.appSettings = { ...res.settings };
          this.logoLoadFallback = false;
        }
        this.isUploadingLogo = false;
      },
      error: () => {
        this.isUploadingLogo = false;
      }
    });
  }

  async resetLogo(): Promise<void> {
    if (!this.canEdit || !this.appSettings.hasCustomLogo || this.isUploadingLogo) {
      return;
    }
    const confirmed = await this.confirmDialog.confirm({
      title: 'Reset Application Logo',
      message: this.SETTINGS_CONST.LOGO_RESET_CONFIRM_MSG,
      confirmText: 'Reset Logo',
      cancelText: 'Cancel',
      variant: 'danger'
    });
    if (!confirmed) {
      return;
    }
    this.isUploadingLogo = true;
    this.appSettingsService.resetLogo().subscribe({
      next: (res) => {
        if (res?.settings) {
          this.appSettings = { ...res.settings };
          this.logoLoadFallback = false;
        }
        this.isUploadingLogo = false;
      },
      error: () => {
        this.isUploadingLogo = false;
      }
    });
  }

  loadDefaultRates(): void {
    this.isLoadingRates = true;
    this.raBillService.getDefaultRates().subscribe({
      next: (res) => {
        if (res) {
          this.rates = {
            cgstRate: Number(res.cgstRate ?? 9),
            sgstRate: Number(res.sgstRate ?? 9),
            rmRate: Number(res.rmRate ?? 5),
            tdsRate: Number(res.tdsRate ?? 2),
            labourCessRate: Number(res.labourCessRate ?? 1),
            cgstTdsRate: Number(res.cgstTdsRate ?? 1),
            sgstTdsRate: Number(res.sgstTdsRate ?? 1)
          };
        }
        this.isLoadingRates = false;
      },
      error: () => {
        this.isLoadingRates = false;
      }
    });
  }

  get totalGstRate(): number {
    return (Number(this.rates.cgstRate) || 0) + (Number(this.rates.sgstRate) || 0);
  }

  get totalGstTdsRate(): number {
    return (Number(this.rates.cgstTdsRate) || 0) + (Number(this.rates.sgstTdsRate) || 0);
  }

  get totalStandardDeductionsRate(): number {
    return (Number(this.rates.rmRate) || 0)
      + (Number(this.rates.tdsRate) || 0)
      + (Number(this.rates.labourCessRate) || 0)
      + this.totalGstTdsRate;
  }

  get activeSoundLabel(): string {
    const match = this.soundPresets.find(p => p.value === this.appSettings.notificationSound);
    return match ? match.label : 'Classic Chime';
  }

  saveDefaultRates(): void {
    if (!this.canEdit || this.isSavingRates) {
      return;
    }
    this.isSavingRates = true;
    this.raBillService.updateDefaultRates(this.rates).subscribe({
      next: (saved) => {
        this.rates = { ...saved };
        this.isSavingRates = false;
      },
      error: () => {
        this.isSavingRates = false;
        this.toastService.error('Failed to update default RA Bill rates');
      }
    });
  }

  resetStandardRates(): void {
    if (!this.canEdit) {
      return;
    }
    this.rates = {
      cgstRate: 9,
      sgstRate: 9,
      rmRate: 5,
      tdsRate: 2,
      labourCessRate: 1,
      cgstTdsRate: 1,
      sgstTdsRate: 1
    };
  }
}
