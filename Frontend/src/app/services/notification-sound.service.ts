import { Injectable } from '@angular/core';
import { Constants } from '../utils/constant';

@Injectable({
  providedIn: 'root'
})
export class NotificationSoundService {
  private audioCtx: AudioContext | null = null;
  private isMuted = !Constants.NOTIFICATION_POPUP.SOUND_ENABLED_DEFAULT;
  private activeStorageKey: string | null = null;
  private unlocked = false;

  get muted(): boolean {
    return this.isMuted;
  }

  initForUser(username: string): void {
    const clean = (username || '').trim();
    this.activeStorageKey = clean ? `${Constants.NOTIFICATION_POPUP.SOUND_STORAGE_KEY_PREFIX}${clean}` : null;
    if (this.activeStorageKey) {
      const saved = localStorage.getItem(this.activeStorageKey);
      this.isMuted = saved === 'off';
    } else {
      this.isMuted = !Constants.NOTIFICATION_POPUP.SOUND_ENABLED_DEFAULT;
    }
    this.registerUnlockListeners();
  }

  toggleMute(): boolean {
    this.isMuted = !this.isMuted;
    if (this.activeStorageKey) {
      localStorage.setItem(this.activeStorageKey, this.isMuted ? 'off' : 'on');
    }
    if (!this.isMuted) {
      this.unlockAudio();
      this.playChime('NORMAL');
    }
    return this.isMuted;
  }

  playChime(priority?: string): void {
    if (this.isMuted) {
      return;
    }
    const ctx = this.ensureContext();
    if (!ctx) {
      return;
    }
    try {
      if (ctx.state === 'suspended') {
        ctx.resume().catch(() => {
          // Browser may require a prior user gesture before audio playback
        });
      }
      const now = ctx.currentTime;
      const isUrgent = (priority || '').toUpperCase() === 'HIGH' || (priority || '').toUpperCase() === 'URGENT';
      if (isUrgent) {
        this.playTone(ctx, 880, now, 0.14, 0.16);
        this.playTone(ctx, 698.46, now + 0.15, 0.14, 0.14);
        this.playTone(ctx, 880, now + 0.30, 0.22, 0.15);
      } else {
        this.playTone(ctx, 587.33, now, 0.16, 0.12);
        this.playTone(ctx, 880, now + 0.13, 0.28, 0.11);
      }
    } catch {
      // Ignore Web Audio errors on restricted devices
    }
  }

  private playTone(ctx: AudioContext, freq: number, startTime: number, duration: number, volume: number): void {
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(freq, startTime);

    gain.gain.setValueAtTime(0.0001, startTime);
    gain.gain.exponentialRampToValueAtTime(volume, startTime + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, startTime + duration);

    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(startTime);
    osc.stop(startTime + duration + 0.02);
  }

  private ensureContext(): AudioContext | null {
    if (typeof window === 'undefined') {
      return null;
    }
    if (!this.audioCtx) {
      const AudioCtxCtor = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
      if (!AudioCtxCtor) {
        return null;
      }
      this.audioCtx = new AudioCtxCtor();
    }
    return this.audioCtx;
  }

  private registerUnlockListeners(): void {
    if (this.unlocked || typeof window === 'undefined') {
      return;
    }
    const unlock = () => {
      this.unlockAudio();
      window.removeEventListener('click', unlock);
      window.removeEventListener('keydown', unlock);
      window.removeEventListener('touchstart', unlock);
    };
    window.addEventListener('click', unlock, { once: true, passive: true });
    window.addEventListener('keydown', unlock, { once: true, passive: true });
    window.addEventListener('touchstart', unlock, { once: true, passive: true });
  }

  private unlockAudio(): void {
    const ctx = this.ensureContext();
    if (!ctx) {
      return;
    }
    if (ctx.state === 'suspended') {
      ctx.resume().then(() => {
        this.unlocked = true;
      }).catch(() => {
        // Retry on next interaction
      });
    } else {
      this.unlocked = true;
    }
  }
}
