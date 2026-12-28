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
  // Date-only values (YYYY-MM-DD) must remain local calendar dates without timezone shifting
  if (/^\d{4}-\d{2}-\d{2}$/.test(raw)) {
    const parts = raw.split('-').map(Number);
    return new Date(parts[0], parts[1] - 1, parts[2]);
  }
  // Already carries explicit timezone offset (Z or +HH:mm / -HH:mm)
  if (/(Z|[+-]\d{2}:\d{2}|[+-]\d{4})$/i.test(raw)) {
    const d = new Date(raw);
    return isNaN(d.getTime()) ? null : d;
  }
  // Naive ISO timestamp from backend LocalDateTime (e.g. "2026-12-28T13:04:12.123")
  const normalized = raw.includes('T') ? raw : raw.replace(' ', 'T');
  const offset = (serverUtcOffset || 'Z').trim();
  const suffix = offset === 'UTC' || offset === 'GMT' ? 'Z' : offset;
  const parsed = new Date(`${normalized}${suffix}`);
  return isNaN(parsed.getTime()) ? new Date(normalized) : parsed;
}
