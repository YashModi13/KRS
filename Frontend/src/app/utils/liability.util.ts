export interface LiabilityInfo {
  endDate: string | null;
  displayEndDate: string;
  remainingText: string;
  daysRemaining: number | null;
  statusClass: 'none' | 'active' | 'soon' | 'completed';
}

export function calculateLiabilityInfo(
  completionDateStr?: string | null,
  monthsRaw?: number | string | null
): LiabilityInfo {
  const months = Math.round(Number(monthsRaw));
  if (!completionDateStr || monthsRaw === null || monthsRaw === undefined || monthsRaw === '' || Number.isNaN(months) || months <= 0) {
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

  // Exact calendar month addition matching Java LocalDate.plusMonths (clamps day on shorter months)
  const totalMonthIndex = (parts[1] - 1) + months;
  const targetYear = parts[0] + Math.floor(totalMonthIndex / 12);
  const targetMonth = ((totalMonthIndex % 12) + 12) % 12;
  const lastDayOfTargetMonth = new Date(targetYear, targetMonth + 1, 0).getDate();
  const targetDay = Math.min(parts[2], lastDayOfTargetMonth);

  const endDateObj = new Date(targetYear, targetMonth, targetDay);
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
