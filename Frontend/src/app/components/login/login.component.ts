import { Component, ElementRef, QueryList, ViewChild, ViewChildren, OnInit, AfterViewInit, OnDestroy, HostListener } from '@angular/core';
import { Subscription } from 'rxjs';
import { AuthService } from '../../services/auth.service';
import { Router } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { CommonModule } from '@angular/common';

import { ToastService } from '../../services/toast.service';
import { ThemeService } from '../../services/theme.service';
import { PermissionService } from '../../services/permission.service';
import { AppSettingsService } from '../../services/app-settings.service';
import { Constants } from '../../utils/constant';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [FormsModule, CommonModule],
  templateUrl: './login.component.html',
  styleUrl: './login.component.css'
})
export class LoginComponent implements OnInit, AfterViewInit, OnDestroy {
  private settingsSub?: Subscription;
  private autofillInterval?: ReturnType<typeof setInterval>;
  private autofillTimeout?: ReturnType<typeof setTimeout>;
  username = '';
  password = '';
  isLoading = false;
  loginError: string | null = null;
  loginSuccess: boolean = false;
  showPassword = false;

  // 2FA OTP verification state
  isOtpStep = false;
  otpChallengeToken = '';
  otpCode = '';
  otpDigits: string[] = ['', '', '', '', '', ''];
  readonly otpIndices = [0, 1, 2, 3, 4, 5];
  otpMaskedEmail = '';
  otpResendCooldown = 0;
  otpExpiryMinutes = 10;
  private otpCooldownTimer: ReturnType<typeof setInterval> | null = null;

  appName = Constants.APP.NAME;
  loginTagline = Constants.SETTINGS.DEFAULT_LOGIN_TAGLINE;
  loginFooter = Constants.SETTINGS.DEFAULT_LOGIN_FOOTER;
  logoUrl = Constants.SETTINGS.DEFAULT_LOGO_PATH;

  @ViewChild('usernameInput') usernameInput!: ElementRef<HTMLInputElement>;
  @ViewChild('passwordInput') passwordInput!: ElementRef<HTMLInputElement>;
  @ViewChildren('otpInput') otpInputs!: QueryList<ElementRef<HTMLInputElement>>;

  constructor(
    private authService: AuthService,
    private themeService: ThemeService,
    private permissionService: PermissionService,
    private appSettingsService: AppSettingsService,
    private router: Router,
    private toastService: ToastService
  ) {}

  ngOnInit() {
    this.settingsSub = this.appSettingsService.settings$.subscribe(cfg => {
      this.appName = cfg.appName;
      this.loginTagline = cfg.loginTagline;
      this.loginFooter = cfg.loginFooter;
      this.logoUrl = this.appSettingsService.getLogoUrl(cfg);
    });
    if (this.authService.isLoggedIn()) {
      this.permissionService.ensureLoaded().subscribe({
        next: () => {
          const target = this.permissionService.getFirstAllowedRoute() || '/dashboard';
          this.router.navigate([target]);
        },
        error: () => {
          this.router.navigate(['/dashboard']);
        }
      });
    }
  }

  onLogoError(): void {
    this.logoUrl = Constants.SETTINGS.DEFAULT_LOGO_PATH;
  }

  ngAfterViewInit() {
    // Periodically check for browser autofill on page load
    this.autofillInterval = setInterval(() => {
      this.checkAutofill();
      if (this.username && this.password && this.autofillInterval) {
        clearInterval(this.autofillInterval);
        this.autofillInterval = undefined;
      }
    }, 200);

    // Stop interval after 3 seconds
    this.autofillTimeout = setTimeout(() => {
      if (this.autofillInterval) {
        clearInterval(this.autofillInterval);
        this.autofillInterval = undefined;
      }
    }, 3000);
  }

  ngOnDestroy(): void {
    this.settingsSub?.unsubscribe();
    if (this.autofillInterval) clearInterval(this.autofillInterval);
    if (this.autofillTimeout) clearTimeout(this.autofillTimeout);
    if (this.otpCooldownTimer) clearInterval(this.otpCooldownTimer);
  }

