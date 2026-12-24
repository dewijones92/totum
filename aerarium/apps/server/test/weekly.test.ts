import { describe, expect, it } from 'vitest';
import { pino } from 'pino';
import type { WeeklyReport } from '@aerarium/shared';
import { LogOnlyNotifier } from '../src/notify/notifier.ts';
import type { Connector, FetchedTransaction } from '../src/connectors/types.ts';
import { headline } from '../src/notify/weekly.ts';
import { testApp } from './helpers.ts';

const HOUR = 3_600_000;

describe('weekly report job', () => {
  it('makes last week’s report once on Monday morning, and on demand any day', async () => {
    const notifier = new LogOnlyNotifier(pino({ level: 'silent' }));
    const t = testApp({ fakeProviders: true, notifier, publicUrl: 'https://aerarium.example.com' });
    await t.call('POST', '/api/dev/fake/connect');
    await t.scheduler.tick();
    expect(notifier.sent.filter((m) => m.startsWith('📊'))).toHaveLength(0);

    const forced = await t.call('POST', '/api/reports/run');
    expect(forced.status).toBe(201);
    expect(forced.body).toMatchObject({ weekStart: '2026-10-19', weekEnd: '2026-10-25' });

    expect(notifier.sent.filter((m) => m.startsWith('📊'))).toHaveLength(0);

    t.advance(24 * HOUR - 5 * HOUR);
    await t.scheduler.tick();
    const reports = (await t.call('GET', '/api/reports')).body as WeeklyReport[];
    expect(reports.map((r) => r.weekEnd)).toEqual(['2026-11-01', '2026-10-25']);
    const sent = notifier.sent.filter((m) => m.startsWith('📊'));
    expect(sent).toHaveLength(1);
    expect(sent[0]).toContain('week to 2026-11-01');
    expect(sent[0]).toContain('https://aerarium.example.com/reports');
    t.advance(3 * HOUR);
    await t.scheduler.tick();
    expect(notifier.sent.filter((m) => m.startsWith('📊'))).toHaveLength(1);
  });
});

describe('weekend spending that settles after Monday’s report', () => {
  function setUp() {
    const settled: FetchedTransaction[] = [];
    const bank: Connector = {
      kind: 'monzo',
      everyHours: 6,
      retryAfterHours: 1,
      sync: () =>
        Promise.resolve({
          accounts: [
            {
              externalId: 'acc',
              name: 'Example current',
              kind: 'current',
              currency: 'GBP',
              balance: null,
            },
          ],
          transactions: [...settled],
        }),
    };
    const notifier = new LogOnlyNotifier(pino({ level: 'silent' }));
    const t = testApp({ connectors: [bank], notifier });
    const connect = (label: string) =>
      t.connections.create({ kind: 'monzo', label }, t.clock().toISOString());
    connect('Example Bank');
    const spend = (id: string, bookedOn: string, minor: number) =>
      settled.push({
        accountExternalId: 'acc',
        externalId: id,
        bookedOn,
        minor,
        currency: 'GBP',
        description: 'EXAMPLE SHOP',
        counterparty: null,
      });
    const later = async (hours: number) => {
      t.advance(hours * HOUR);
      await t.scheduler.tick();
    };
    const report = async (weekEnd: string) =>
      ((await t.call('GET', '/api/reports')).body as WeeklyReport[]).find(
        (r) => r.weekEnd === weekEnd,
      );
    const told = () => notifier.sent.filter((m) => m.startsWith('📊'));
    return { t, connect, spend, later, report, told };
  }

  it('is added to last week’s report after a sync, with a note on the page and no second message', async () => {
    const { spend, later, report, told } = setUp();
    spend('early', '2026-10-28', -1_000);
    await later(20);
    expect(await report('2026-11-01')).toMatchObject({ spending: 1_000 });
    expect(await report('2026-11-01')).not.toHaveProperty('updatedOn');
    await later(24);
    expect(await report('2026-11-01')).not.toHaveProperty('updatedOn');

    spend('weekend', '2026-10-31', -2_500);
    await later(24);
    expect(await report('2026-11-01')).toMatchObject({
      spending: 3_500,
      updatedOn: '2026-11-04',
    });
    expect(told()).toHaveLength(1);
    expect(told()[0]).toContain('Spent £10.00');
  });

  it('is all that changes: an account set to not counted since still counts in that week', async () => {
    const { t, spend, later, report } = setUp();
    const fund = await t.call('POST', '/api/accounts/manual', {
      name: 'Example fund',
      kind: 'investment',
      owner: 'mine',
      currency: 'GBP',
      balanceMinor: 100_000,
      asOf: '2026-10-25',
    });
    const { id } = fund.body as { id: string };
    await t.call('POST', `/api/accounts/${id}/balance`, {
      balanceMinor: 110_000,
      asOf: '2026-11-01',
    });
    await later(20);
    expect(await report('2026-11-01')).toMatchObject({ spending: 0, markets: 10_000 });

    await t.call('PATCH', `/api/accounts/${id}`, { includeInNetWorth: false });
    spend('weekend', '2026-10-31', -2_500);
    await later(24);
    expect(await report('2026-11-01')).toMatchObject({ spending: 2_500, markets: 10_000 });
  });

  it('never takes a disconnected bank’s spending out of a report already made', async () => {
    const { t, connect, spend, later, report } = setUp();
    const second = connect('Example Bank (2)');
    spend('early', '2026-10-28', -1_000);
    await later(20);
    expect(await report('2026-11-01')).toMatchObject({ spending: 2_000 });
    await t.call('DELETE', `/api/connections/${second}`);
    await later(24);
    expect(await report('2026-11-01')).toMatchObject({ spending: 2_000 });
    expect(await report('2026-11-01')).not.toHaveProperty('updatedOn');
  });

  it('never adds a bank connected after the report was made', async () => {
    const { connect, spend, later, report } = setUp();
    spend('early', '2026-10-28', -1_000);
    await later(20);
    connect('Example Bank (2)');
    await later(24);
    expect(await report('2026-11-01')).toMatchObject({ spending: 1_000 });
    expect(await report('2026-11-01')).not.toHaveProperty('updatedOn');
  });

  it('is left alone once the next report is made', async () => {
    const { spend, later, report, told } = setUp();
    spend('early', '2026-10-28', -1_000);
    await later(20);
    await later(7 * 24);
    expect(told()).toHaveLength(2);
    spend('too late', '2026-10-31', -2_500);
    await later(24);
    expect(await report('2026-11-01')).toMatchObject({ spending: 1_000 });
  });
});

