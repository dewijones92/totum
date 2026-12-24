import {
  addDays,
  formatMoney,
  leftOutReason,
  londonDay,
  money,
  previousWeek,
  weeklyReport,
  WeeklyReport,
} from '@aerarium/shared';
import type { Logger } from '../log.ts';
import type { AccountsStore } from '../store/accounts.ts';
import type { NetWorthDaysStore } from '../store/net-worth-days.ts';
import type { ReportsStore } from '../store/reports.ts';
import type { TransactionsStore } from '../store/transactions.ts';
import type { Outbox } from './outbox.ts';

const gbp = (minor: number) => formatMoney(money(minor));
const signed = (minor: number) => `${minor >= 0 ? '+' : '−'}${gbp(Math.abs(minor))}`;

export function headline(r: WeeklyReport, publicUrl: string): string {
  const change =
    r.netWorthChange === null
      ? 'net worth change not known yet'
      : `net worth ${signed(r.netWorthChange)}`;
  const usual = r.usualWeeklySpending === null ? '' : ` (usual ${gbp(r.usualWeeklySpending)})`;
  return `📊 Aerarium week to ${r.weekEnd}: ${change}. Saved ${signed(r.saved)}, markets ${signed(r.markets)}, interest ${gbp(r.interest)}. Spent ${gbp(r.spending)}${usual}. ${publicUrl}/reports`;
}

export interface WeeklyDeps {
  accounts: AccountsStore;
  transactions: TransactionsStore;
  netWorthDays: NetWorthDaysStore;
  reports: ReportsStore;
  outbox: Outbox;
  log: Logger;
  publicUrl: string;
  personalSavingsAllowance: number;
  installedAt: () => string;
}

export function buildWeekly(d: WeeklyDeps, weekEnd: string): WeeklyReport {
  const since = addDays(weekEnd, -400);
  return weeklyReport({
    weekEnd,
    accounts: d.accounts.list().map((a) => ({
      id: a.id,
      kind: a.kind,
      counted: leftOutReason(a) === null,
      balanceAt: (day) => d.accounts.balanceOn(a.id, day),
    })),
    transactions: d.transactions.list({ since, limit: 50_000 }),
    netWorthOn: (day) => d.netWorthDays.on(day)?.household ?? null,
    personalSavingsAllowance: d.personalSavingsAllowance,
  });
}

function keep(
  d: WeeklyDeps,
  weekEnd: string,
  now: Date,
): { report: WeeklyReport; changed: boolean } {
  const fresh = WeeklyReport.parse(buildWeekly(d, weekEnd));
  const old = d.reports.get(weekEnd);
  if (old && JSON.stringify({ ...old, updatedOn: undefined }) === JSON.stringify(fresh))
    return { report: old, changed: false };
  const report = old ? { ...fresh, updatedOn: londonDay(now) } : fresh;
  d.reports.save(report, now.toISOString());
  return { report, changed: true };
}

export function remakeLastWeek(d: WeeklyDeps, now: Date): boolean {
  const { end } = previousWeek(londonDay(now));
  if (!d.reports.has(end)) return false;
  const { report, changed } = keep(d, end, now);
  d.log.info(
    { weekEnd: end, changed, spending: report.spending, unexplained: report.unexplained },
    'dewidebug last week’s report worked out again after a sync',
  );
  return changed;
}

export function maybeWeekly(d: WeeklyDeps, now: Date, force = false): WeeklyReport | null {
  const { end } = previousWeek(londonDay(now));
  const thisMonday = new Date(Date.parse(`${end}T00:00:00Z`) + 86_400_000 + 7 * 3_600_000);
  const installedBefore = Date.parse(d.installedAt()) <= thisMonday.getTime();
  if (!force && (now < thisMonday || !installedBefore || d.reports.has(end))) return null;
  const { report: r } = keep(d, end, now);
  if (!force) d.outbox.post(`weekly:${end}`, headline(r, d.publicUrl), now);
  d.log.info(
    {
      weekEnd: end,
      forced: force,
      change: r.netWorthChange,
      saved: r.saved,
      unexplained: r.unexplained,
    },
    'dewidebug weekly report made',
  );
  return r;
}
