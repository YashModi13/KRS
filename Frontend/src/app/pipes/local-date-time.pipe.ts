import { Pipe, PipeTransform, inject } from '@angular/core';
import { formatDate } from '@angular/common';
import { AppSettingsService } from '../services/app-settings.service';
import { IST_TIMEZONE, IST_UTC_OFFSET, parseServerTimestamp } from '../utils/date-time.util';
import { Constants } from '../utils/constant';

@Pipe({
  name: 'localDateTime',
  standalone: true,
  pure: true
})
export class LocalDateTimePipe implements PipeTransform {
  private readonly appSettingsService = inject(AppSettingsService);

  transform(value: string | Date | null | undefined, format: string = 'dd MMM yyyy, hh:mm a'): string {
    const parsed = parseServerTimestamp(value, this.appSettingsService.current.serverUtcOffset || IST_UTC_OFFSET);
    if (!parsed) {
      return '';
    }
    if (/^\d{4}-\d{2}-\d{2}$/.test(String(value).trim())) {
      return formatDate(parsed, format, Constants.APP.LOCALE);
    }
    return formatDate(parsed, format, Constants.APP.LOCALE, IST_UTC_OFFSET);
  }
}
