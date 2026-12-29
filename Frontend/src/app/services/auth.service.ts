import { Injectable, inject } from '@angular/core';
import { Observable, BehaviorSubject } from 'rxjs';
import { KrsService } from './krs.service';
import { ThemeService } from './theme.service';
import { RestUrl } from '../utils/rest-url';
import { Constants } from '../utils/constant';

@Injectable({
  providedIn: 'root'
})
export class AuthService {
  private readonly krsService = inject(KrsService);
  private readonly themeService = inject(ThemeService);
  private readonly authStateSubject = new BehaviorSubject<boolean>(this.isLoggedIn());
  public authState$ = this.authStateSubject.asObservable();

  login(credentials: any): Observable<any> {
    return this.krsService.post(RestUrl.AUTH.LOGIN, credentials, null);
  }

  verifyOtp(payload: { challengeToken: string; otp: string }): Observable<any> {
    return this.krsService.post(RestUrl.AUTH.VERIFY_OTP, payload, null);
  }

  resendOtp(challengeToken: string): Observable<any> {
    return this.krsService.post(RestUrl.AUTH.RESEND_OTP, { challengeToken }, null);
  }

  requestPasswordReset(identifier: string): Observable<any> {
    return this.krsService.post(RestUrl.AUTH.FORGOT_PASSWORD_REQUEST, { identifier }, null);
  }

  verifyPasswordResetOtp(challengeToken: string, otp: string): Observable<any> {
    return this.krsService.post(RestUrl.AUTH.FORGOT_PASSWORD_VERIFY_OTP, { challengeToken, otp }, null);
  }

  resendPasswordResetOtp(challengeToken: string): Observable<any> {
    return this.krsService.post(RestUrl.AUTH.FORGOT_PASSWORD_RESEND_OTP, { challengeToken }, null);
  }

  resetPassword(resetToken: string, newPassword: string): Observable<any> {
    return this.krsService.post(RestUrl.AUTH.FORGOT_PASSWORD_RESET, { resetToken, newPassword }, null);
  }

  isSuperAdmin(): boolean {
    const decoded = this.getDecodedToken();
    if (!decoded?.role) {
      return false;
    }
    const normalized = String(decoded.role).replace(/^ROLE_/, '').toUpperCase();
    return normalized === Constants.AUTH.SUPER_ADMIN_ROLE;
  }

  saveToken(token: string, rememberMe = true) {
    const key = Constants.AUTH.TOKEN_KEY;
    localStorage.removeItem(key);
    sessionStorage.removeItem(key);
    if (rememberMe) {
      localStorage.setItem(key, token);
      localStorage.setItem(Constants.AUTH.REMEMBER_ME_KEY, 'true');
    } else {
      sessionStorage.setItem(key, token);
      localStorage.setItem(Constants.AUTH.REMEMBER_ME_KEY, 'false');
    }
    this.authStateSubject.next(true);
  }

  saveRememberedUsername(username: string, rememberMe: boolean) {
    if (rememberMe && username.trim()) {
      localStorage.setItem(Constants.AUTH.REMEMBERED_USERNAME_KEY, username.trim());
    } else {
      localStorage.removeItem(Constants.AUTH.REMEMBERED_USERNAME_KEY);
    }
  }

  getRememberedUsername(): string {
    return localStorage.getItem(Constants.AUTH.REMEMBERED_USERNAME_KEY) || '';
  }

  isRememberMeEnabled(): boolean {
    const stored = localStorage.getItem(Constants.AUTH.REMEMBER_ME_KEY);
    return stored === null ? true : stored === 'true';
  }

  getToken(): string | null {
    const key = Constants.AUTH.TOKEN_KEY;
    return sessionStorage.getItem(key) || localStorage.getItem(key);
  }

  isLoggedIn(): boolean {
    const token = this.getToken();
    if (!token) {
      return false;
    }
    const decoded = this.getDecodedToken();
    if (!decoded) {
      return false;
    }
    if (decoded.exp && typeof decoded.exp === 'number') {
      return decoded.exp * 1000 > Date.now();
    }
    return true;
  }

  getDecodedToken(): any {
    const token = this.getToken();
    if (token) {
      try {
        const parts = token.split('.');
        if (parts.length < 2) {
          return null;
        }
        const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
        const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
        return JSON.parse(atob(padded));
      } catch (e) {
        // Invalid or malformed JWT payload
        return null;
      }
    }
    return null;
  }

  getUsername(): string {
    const decoded = this.getDecodedToken();
    return decoded ? decoded.sub : '';
  }

  getRole(): string {
    const decoded = this.getDecodedToken();
    if (!decoded?.role) return 'User';
    let roleStr = decoded.role.replace('ROLE_', '');
    return roleStr.charAt(0).toUpperCase() + roleStr.slice(1).toLowerCase().replace('_', ' ');
  }

  logout() {
    // Clear auth tokens only so per-user theme, sound mute, and remembered username preferences are preserved
    localStorage.removeItem(Constants.AUTH.TOKEN_KEY);
    sessionStorage.removeItem(Constants.AUTH.TOKEN_KEY);
    sessionStorage.clear();
    
    // Clear all Cookies
    const cookies = document.cookie.split("; ");
    for (let c = 0; c < cookies.length; c++) {
      const d = window.location.hostname.split(".");
      while (d.length > 0) {
        const cookieBase = encodeURIComponent(cookies[c].split(";")[0].split("=")[0]) + 
          '=; expires=Thu, 01-Jan-1970 00:00:01 GMT; domain=' + d.join('.') + ' ;path=';
        const p = location.pathname.split('/');
        document.cookie = cookieBase + '/';
        while (p.length > 0) {
          document.cookie = cookieBase + p.join('/');
          p.pop();
        }
        d.shift();
      }
    }
    this.themeService.resetToDefaultTheme();
    this.authStateSubject.next(false);
  }
}
