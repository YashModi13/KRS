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

type ForgotStep = 'none' | 'request' | 'verify' | 'reset' | 'success';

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
  rememberMe = true;
  isLoading = false;
  loginError: string | null = null;
  loginSuccess = false;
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

  // Forgot Password state machine
  forgotStep: ForgotStep = 'none';
  forgotIdentifier = '';
  resetToken = '';
  resetUsername = '';
  newPassword = '';
  confirmNewPassword = '';
  showNewPassword = false;
  showConfirmNewPassword = false;
  forgotSuccessMsg = '';

  appName = Constants.APP.NAME;
  organizationTitle = Constants.APP.SUBTITLE;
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
    this.rememberMe = this.authService.isRememberMeEnabled();
    if (this.rememberMe) {
      const remembered = this.authService.getRememberedUsername();
      if (remembered) {
        this.username = remembered;
      }
    }

    this.settingsSub = this.appSettingsService.settings$.subscribe(cfg => {
      this.appName = cfg.appName;
      this.organizationTitle = cfg.organizationTitle || Constants.APP.SUBTITLE;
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
    this.autofillInterval = setInterval(() => {
      this.checkAutofill();
      if (this.username && this.password && this.autofillInterval) {
        clearInterval(this.autofillInterval);
        this.autofillInterval = undefined;
      }
    }, 200);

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
    this.clearOtpTimer();
  }

  get isOtpView(): boolean {
    return this.isOtpStep || this.forgotStep === 'verify';
  }

  get headerTitle(): string {
    if (this.isOtpStep) return 'Verify Your Login';
    if (this.forgotStep === 'request') return 'Forgot Password';
    if (this.forgotStep === 'verify') return 'Verify Your Email';
    if (this.forgotStep === 'reset') return 'Set New Password';
    if (this.forgotStep === 'success') return 'Password Updated';
    return 'Sign In';
  }

  get hasMinLength(): boolean { return this.newPassword.length >= 8; }
  get hasUppercase(): boolean { return /[A-Z]/.test(this.newPassword); }
  get hasLowercase(): boolean { return /[a-z]/.test(this.newPassword); }
  get hasNumber(): boolean { return /[0-9]/.test(this.newPassword); }
  get hasSpecial(): boolean { return /[^A-Za-z0-9]/.test(this.newPassword); }
  get isNewPasswordStrong(): boolean {
    return this.hasMinLength && this.hasUppercase && this.hasLowercase && this.hasNumber && this.hasSpecial;
  }
  get passwordsMatch(): boolean {
    return this.newPassword.length > 0 && this.newPassword === this.confirmNewPassword;
  }

  onForgotPassword(): void {
    this.clearOtpTimer();
    this.isOtpStep = false;
    this.forgotStep = 'request';
    this.forgotIdentifier = (this.username || '').trim();
    this.resetToken = '';
    this.resetUsername = '';
    this.newPassword = '';
    this.confirmNewPassword = '';
    this.showNewPassword = false;
    this.showConfirmNewPassword = false;
    this.loginError = null;
    this.loginSuccess = false;
  }

  onRequestResetOtp(): void {
    const id = (this.forgotIdentifier || '').trim();
    if (!id) {
      this.loginError = Constants.AUTH.RESET_IDENTIFIER_REQUIRED_MSG;
      return;
    }
    this.isLoading = true;
    this.loginError = null;
    this.authService.requestPasswordReset(id).subscribe({
      next: data => {
        this.isLoading = false;
        this.enterForgotVerifyStep(data);
      },
      error: err => {
        this.isLoading = false;
        this.loginError = err.error?.message || 'Unable to send password reset code right now.';
      }
    });
  }

  private enterForgotVerifyStep(data: any): void {
    this.forgotStep = 'verify';
    this.otpChallengeToken = data.challengeToken;
    this.otpMaskedEmail = data.emailMasked || 'your registered email';
    this.otpExpiryMinutes = Math.max(1, Math.round((Number(data.expiresInSeconds) || 600) / 60));
    this.otpCode = '';
    this.otpDigits = ['', '', '', '', '', ''];
    this.startOtpCooldown(Number(data.resendCooldownSeconds) || 60);
    setTimeout(() => this.focusOtpBox(0), 60);
    if (data.message) {
      this.toastService.info(data.message);
    }
  }

  onVerifyResetOtp(): void {
    this.syncOtpCode();
    const code = (this.otpCode || '').replace(/\D/g, '').trim();
    if (code.length !== 6) {
      this.loginError = Constants.AUTH.OTP_REQUIRED_MSG;
      return;
    }
    this.isLoading = true;
    this.loginError = null;
    this.authService.verifyPasswordResetOtp(this.otpChallengeToken, code).subscribe({
      next: data => {
        this.isLoading = false;
        this.clearOtpTimer();
        this.resetToken = data.resetToken;
        this.resetUsername = data.username || this.forgotIdentifier;
        this.forgotStep = 'reset';
        this.newPassword = '';
        this.confirmNewPassword = '';
        if (data.message) {
          this.toastService.success(data.message);
        }
      },
      error: err => {
        this.isLoading = false;
        this.loginError = err.error?.message || 'Invalid verification code. Please try again.';
      }
    });
  }

  onResendResetOtp(): void {
    if (this.otpResendCooldown > 0 || !this.otpChallengeToken) {
      return;
    }
    this.isLoading = true;
    this.loginError = null;
    this.authService.resendPasswordResetOtp(this.otpChallengeToken).subscribe({
      next: data => {
        this.isLoading = false;
        this.enterForgotVerifyStep(data);
        this.toastService.success(Constants.AUTH.OTP_RESENT_MSG);
      },
      error: err => {
        this.isLoading = false;
        this.loginError = err.error?.message || 'Could not resend verification code.';
      }
    });
  }

  onSubmitNewPassword(): void {
    if (!this.isNewPasswordStrong) {
      this.loginError = Constants.AUTH.RESET_PASSWORD_WEAK_MSG;
      return;
    }
    if (!this.passwordsMatch) {
      this.loginError = Constants.AUTH.RESET_PASSWORD_MISMATCH_MSG;
      return;
    }
    this.isLoading = true;
    this.loginError = null;
    this.authService.resetPassword(this.resetToken, this.newPassword).subscribe({
      next: data => {
        this.isLoading = false;
        this.forgotStep = 'success';
        this.forgotSuccessMsg = data?.message || 'Password updated successfully! You can now sign in with your new password.';
        this.username = data?.username || this.resetUsername || this.forgotIdentifier;
        this.password = '';
        this.resetToken = '';
        this.toastService.success(this.forgotSuccessMsg);
      },
      error: err => {
        this.isLoading = false;
        this.loginError = err.error?.message || 'Failed to update password. Please try again.';
      }
    });
  }

  @HostListener('window:mousemove')
  @HostListener('window:keydown')
  @HostListener('window:click')
  onUserInteraction() {
    this.checkAutofill();
  }

  checkAutofill() {
    if (this.forgotStep !== 'none' || this.isOtpStep) {
      return;
    }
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
    if (this.forgotStep === 'verify') {
      this.onVerifyResetOtp();
      return;
    }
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
    if (this.forgotStep === 'verify') {
      this.onResendResetOtp();
      return;
    }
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
    this.forgotStep = 'none';
    this.otpChallengeToken = '';
    this.otpCode = '';
    this.otpDigits = ['', '', '', '', '', ''];
    this.otpMaskedEmail = '';
    this.resetToken = '';
    this.newPassword = '';
    this.confirmNewPassword = '';
    this.loginError = null;
    this.loginSuccess = false;
  }

  private enterOtpStep(data: any) {
    this.isOtpStep = true;
    this.forgotStep = 'none';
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
    this.authService.saveRememberedUsername(resolvedUsername, this.rememberMe);
    this.themeService.applyUserTheme(userTheme, resolvedUsername);
    this.authService.saveToken(data.token, this.rememberMe);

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
