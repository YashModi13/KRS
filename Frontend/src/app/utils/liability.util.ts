export interface LiabilityInfo {
  endDate: string | null;
  displayEndDate: string;
  remainingText: string;
  daysRemaining: number | null;
  statusClass: 'none' | 'active' | 'soon' | 'completed';
}

export function calculateLiabilityInfo(
  completionDateStr?: string | null,
  yearsRaw?: number | string | null
): LiabilityInfo {
  const years = Number(yearsRaw);
  if (!completionDateStr || !yearsRaw || Number.isNaN(years) || years <= 0) {
    return {
      endDate: null,
      displayEndDate: 'Not Set',
      remainingText: 'Liability period not set',
      daysRemaining: null,
      statusClass: 'none'
    };
  }

  const parts = completionDateStr.slice(0, 10).split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) {
    return {
      endDate: null,
      displayEndDate: 'Not Set',
      remainingText: 'Liability period not set',
      daysRemaining: null,
      statusClass: 'none'
    };
  }

  const wholeYears = Math.trunc(years);
  const extraMonths = Math.round((years - wholeYears) * 12);
  const endDateObj = new Date(parts[0] + wholeYears, parts[1] - 1 + extraMonths, parts[2]);
  const endIso = `${endDateObj.getFullYear()}-${String(endDateObj.getMonth() + 1).padStart(2, '0')}-${String(endDateObj.getDate()).padStart(2, '0')}`;
  const displayEndDate = endDateObj.toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });

  const now = new Date();
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const msPerDay = 86400000;
  const daysRemaining = Math.round((endDateObj.getTime() - today.getTime()) / msPerDay);

  if (daysRemaining <= 0) {
    return {
      endDate: endIso,
      displayEndDate,
      remainingText: 'Liability Period Completed',
      daysRemaining,
      statusClass: 'completed'
    };
  }

  // Exact calendar years, months, days diff
  let y = endDateObj.getFullYear() - today.getFullYear();
  let m = endDateObj.getMonth() - today.getMonth();
  let d = endDateObj.getDate() - today.getDate();

  if (d < 0) {
    m -= 1;
    const prevMonthEnd = new Date(endDateObj.getFullYear(), endDateObj.getMonth(), 0);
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
