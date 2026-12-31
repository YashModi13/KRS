import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { RealtimeService } from '../../services/realtime.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RaBillRateSettings } from '../../services/project.service';
import { RaBillService } from '../../services/ra-bill.service';
import { AppSettings, AppSettingsService } from '../../services/app-settings.service';
import { AiAssistantService, AiSettings } from '../../services/ai-assistant.service';
import { AuthService } from '../../services/auth.service';
import { NotificationSoundService } from '../../services/notification-sound.service';
import { ToastService } from '../../services/toast.service';
import { PermissionService } from '../../services/permission.service';
import { ConfirmDialogService } from '../../services/confirm-dialog.service';
import { LocalDateTimePipe } from '../../pipes/local-date-time.pipe';
import { RabFdrRulesSettingsComponent } from './rab-fdr-rules-settings.component';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-settings',
  standalone: true,
  imports: [CommonModule, FormsModule, LocalDateTimePipe, RabFdrRulesSettingsComponent],
  templateUrl: './settings.component.html',
  styleUrl: './settings.component.css'
})
export class SettingsComponent implements OnInit, OnDestroy {
  private readonly raBillService = inject(RaBillService);
  private readonly appSettingsService = inject(AppSettingsService);
  private readonly aiAssistantService = inject(AiAssistantService);
  private readonly authService = inject(AuthService);
  private readonly soundService = inject(NotificationSoundService);
  private readonly realtimeService = inject(RealtimeService);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly toastService = inject(ToastService);
  readonly permissionService = inject(PermissionService);

  private wsSub?: Subscription;
  readonly PAGE_KEY = Constants.PAGE_KEYS.SETTINGS;
  readonly ICONS = Constants.ICONS;
  readonly ACTION = Constants.ACTION_KEYS;
  readonly SETTINGS_CONST = Constants.SETTINGS;
  readonly fiscalYearOptions = Constants.SETTINGS.FISCAL_YEARS;
  readonly soundPresets = Constants.NOTIFICATION_POPUP.SOUND_PRESETS;
  readonly aiProviders = Constants.AI.PROVIDERS;
  readonly aiModelPresets = Constants.AI.MODEL_PRESETS;

  activeSection: 'all' | 'branding' | 'sound' | 'rates' | 'ai' = 'all';
  aiSettings: AiSettings = {
    enabled: true,
    assistantName: Constants.AI.DEFAULT_NAME,
    provider: 'BUILT_IN',
    modelName: 'live-db-engine',
    maxTokens: 1024,
    temperature: 0.2,
    fallbackToBuiltin: true,
    systemPrompt: ''
  };
  aiApiKeyInput = '';
  showAiApiKey = false;
  detectedAiProviderLabel = '';
  liveAiModels: string[] = [];
  isLoadingAiModels = false;
  isLoadingAiSettings = false;
  isSavingAiSettings = false;
  isTestingAi = false;
  aiTestMessage: string | null = null;
  aiTestSuccess = false;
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
    this.loadAiSettings();

