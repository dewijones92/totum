import { describe, expect, it, vi } from 'vitest';
import { testApp } from './helpers.ts';

describe('a tick where nothing happened', () => {
  it('changes no row and does not read the transactions', async () => {
    const t = testApp();
    await t.call('POST', '/api/accounts/manual', {
      name: 'Example savings',
      kind: 'savings',
      owner: 'mine',
      balanceMinor: 1_000,
      asOf: '2026-11-01',
    });
    await t.scheduler.tick();
    const changes = () => (t.db.prepare('SELECT total_changes() AS n').get() as { n: number }).n;
    const before = changes();
    const list = vi.spyOn(t.transactions, 'list');
    t.advance(60_000);
    await t.scheduler.tick();
    expect(changes()).toBe(before);
    expect(list).not.toHaveBeenCalled();
  });

  it('still records a net worth that moved', async () => {
    const t = testApp();
    const { body } = await t.call('POST', '/api/accounts/manual', {
      name: 'Example savings',
      kind: 'savings',
      owner: 'mine',
      balanceMinor: 1_000,
      asOf: '2026-11-01',
    });
    await t.scheduler.tick();
    const { id } = body as { id: string };
    await t.call('POST', `/api/accounts/${id}/balance`, {
      balanceMinor: 2_000,
      asOf: '2026-11-01',
    });
    await t.scheduler.tick();
    expect(t.netWorthDays.since('2026-11-01')).toEqual([
      { day: '2026-11-01', household: 2_000, yours: 2_000 },
    ]);
  });
});
