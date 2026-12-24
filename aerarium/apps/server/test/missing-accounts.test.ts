import type { Dashboard, HealthReport } from '@aerarium/shared';
import { describe, expect, it } from 'vitest';
import type { Connector, SyncResult } from '../src/connectors/types.ts';
import { testApp } from './helpers.ts';

const HOUR = 3_600_000;
const account = (externalId: string, minor: number): SyncResult['accounts'][number] => ({
  externalId,
  name: `Example ${externalId}`,
  kind: 'savings',
  currency: 'GBP',
  balance: { minor, asOf: '2026-11-01' },
});

function setUp() {
  const both = [account('a', 1_000), account('b', 500)];
  let answer: () => Promise<SyncResult> = () =>
    Promise.resolve({ accounts: both, transactions: [] });
  const bank: Connector = {
    kind: 'enable-banking',
    everyHours: 6,
    retryAfterHours: 6,
    sync: () => answer(),
  };
  const t = testApp({ connectors: [bank] });
  t.connections.create({ kind: 'enable-banking', label: 'Example Bank' }, t.clock().toISOString());
  const syncWith = async (next: () => Promise<SyncResult>) => {
    answer = next;
    t.advance(6 * HOUR);
    await t.scheduler.tick();
  };
  const lists = (...accounts: SyncResult['accounts']) =>
    syncWith(() => Promise.resolve({ accounts, transactions: [] }));
  const worth = async () => (await t.call('GET', '/api/dashboard')).body as Dashboard;
  const health = async () => (await t.call('GET', '/api/health')).body as HealthReport;
  return { t, both, syncWith, lists, worth, health };
}

describe('an account the bank no longer lists', () => {
  it('stops counting, turns the source amber, keeps its history, and counts again on return', async () => {
    const { t, both, lists, worth, health } = setUp();
    await lists(...both);
    expect((await worth()).netWorth.household).toBe(1_500);
    const gone = t.accounts.list().find((a) => a.name === 'Example b')!;

    await lists(both[0]!);
    const without = await worth();
    expect(without.netWorth.household).toBe(1_000);
    expect(without.netWorth.leftOut).toEqual([{ accountId: gone.id, reason: 'missing' }]);
    expect((await health()).sources).toMatchObject([
      { state: 'warn', reasons: [{ code: 'account-missing', name: 'Example b' }] },
    ]);
    expect(t.accounts.balanceHistory(gone.id)).toEqual([{ asOf: '2026-11-01', minor: 500 }]);

    await lists(...both);
    expect((await worth()).netWorth.household).toBe(1_500);
    expect((await health()).sources).toMatchObject([{ state: 'ok' }]);
  });

  it('is quiet once you say it is not counted', async () => {
    const { t, both, lists, health } = setUp();
    await lists(...both);
    await lists(both[0]!);
    const gone = t.accounts.list().find((a) => a.missingSince !== null)!;
    await t.call('PATCH', `/api/accounts/${gone.id}`, { includeInNetWorth: false });
    expect((await health()).sources).toMatchObject([{ state: 'ok' }]);
  });

  it('is never decided by a sync that failed or stopped early', async () => {
    const { t, both, syncWith, lists, worth } = setUp();
    await lists(...both);
    await syncWith(() => Promise.reject(new Error('HTTP 503')));
    expect((await worth()).netWorth.household).toBe(1_500);
    await syncWith(() =>
      Promise.resolve({ accounts: [both[0]!], transactions: [], warnings: ['stopped early'] }),
    );
    expect((await worth()).netWorth.household).toBe(1_500);
    expect(t.accounts.list().every((a) => a.missingSince === null)).toBe(true);
  });
});