    const T = Constants.WEBSOCKET.TOPICS;
    this.wsSub = this.realtimeService.onTopicsSilent([T.SETTINGS, T.APP_SETTINGS], () => {
      this.loadAppSettings();
      this.loadDefaultRates();
      this.loadAiSettings();
    }, this.PAGE_KEY);
  }

  get canManageAi(): boolean {
    return this.canEdit && this.authService.isSuperAdmin();
  }

  get activeAiModelPresets(): string[] {
    if (this.liveAiModels.length > 0) {
      return this.liveAiModels;
    }
    const key = this.aiSettings.provider === 'AUTO'
      ? (this.aiSettings.effectiveProvider || 'GROQ')
      : this.aiSettings.provider;
    return this.aiModelPresets[key] || ['llama-3.3-70b-versatile'];
  }

  onAiApiKeyInput(): void {
    const key = (this.aiApiKeyInput || '').trim();
    if (!key) {
      this.detectedAiProviderLabel = '';
      return;
    }
    if (key.startsWith('gsk_')) this.detectedAiProviderLabel = 'Groq';
    else if (key.startsWith('AIza')) this.detectedAiProviderLabel = 'Google Gemini';
    else if (key.startsWith('sk-or-')) this.detectedAiProviderLabel = 'OpenRouter';
    else if (key.startsWith('sk-ant-')) this.detectedAiProviderLabel = 'Anthropic Claude';
    else if (key.startsWith('xai-')) this.detectedAiProviderLabel = 'xAI Grok';
    else if (key.startsWith('sk-')) this.detectedAiProviderLabel = 'OpenAI';
    else this.detectedAiProviderLabel = 'Custom OpenAI-Compatible';
  }

  selectAiProvider(providerValue: string): void {
    if (!this.canManageAi) {
      return;
    }
    this.aiSettings.provider = providerValue;
    const match = this.aiProviders.find(p => p.value === providerValue);
    if (match && match.model) {
      this.aiSettings.modelName = match.model;
    }
    this.liveAiModels = [];
    this.aiTestMessage = null;
  }

  private buildAiOverridePayload(): Partial<AiSettings> {
    const payload: Partial<AiSettings> = {
      provider: this.aiSettings.provider,
      modelName: this.aiSettings.modelName,
      customBaseUrl: this.aiSettings.customBaseUrl || ''
    };
    if (this.aiApiKeyInput.trim()) {
      payload.apiKey = this.aiApiKeyInput.trim();
    }
    return payload;
  }

  fetchLiveAiModels(): void {
    if (!this.canManageAi || this.isLoadingAiModels) {
      return;
    }
    this.isLoadingAiModels = true;
    this.aiAssistantService.listModels(this.buildAiOverridePayload()).subscribe({
      next: res => {
        this.isLoadingAiModels = false;
        this.liveAiModels = res.models || [];
        if (res.defaultModel && (!this.aiSettings.modelName || this.aiSettings.modelName === 'live-db-engine')) {
          this.aiSettings.modelName = res.defaultModel;
        }
        this.toastService.success(`Loaded ${this.liveAiModels.length} live model(s) from ${res.provider}!`);
      },
      error: () => {
        this.isLoadingAiModels = false;
      }
    });
  }

  loadAiSettings(): void {
    this.isLoadingAiSettings = true;
    this.aiAssistantService.getSettings().subscribe({
      next: res => {
        this.aiSettings = { ...res };
        this.isLoadingAiSettings = false;
      },
      error: () => {
        this.isLoadingAiSettings = false;
      }
    });
  }

  saveAiSettings(clearKey = false): void {
    if (!this.canManageAi || this.isSavingAiSettings) {
      return;
    }
    this.isSavingAiSettings = true;
    this.aiTestMessage = null;
    const payload: Partial<AiSettings> = {
      enabled: this.aiSettings.enabled,
      assistantName: this.aiSettings.assistantName,
      provider: this.aiSettings.provider,
      modelName: this.aiSettings.modelName,
      customBaseUrl: this.aiSettings.customBaseUrl || '',
      maxTokens: Number(this.aiSettings.maxTokens) || 1024,
      temperature: Number(this.aiSettings.temperature ?? 0.2),
      fallbackToBuiltin: this.aiSettings.fallbackToBuiltin,
      systemPrompt: this.aiSettings.systemPrompt,
      clearApiKey: clearKey
    };
    if (!clearKey && this.aiApiKeyInput.trim()) {
      payload.apiKey = this.aiApiKeyInput.trim();
    }
    this.aiAssistantService.updateSettings(payload).subscribe({
      next: res => {
        if (res?.settings) {
          this.aiSettings = { ...res.settings };
        }
        this.aiApiKeyInput = '';
        this.detectedAiProviderLabel = '';
        this.isSavingAiSettings = false;
      },
      error: () => {
        this.isSavingAiSettings = false;
      }
    });
  }

  testAiConnection(): void {
    if (!this.canManageAi || this.isTestingAi) {
      return;
    }
    this.isTestingAi = true;
    this.aiTestMessage = null;
    this.aiAssistantService.testConnection(this.buildAiOverridePayload()).subscribe({
      next: res => {
        this.isTestingAi = false;
        this.aiTestSuccess = !!res.success;
        this.aiTestMessage = `${res.message} (${res.provider} · ${res.model} · ${res.latencyMs}ms)`;
        this.toastService.success(res.message);
      },
      error: err => {
        this.isTestingAi = false;
        this.aiTestSuccess = false;
        this.aiTestMessage = err?.error?.message || 'AI connection test failed.';
      }
    });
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