describe('accounts the weekly report looks at', () => {
  it('leaves an uncounted and a non-pound investment out of markets, as net worth does', async () => {
    const t = testApp();
    const add = async (name: string, currency: string) => {
      const res = await t.call('POST', '/api/accounts/manual', {
        name,
        kind: 'investment',
        owner: 'mine',
        currency,
        balanceMinor: 100_000,
        asOf: '2026-10-18',
      });
      const { id } = res.body as { id: string };
      await t.call('POST', `/api/accounts/${id}/balance`, {
        balanceMinor: 110_000,
        asOf: '2026-10-25',
      });
      return id;
    };
    await add('Example fund', 'GBP');
    await add('Example dollars', 'USD');
    const hidden = await add('Example uncounted fund', 'GBP');
    await t.call('PATCH', `/api/accounts/${hidden}`, { includeInNetWorth: false });
    const r = (await t.call('POST', '/api/reports/run')).body as WeeklyReport;
    expect(r).toMatchObject({ weekEnd: '2026-10-25', markets: 10_000 });
  });
});

describe('headline', () => {
  const base: WeeklyReport = {
    weekStart: '2026-10-26',
    weekEnd: '2026-11-01',
    netWorthStart: 100,
    netWorthEnd: 50,
    netWorthChange: -12_345,
    income: 0,
    spending: 20_000,
    saved: -20_000,
    interest: 150,
    markets: 7_500,
    debtPaidDown: 0,
    unexplained: 5,
    usualWeeklySpending: 18_000,
    topCategories: [],
    yearToDateChange: null,
    projection12Months: null,
    savingsRatePercent: null,
    taxYearStart: '2026-04-06',
    interestOutsideIsaThisTaxYear: 0,
    personalSavingsAllowance: 100_000,
  };
  it('says the direction of every move plainly', () => {
    expect(headline(base, 'https://a.example.com')).toBe(
      '📊 Aerarium week to 2026-11-01: net worth −£123.45. Saved −£200.00, markets +£75.00, interest £1.50. Spent £200.00 (usual £180.00). https://a.example.com/reports',
    );
  });
});
