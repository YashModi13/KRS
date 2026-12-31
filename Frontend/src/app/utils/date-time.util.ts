export const IST_TIMEZONE = 'Asia/Kolkata';
export const IST_UTC_OFFSET = '+05:30';

export function parseServerTimestamp(value: string | Date | null | undefined, serverUtcOffset?: string | null): Date | null {
  if (!value) {
    return null;
  }
  if (value instanceof Date) {
    return isNaN(value.getTime()) ? null : value;
  }
  const raw = String(value).trim();
  if (!raw) {
    return null;
  }
  // Date-only values (YYYY-MM-DD) remain calendar dates without timezone shifting
  if (/^\d{4}-\d{2}-\d{2}$/.test(raw)) {
    const parts = raw.split('-').map(Number);
    return new Date(parts[0], parts[1] - 1, parts[2]);
  }
  // Already carries explicit timezone offset (Z or +HH:mm / -HH:mm)
  if (/(Z|[+-]\d{2}:\d{2}|[+-]\d{4})$/i.test(raw)) {
    const d = new Date(raw);
    return isNaN(d.getTime()) ? null : d;
  }
  // Naive ISO timestamp from backend LocalDateTime is ALWAYS stored and interpreted in IST (+05:30)
  const normalized = raw.includes('T') ? raw : raw.replace(' ', 'T');
  const offset = (serverUtcOffset || IST_UTC_OFFSET).trim();
  const suffix = offset === 'UTC' || offset === 'GMT' ? 'Z' : offset;
  const parsed = new Date(`${normalized}${suffix}`);
  return isNaN(parsed.getTime()) ? new Date(normalized) : parsed;
}

/**
 * Returns the current date/time components in Indian Standard Time (Asia/Kolkata, UTC+5:30),
 * independent of the user device or browser timezone.
 */
export function getNowIstParts(): {
  year: number;
  month: number;
  day: number;
  hour: number;
  minute: number;
  second: number;
  dateIso: string;
  dateTimeInput: string;
} {
  const formatter = new Intl.DateTimeFormat('en-GB', {
    timeZone: IST_TIMEZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false
  });
  const parts = formatter.formatToParts(new Date());
  const map: Record<string, string> = {};
  for (const p of parts) {
    if (p.type !== 'literal') {
      map[p.type] = p.value;
    }
  }
  const hour = map['hour'] === '24' ? '00' : map['hour'];
  const dateIso = `${map['year']}-${map['month']}-${map['day']}`;
  return {
    year: Number(map['year']),
    month: Number(map['month']),
    day: Number(map['day']),
    hour: Number(hour),
    minute: Number(map['minute']),
    second: Number(map['second']),
    dateIso,
    dateTimeInput: `${dateIso}T${hour}:${map['minute']}`
  };
}

export function getTodayIstIso(): string {
  return getNowIstParts().dateIso;
}

/**
 * Formats an ISO or naive timestamp string strictly in IST (Asia/Kolkata).
 */
export function formatIstDateTime(value: string | Date | null | undefined, includeSeconds: boolean = false): string {
  const parsed = parseServerTimestamp(value, IST_UTC_OFFSET);
  if (!parsed) {
    return '—';
  }
  return new Intl.DateTimeFormat('en-IN', {
    timeZone: IST_TIMEZONE,
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: includeSeconds ? '2-digit' : undefined,
    hour12: true
  }).format(parsed);
}

/**
 * Parses a naive LocalDateTime string as IST epoch milliseconds (wall-clock +05:30).
 * Ensures "2026-12-31T18:00" is always treated as 6:00 PM IST everywhere.
 */
export function parseIstLocalDateTimeMs(value: string | null | undefined): number | null {
  if (!value) {
    return null;
  }
  const raw = String(value).trim();
  if (!raw) {
    return null;
  }
  if (/(Z|[+-]\d{2}:\d{2}|[+-]\d{4})$/i.test(raw)) {
    const ms = new Date(raw).getTime();
    return Number.isNaN(ms) ? null : ms;
  }
  const normalized = raw.includes('T') ? raw : raw.replace(' ', 'T');
  const trimmed = normalized.length === 16 ? `${normalized}:00` : normalized;
  const ms = new Date(`${trimmed}${IST_UTC_OFFSET}`).getTime();
  return Number.isNaN(ms) ? null : ms;
}

/**
 * Adds months to a YYYY-MM-DD date string with calendar month-end clamping.
 * Example: addMonthsClamped('2026-08-31', 6) => '2027-02-28'.
 */
export function addMonthsClamped(dateIso: string | null | undefined, monthsRaw: number | string | null | undefined): string | null {
  if (!dateIso || monthsRaw === null || monthsRaw === undefined || monthsRaw === '') {
    return null;
  }
  const months = Math.round(Number(monthsRaw));
  if (Number.isNaN(months) || months <= 0) {
    return null;
  }
  const parts = String(dateIso).slice(0, 10).split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) {
    return null;
  }
  const totalMonthIndex = (parts[1] - 1) + months;
  const targetYear = parts[0] + Math.floor(totalMonthIndex / 12);
  const targetMonth = ((totalMonthIndex % 12) + 12) % 12;
  const lastDay = new Date(targetYear, targetMonth + 1, 0).getDate();
  const targetDay = Math.min(parts[2], lastDay);
  return `${targetYear}-${String(targetMonth + 1).padStart(2, '0')}-${String(targetDay).padStart(2, '0')}`;
}

export function formatIsoDateShort(dateIso: string | null | undefined): string {
  if (!dateIso) {
    return '—';
  }
  const parts = String(dateIso).slice(0, 10).split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) {
    return String(dateIso);
  }
  const d = new Date(parts[0], parts[1] - 1, parts[2]);
  return d.toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });
}

export function daysFromTodayIst(dateIso: string | null | undefined): number | null {
  if (!dateIso) {
    return null;
  }
  const parts = String(dateIso).slice(0, 10).split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) {
    return null;
  }
  const ist = getNowIstParts();
  const todayUtc = Date.UTC(ist.year, ist.month - 1, ist.day);
  const targetUtc = Date.UTC(parts[0], parts[1] - 1, parts[2]);
  return Math.round((targetUtc - todayUtc) / 86400000);
}
