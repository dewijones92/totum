const DAY = 86_400_000;

const london = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Europe/London',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

export function londonDay(at: Date): string {
  const parts = new Map(london.formatToParts(at).map((p) => [p.type, p.value]));
  return `${parts.get('year') ?? ''}-${parts.get('month') ?? ''}-${parts.get('day') ?? ''}`;
}

export function londonDayOf(stamp: string): string {
  const at = new Date(stamp);
  const isInstant = /T.*(Z|[+-]\d{2}:?\d{2})$/i.test(stamp) && !Number.isNaN(at.getTime());
  return isInstant ? londonDay(at) : stamp.slice(0, 10);
}

const midnight = (day: string): number => Date.parse(`${day}T00:00:00Z`);

export function addDays(day: string, n: number): string {
  return new Date(midnight(day) + n * DAY).toISOString().slice(0, 10);
}

export function daysBetween(from: string, to: string): number {
  return Math.round((midnight(to) - midnight(from)) / DAY);
}

export const dayOfMonth = (day: string): number => Number(day.slice(8, 10));

export const isMonthEnd = (day: string): boolean => dayOfMonth(addDays(day, 1)) === 1;

export function addMonths(day: string, n: number, onDay: number = dayOfMonth(day)): string {
  const year = Number(day.slice(0, 4));
  const month = Number(day.slice(5, 7)) - 1 + n;
  const last = new Date(Date.UTC(year, month + 1, 0)).getUTCDate();
  return new Date(Date.UTC(year, month, Math.min(onDay, last))).toISOString().slice(0, 10);
}
