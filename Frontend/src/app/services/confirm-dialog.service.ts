import { Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import { Constants } from '../utils/constant';

export type ConfirmDialogVariant = 'danger' | 'primary';

export interface ConfirmDialogOptions {
  title?: string;
  message: string;
  confirmText?: string;
  cancelText?: string;
  variant?: ConfirmDialogVariant;
}

export interface ConfirmDialogState extends Required<ConfirmDialogOptions> {
  visible: boolean;
}

@Injectable({
  providedIn: 'root'
})
export class ConfirmDialogService {
  private readonly initialState: ConfirmDialogState = {
    visible: false,
    title: Constants.CONFIRM_DIALOG.DEFAULT_TITLE,
    message: '',
    confirmText: Constants.CONFIRM_DIALOG.DEFAULT_CONFIRM_TEXT,
    cancelText: Constants.CONFIRM_DIALOG.DEFAULT_CANCEL_TEXT,
    variant: 'danger'
  };

  private readonly stateSubject = new BehaviorSubject<ConfirmDialogState>(this.initialState);
  readonly state$ = this.stateSubject.asObservable();

  private resolver: ((result: boolean) => void) | null = null;

  confirm(options: ConfirmDialogOptions | string): Promise<boolean> {
    if (this.resolver) {
      this.resolver(false);
      this.resolver = null;
    }

    const opts: ConfirmDialogOptions = typeof options === 'string'
      ? { message: options }
      : options;

    this.stateSubject.next({
      visible: true,
      title: opts.title || Constants.CONFIRM_DIALOG.DEFAULT_TITLE,
      message: opts.message,
      confirmText: opts.confirmText || Constants.CONFIRM_DIALOG.DEFAULT_CONFIRM_TEXT,
      cancelText: opts.cancelText || Constants.CONFIRM_DIALOG.DEFAULT_CANCEL_TEXT,
      variant: opts.variant || 'danger'
    });

    return new Promise<boolean>((resolve) => {
      this.resolver = resolve;
    });
  }

  respond(confirmed: boolean): void {
    const activeResolver = this.resolver;
    this.resolver = null;
    this.stateSubject.next(this.initialState);
    if (activeResolver) {
      activeResolver(confirmed);
    }
  }
}
