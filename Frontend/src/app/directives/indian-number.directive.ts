import { Directive, ElementRef, HostListener, Input, forwardRef } from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { Constants } from '../utils/constant';

@Directive({
  selector: 'input[appIndianNumber]',
  standalone: true,
  providers: [
    {
      provide: NG_VALUE_ACCESSOR,
      useExisting: forwardRef(() => IndianNumberDirective),
      multi: true
    }
  ]
})
export class IndianNumberDirective implements ControlValueAccessor {
  @Input() indianDecimals = 2;
  @Input() allowNegative = false;

  private isFocused = false;
  private currentValue: number | null = null;
  private onChange: (val: number | null) => void = () => {};
  private onTouched: () => void = () => {};

  constructor(private readonly el: ElementRef<HTMLInputElement>) {}

  writeValue(value: number | string | null | undefined): void {
    if (value === null || value === undefined || value === '') {
      this.currentValue = null;
      this.el.nativeElement.value = '';
      return;
    }
    const parsed = this.parseNumeric(String(value));
    this.currentValue = parsed;
    if (!this.isFocused) {
      this.el.nativeElement.value = parsed === null ? '' : this.formatIndian(parsed);
    }
  }

  registerOnChange(fn: (val: number | null) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.el.nativeElement.disabled = isDisabled;
  }

  @HostListener('focus')
  onFocus(): void {
    this.isFocused = true;
    this.el.nativeElement.value = this.currentValue === null ? '' : String(this.currentValue);
  }

  @HostListener('blur')
  onBlur(): void {
    this.isFocused = false;
    this.onTouched();
    const parsed = this.parseNumeric(this.el.nativeElement.value);
    this.currentValue = parsed;
    this.el.nativeElement.value = parsed === null ? '' : this.formatIndian(parsed);
  }

  @HostListener('input', ['$event'])
  onInput(event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    const sanitized = this.sanitizeInput(inputEl.value);
    if (inputEl.value !== sanitized) {
      inputEl.value = sanitized;
    }
    const parsed = this.parseNumeric(sanitized);
    this.currentValue = parsed;
    this.onChange(parsed);
  }

  private sanitizeInput(raw: string): string {
    const withoutCommas = raw.replace(/,/g, '');
    const sign = this.allowNegative && withoutCommas.startsWith('-') ? '-' : '';
    const unsigned = withoutCommas.replace(/[^0-9.]/g, '');
    const parts = unsigned.split('.');
    if (parts.length <= 1) {
      return sign + parts[0];
    }
    const decimalPart = parts.slice(1).join('').slice(0, this.indianDecimals);
    return `${sign}${parts[0]}.${decimalPart}`;
  }

  private parseNumeric(raw: string): number | null {
    const cleaned = raw.replace(/,/g, '').trim();
    if (cleaned === '' || cleaned === '-' || cleaned === '.' || cleaned === '-.') {
      return null;
    }
    const num = Number(cleaned);
    return Number.isFinite(num) ? num : null;
  }

  private formatIndian(value: number): string {
    return new Intl.NumberFormat(Constants.APP.LOCALE, {
      minimumFractionDigits: 0,
      maximumFractionDigits: this.indianDecimals
    }).format(value);
  }
}
