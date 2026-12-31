import { addMonthsClamped, daysFromTodayIst, formatIsoDateShort, getNowIstParts } from './date-time.util';

export interface LiabilityInfo {
  endDate: string | null;
  displayEndDate: string;
  remainingText: string;
  daysRemaining: number | null;
  statusClass: 'none' | 'active' | 'soon' | 'completed';
}

export function calculateLiabilityInfo(
  baseDateStr?: string | null,
  monthsRaw?: number | string | null,
  calculatedFrom?: string | null
): LiabilityInfo {
  const months = Math.round(Number(monthsRaw));
  if (monthsRaw === null || monthsRaw === undefined || monthsRaw === '' || Number.isNaN(months) || months <= 0) {
    return {
      endDate: null,
      displayEndDate: 'Not Set',
      remainingText: 'DLP period not set',
      daysRemaining: null,
      statusClass: 'none'
    };
  }
  if (!baseDateStr) {
    const isWorkCompletion = !calculatedFrom || calculatedFrom === 'WORK_COMPLETION';
    return {
      endDate: null,
      displayEndDate: isWorkCompletion ? 'Work not completed' : 'Base date not set',
      remainingText: isWorkCompletion ? 'Work not completed' : 'Select base date to calculate DLP',
      daysRemaining: null,
      statusClass: 'none'
    };
  }

  const endIso = addMonthsClamped(baseDateStr, months);
  if (!endIso) {
    return {
      endDate: null,
      displayEndDate: 'Not Set',
      remainingText: 'DLP period not set',
      daysRemaining: null,
      statusClass: 'none'
    };
  }

  const parts = endIso.split('-').map(Number);
  const displayEndDate = formatIsoDateShort(endIso);
  const daysRemaining = daysFromTodayIst(endIso) ?? 0;

  if (daysRemaining <= 0) {
    return {
      endDate: endIso,
      displayEndDate,
      remainingText: 'Liability Period Completed',
      daysRemaining,
      statusClass: 'completed'
    };
  }

  const ist = getNowIstParts();
  let y = parts[0] - ist.year;
  let m = parts[1] - ist.month;
  let d = parts[2] - ist.day;

  if (d < 0) {
    m -= 1;
    const prevMonthEnd = new Date(parts[0], parts[1] - 1, 0);
    d += prevMonthEnd.getDate();
  }
  if (m < 0) {
    y -= 1;
    m += 12;
  }

  const segments: string[] = [];
  if (y > 0) segments.push(`${y} ${y === 1 ? 'year' : 'years'}`);
  if (m > 0) segments.push(`${m} ${m === 1 ? 'month' : 'months'}`);
  if (d > 0 || segments.length === 0) segments.push(`${d} ${d === 1 ? 'day' : 'days'}`);

  return {
    endDate: endIso,
    displayEndDate,
    remainingText: `${segments.join(' ')} left`,
    daysRemaining,
    statusClass: daysRemaining <= 60 ? 'soon' : 'active'
  };
}
