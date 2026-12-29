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

  isSuperAdmin(): boolean {
    const decoded = this.getDecodedToken();
    if (!decoded?.role) {
      return false;
    }
    const normalized = String(decoded.role).replace(/^ROLE_/, '').toUpperCase();
    return normalized === Constants.AUTH.SUPER_ADMIN_ROLE;
  }

  saveToken(token: string) {
    localStorage.setItem('auth-token', token);
    this.authStateSubject.next(true);
  }

  getToken(): string | null {
    return localStorage.getItem('auth-token');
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
    // Clear auth token only so per-user theme and sound mute preferences are preserved
    localStorage.removeItem('auth-token');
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