  onForgotPassword(): void {
    this.toastService.info('Please contact your Super Administrator to reset your password.');
  }

  @HostListener('window:mousemove')
  @HostListener('window:keydown')
  @HostListener('window:click')
  onUserInteraction() {
    this.checkAutofill();
  }

  checkAutofill() {
    if (this.usernameInput?.nativeElement?.value && this.username !== this.usernameInput.nativeElement.value) {
      this.username = this.usernameInput.nativeElement.value;
    }
    if (this.passwordInput?.nativeElement?.value && this.password !== this.passwordInput.nativeElement.value) {
      this.password = this.passwordInput.nativeElement.value;
    }
  }

  onInput() {
    this.checkAutofill();
  }

  togglePassword() {
    this.showPassword = !this.showPassword;
  }

  onSubmit() {
    this.checkAutofill();
    const u = (this.username || this.usernameInput?.nativeElement?.value || '').trim();
    const p = (this.password || this.passwordInput?.nativeElement?.value || '').trim();

    if (!u || !p) {
      this.loginError = 'Please enter both username/email and password.';
      return;
    }

    this.isLoading = true;
    this.loginError = null;
    this.loginSuccess = false;
    
    this.authService.login({ username: u, password: p }).subscribe({
      next: data => {
        this.isLoading = false;
        if (data?.requires2fa) {
          this.enterOtpStep(data);
          return;
        }
        this.completeLogin(data, u);
      },
      error: err => {
        this.isLoading = false;
        this.loginError = err.error?.message || 'Invalid username/email or password. Please try again.';
      }
    });
  }

  onOtpFocus(event: FocusEvent) {
    const input = event.target as HTMLInputElement;
    if (input) {
      input.select();
    }
  }

  onOtpDigitInput(index: number, event: Event) {
    const input = event.target as HTMLInputElement;
    const digits = (input.value || '').replace(/\D/g, '');
    if (digits.length > 2 || (digits.length === 2 && !this.otpDigits[index])) {
      this.fillOtpFromString(digits);
      return;
    }
    let single = digits;
    if (digits.length === 2) {
      single = digits[0] === this.otpDigits[index] ? digits[1] : digits[0];
    }
    this.otpDigits[index] = single;
    input.value = single;
    this.syncOtpCode();
    if (single && index < 5) {
      this.focusOtpBox(index + 1);
    }
  }

  onOtpKeydown(index: number, event: KeyboardEvent) {
    if (event.key === 'Backspace' && !this.otpDigits[index] && index > 0) {
      this.otpDigits[index - 1] = '';
      this.syncOtpCode();
      this.focusOtpBox(index - 1);
      event.preventDefault();
    } else if (event.key === 'ArrowLeft' && index > 0) {
      this.focusOtpBox(index - 1);
      event.preventDefault();
    } else if (event.key === 'ArrowRight' && index < 5) {
      this.focusOtpBox(index + 1);
      event.preventDefault();
    }
  }

  onOtpPaste(event: ClipboardEvent) {
    event.preventDefault();
    event.stopPropagation();
    const pasted = (event.clipboardData?.getData('text') || '').replace(/\D/g, '');
    if (pasted) {
      this.fillOtpFromString(pasted);
    }
  }

  private fillOtpFromString(rawDigits: string) {
    const clean = rawDigits.slice(0, 6);
    for (let i = 0; i < 6; i++) {
      this.otpDigits[i] = clean[i] || '';
      const el = this.otpInputs?.get(i)?.nativeElement;
      if (el) {
        el.value = this.otpDigits[i];
      }
    }
    this.syncOtpCode();
    const nextIdx = clean.length >= 6 ? 5 : Math.min(clean.length, 5);
    setTimeout(() => this.focusOtpBox(nextIdx), 0);
  }

  private focusOtpBox(index: number) {
    const el = this.otpInputs?.get(index)?.nativeElement;
    if (el) {
      el.focus();
      el.select();
    }
  }

