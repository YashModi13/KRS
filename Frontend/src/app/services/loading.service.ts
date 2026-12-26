import { Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import { Constants } from '../utils/constant';

@Injectable({
  providedIn: 'root'
})
export class LoadingService {
  private activeRequests = 0;
  private showTimer: ReturnType<typeof setTimeout> | null = null;
  private readonly loadingSubject = new BehaviorSubject<boolean>(false);

  readonly isLoading$ = this.loadingSubject.asObservable();

  shouldSkip(url: string): boolean {
    if (!url) {
      return false;
    }
    return Constants.LOADING.EXCLUDED_URL_PATTERNS.some(pattern => url.includes(pattern));
  }

  show(): void {
    this.activeRequests++;
    if (this.activeRequests === 1 && !this.loadingSubject.value && !this.showTimer) {
      this.showTimer = setTimeout(() => {
        this.showTimer = null;
        if (this.activeRequests > 0) {
          this.loadingSubject.next(true);
        }
      }, Constants.LOADING.SHOW_DELAY_MS);
    }
  }

  hide(): void {
    if (this.activeRequests > 0) {
      this.activeRequests--;
    }
    if (this.activeRequests === 0) {
      if (this.showTimer) {
        clearTimeout(this.showTimer);
        this.showTimer = null;
      }
      if (this.loadingSubject.value) {
        this.loadingSubject.next(false);
      }
    }
  }
}
