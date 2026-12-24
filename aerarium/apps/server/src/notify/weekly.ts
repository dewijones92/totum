import {
  addDays,
  formatMoney,
  leftOutReason,
  londonDay,
  money,
  previousWeek,
  weeklyReport,
  WeeklyReport,
  type ReportBasis,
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

function accountsNow(d: WeeklyDeps, weekEnd: string): ReportBasis {
  const before = addDays(weekEnd, -7);
  return d.accounts.list().map((a) => ({
    id: a.id,
    kind: a.kind,
    counted: leftOutReason(a) === null,
    before: d.accounts.balanceOn(a.id, before),
    end: d.accounts.balanceOn(a.id, weekEnd),
  }));
}

function buildWeekly(d: WeeklyDeps, weekEnd: string, madeFrom: ReportBasis): WeeklyReport {
  const known = new Set(madeFrom.map((a) => a.id));
  const report = weeklyReport({
    weekEnd,
    accounts: madeFrom.map((a) => ({
      id: a.id,
      kind: a.kind,
      counted: a.counted,
      balanceAt: (day) => (day === weekEnd ? a.end : a.before),
    })),
    transactions: d.transactions
      .list({ since: addDays(weekEnd, -400), limit: 50_000 })
      .filter((t) => known.has(t.accountId)),
    netWorthOn: (day) => d.netWorthDays.on(day)?.household ?? null,
    personalSavingsAllowance: d.personalSavingsAllowance,
  });
  return WeeklyReport.parse({ ...report, madeFrom });
}

export function remakeLastWeek(d: WeeklyDeps, now: Date): boolean {
  const { end } = previousWeek(londonDay(now));
  const old = d.reports.get(end);
  if (!old) return false;
  const here = new Set(d.accounts.list().map((a) => a.id));
  if (!old.madeFrom?.every((a) => here.has(a.id))) {
    d.log.info(
      { weekEnd: end, knowsItsAccounts: old.madeFrom !== undefined },
      'dewidebug last week’s report left as it is: an account it was made from is gone or unknown',
    );
    return false;
  }
  const fresh = buildWeekly(d, end, old.madeFrom);
  const changed = JSON.stringify({ ...old, updatedOn: undefined }) !== JSON.stringify(fresh);
  if (changed) d.reports.save({ ...fresh, updatedOn: londonDay(now) }, now.toISOString());
  d.log.info(
    { weekEnd: end, changed, spending: fresh.spending, unexplained: fresh.unexplained },
    'dewidebug last week’s report worked out again after a sync',
  );
  return changed;
}

export function maybeWeekly(d: WeeklyDeps, now: Date, force = false): WeeklyReport | null {
  const { end } = previousWeek(londonDay(now));
  const thisMonday = new Date(Date.parse(`${end}T00:00:00Z`) + 86_400_000 + 7 * 3_600_000);
  const installedBefore = Date.parse(d.installedAt()) <= thisMonday.getTime();
  if (!force && (now < thisMonday || !installedBefore || d.reports.has(end))) return null;
  const r = buildWeekly(d, end, accountsNow(d, end));
  d.reports.save(r, now.toISOString());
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
