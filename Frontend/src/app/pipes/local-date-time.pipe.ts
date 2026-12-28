import { Pipe, PipeTransform, inject } from '@angular/core';
import { formatDate } from '@angular/common';
import { AppSettingsService } from '../services/app-settings.service';
import { parseServerTimestamp } from '../utils/date-time.util';
import { Constants } from '../utils/constant';

@Pipe({
  name: 'localDateTime',
  standalone: true,
  pure: true
})
export class LocalDateTimePipe implements PipeTransform {
  private readonly appSettingsService = inject(AppSettingsService);

  transform(value: string | Date | null | undefined, format: string = 'dd MMM yyyy, hh:mm a'): string {
    const parsed = parseServerTimestamp(value, this.appSettingsService.current.serverUtcOffset);
    if (!parsed) {
      return '';
    }
    return formatDate(parsed, format, Constants.APP.LOCALE);
  }
}