  private syncOtpCode() {
    this.otpCode = this.otpDigits.join('');
    if (this.otpCode.length === 6) {
      this.loginError = null;
    }
  }

  trackByIndex(index: number): number {
    return index;
  }

  onVerifyOtp() {
    this.syncOtpCode();
    const code = (this.otpCode || '').replace(/\D/g, '').trim();
    if (code.length !== 6) {
      this.loginError = Constants.AUTH.OTP_REQUIRED_MSG;
      return;
    }
    this.isLoading = true;
    this.loginError = null;
    this.authService.verifyOtp({ challengeToken: this.otpChallengeToken, otp: code }).subscribe({
      next: data => {
        this.isLoading = false;
        this.clearOtpTimer();
        this.completeLogin(data, this.username);
      },
      error: err => {
        this.isLoading = false;
        this.loginError = err.error?.message || 'Invalid verification code. Please try again.';
      }
    });
  }

  onResendOtp() {
    if (this.otpResendCooldown > 0 || !this.otpChallengeToken) {
      return;
    }
    this.isLoading = true;
    this.loginError = null;
    this.authService.resendOtp(this.otpChallengeToken).subscribe({
      next: data => {
        this.isLoading = false;
        this.enterOtpStep(data);
        this.toastService.success(Constants.AUTH.OTP_RESENT_MSG);
      },
      error: err => {
        this.isLoading = false;
        this.loginError = err.error?.message || 'Could not resend verification code.';
      }
    });
  }

  backToCredentials() {
    this.clearOtpTimer();
    this.isOtpStep = false;
    this.otpChallengeToken = '';
    this.otpCode = '';
    this.otpDigits = ['', '', '', '', '', ''];
    this.otpMaskedEmail = '';
    this.loginError = null;
  }

  private enterOtpStep(data: any) {
    this.isOtpStep = true;
    this.otpChallengeToken = data.challengeToken;
    this.otpMaskedEmail = data.emailMasked || 'your registered email';
    this.otpExpiryMinutes = Math.max(1, Math.round((Number(data.expiresInSeconds) || 600) / 60));
    this.otpCode = '';
    this.otpDigits = ['', '', '', '', '', ''];
    this.startOtpCooldown(Number(data.resendCooldownSeconds) || 60);
    setTimeout(() => this.focusOtpBox(0), 60);
    if (data.message) {
      this.toastService.success(data.message);
    }
  }

  private startOtpCooldown(seconds: number) {
    this.clearOtpTimer();
    this.otpResendCooldown = seconds;
    this.otpCooldownTimer = setInterval(() => {
      if (this.otpResendCooldown > 0) {
        this.otpResendCooldown--;
      } else {
        this.clearOtpTimer();
      }
    }, 1000);
  }

  private clearOtpTimer() {
    if (this.otpCooldownTimer) {
      clearInterval(this.otpCooldownTimer);
      this.otpCooldownTimer = null;
    }
  }

  private completeLogin(data: any, fallbackUsername: string) {
    this.loginSuccess = true;
    const userTheme = data.theme || Constants.THEME.DEFAULT;
    const resolvedUsername = data.username || fallbackUsername;
    this.themeService.applyUserTheme(userTheme, resolvedUsername);
    this.authService.saveToken(data.token);

    const username = this.authService.getUsername();
    if (username && username !== resolvedUsername) {
      this.themeService.applyUserTheme(userTheme, username);
    }
    const role = this.authService.getRole();
    const msg = Constants.MESSAGES.SUCCESS.LOGIN_SUCCESS
      .replace('{{USERNAME}}', username)
      .replace('{{ROLE}}', role);

    this.toastService.success(msg);
    this.permissionService.loadMyPermissions(true).subscribe({
      next: () => {
        const target = this.permissionService.getFirstAllowedRoute() || '/dashboard';
        this.router.navigate([target]);
      },
      error: () => {
        this.router.navigate(['/dashboard']);
      }
    });
  }
}
