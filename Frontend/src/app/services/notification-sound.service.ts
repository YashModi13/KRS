import { Injectable, inject } from '@angular/core';
import { Constants } from '../utils/constant';
import { AppSettingsService } from './app-settings.service';

@Injectable({
  providedIn: 'root'
})
export class NotificationSoundService {
  private readonly appSettingsService = inject(AppSettingsService);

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

  previewSound(presetKey: string): void {
    this.unlockAudio();
    this.playPreset(presetKey, 'NORMAL', true);
  }

  playChime(priority?: string): void {
    if (this.isMuted) {
      return;
    }
    const activePreset = this.appSettingsService.current.notificationSound || Constants.NOTIFICATION_POPUP.DEFAULT_SOUND_PRESET;
    this.playPreset(activePreset, priority, false);
  }

  private playPreset(presetKey: string, priority?: string, ignoreMute = false): void {
    if (!ignoreMute && this.isMuted) {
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
      if (isUrgent && !ignoreMute) {
        this.playTone(ctx, 'sine', 880, now, 0.14, 0.16);
        this.playTone(ctx, 'sine', 698.46, now + 0.15, 0.14, 0.14);
        this.playTone(ctx, 'sine', 880, now + 0.30, 0.22, 0.15);
        return;
      }

      switch ((presetKey || '').toUpperCase()) {
        case 'SOFT_PING':
          this.playTone(ctx, 'sine', 1046.5, now, 0.36, 0.11);
          break;
        case 'BELL_RING':
          this.playTone(ctx, 'triangle', 1318.5, now, 0.14, 0.13);
          this.playTone(ctx, 'triangle', 1568, now + 0.11, 0.28, 0.11);
          break;
        case 'DIGITAL_POP':
          this.playTone(ctx, 'sine', 523.25, now, 0.08, 0.13);
          this.playTone(ctx, 'sine', 783.99, now + 0.07, 0.08, 0.13);
          this.playTone(ctx, 'sine', 1046.5, now + 0.14, 0.16, 0.12);
          break;
        case 'WARM_MARIMBA':
          this.playTone(ctx, 'triangle', 440, now, 0.14, 0.15);
          this.playTone(ctx, 'triangle', 554.37, now + 0.10, 0.14, 0.14);
          this.playTone(ctx, 'triangle', 659.25, now + 0.20, 0.26, 0.13);
          break;
        case 'GENTLE_DROP':
          this.playSweep(ctx, 920, 460, now, 0.20, 0.12);
          break;
        case 'GLASS_CHIME':
          this.playTone(ctx, 'sine', 1396.91, now, 0.26, 0.08);
          this.playTone(ctx, 'sine', 2093.0, now + 0.06, 0.34, 0.06);
          break;
        case 'BRIGHT_DING':
          this.playTone(ctx, 'triangle', 1760, now, 0.42, 0.11);
          this.playTone(ctx, 'sine', 3520, now, 0.20, 0.03);
          break;
        case 'SONAR_PULSE':
          this.playSweep(ctx, 420, 390, now, 0.42, 0.14);
          this.playTone(ctx, 'sine', 780, now + 0.05, 0.30, 0.04);
          break;
        case 'HAPPY_CHORD':
          this.playTone(ctx, 'sine', 523.25, now, 0.38, 0.09);
          this.playTone(ctx, 'sine', 659.25, now + 0.02, 0.38, 0.08);
          this.playTone(ctx, 'sine', 783.99, now + 0.04, 0.40, 0.08);
          break;
        case 'SOFT_KNOCK':
          this.playSweep(ctx, 260, 120, now, 0.07, 0.16);
          this.playSweep(ctx, 310, 140, now + 0.11, 0.07, 0.14);
          break;
        case 'EXECUTIVE_ALERT':
          this.playTone(ctx, 'triangle', 587.33, now, 0.11, 0.12);
          this.playTone(ctx, 'triangle', 739.99, now + 0.10, 0.11, 0.12);
          this.playTone(ctx, 'sine', 987.77, now + 0.20, 0.30, 0.12);
          break;
        case 'CLASSIC_CHIME':
        default:
          this.playTone(ctx, 'sine', 587.33, now, 0.16, 0.12);
          this.playTone(ctx, 'sine', 880, now + 0.13, 0.28, 0.11);
          break;
      }
    } catch {
      // Ignore Web Audio errors on restricted devices
    }
  }

  private playTone(
    ctx: AudioContext,
    wave: OscillatorType,
    freq: number,
    startTime: number,
    duration: number,
    volume: number
  ): void {
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = wave;
    osc.frequency.setValueAtTime(freq, startTime);

    gain.gain.setValueAtTime(0.0001, startTime);
    gain.gain.exponentialRampToValueAtTime(volume, startTime + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, startTime + duration);

    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(startTime);
    osc.stop(startTime + duration + 0.02);
  }

  private playSweep(
    ctx: AudioContext,
    startFreq: number,
    endFreq: number,
    startTime: number,
    duration: number,
    volume: number
  ): void {
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(startFreq, startTime);
    osc.frequency.exponentialRampToValueAtTime(endFreq, startTime + duration);

    gain.gain.setValueAtTime(0.0001, startTime);
    gain.gain.exponentialRampToValueAtTime(volume, startTime + 0.015);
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
