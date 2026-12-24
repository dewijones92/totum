import { mkdtempSync, readdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { describe, expect, it } from 'vitest';
import { pino } from 'pino';
import { WeeklyReport } from '@aerarium/shared';
import { openDb } from '../src/store/db.ts';
import { Snapshots } from '../src/store/snapshot.ts';
import { installedAt, testApp } from './helpers.ts';

describe('Snapshots', () => {
  it('writes one readable copy a night after the hour, and keeps the last three', () => {
    const dir = mkdtempSync(join(tmpdir(), 'aerarium-snap-'));
    const db = openDb(join(dir, 'data'));
    db.prepare("INSERT INTO settings (key, value_json) VALUES ('probe', '1')").run();
    const snaps = new Snapshots({
      db,
      dir: join(dir, 'snapshots'),
      log: pino({ level: 'silent' }),
    });
    expect(snaps.maybeTake(new Date('2026-11-01T22:59:00Z'))).toBeNull();
    const first = snaps.maybeTake(new Date('2026-11-01T23:00:00Z'));
    expect(first).not.toBeNull();
    expect(snaps.maybeTake(new Date('2026-11-01T23:30:00Z'))).toBeNull();
    const copy = new DatabaseSync(first!, { readOnly: true });
    expect(copy.prepare("SELECT value_json FROM settings WHERE key = 'probe'").get()).toEqual({
      value_json: '1',
    });
    copy.close();
    for (const d of ['02', '03', '04']) snaps.maybeTake(new Date(`2026-11-${d}T23:10:00Z`));
    expect(readdirSync(join(dir, 'snapshots')).sort()).toEqual([
      'aerarium-2026-11-02.sqlite',
      'aerarium-2026-11-03.sqlite',
      'aerarium-2026-11-04.sqlite',
    ]);
    expect(snaps.latestDay()).toBe('2026-11-04');
  });
});

describe('going back to the version before', () => {
  const THEN = {
    list: `
      SELECT a.id, a.connection_id, c.kind AS source_kind, a.name, a.kind, a.owner, a.currency,
             a.include_in_net_worth, a.owner_confirmed, b.minor, b.currency AS balance_currency, b.as_of
      FROM accounts a
      JOIN connections c ON c.id = a.connection_id
      LEFT JOIN balances b ON b.account_id = a.id
        AND b.as_of = (SELECT MAX(as_of) FROM balances WHERE account_id = a.id)
      ORDER BY c.kind, a.kind, a.name`,
    add: `
      INSERT INTO accounts (id, connection_id, external_id, name, kind, currency, created_at, owner_confirmed)
      VALUES (?, ?, ?, ?, ?, ?, ?, 0)`,
    reports: 'SELECT report_json FROM weekly_reports ORDER BY week_end DESC LIMIT ?',
    Report: WeeklyReport.omit({ madeFrom: true, updatedOn: true }),
  };

  it('leaves a database that version reads and adds to with its own queries', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'aerarium-back-'));
    const db = installedAt(openDb(dir), new Date('2026-11-01T12:00:00Z'));
    const t = testApp({ fakeProviders: true, db });
    await t.call('POST', '/api/dev/fake/connect');
    await t.scheduler.tick();
    t.advance(20 * 3_600_000);
    await t.scheduler.tick();
    const synced = t.accounts.list();
    expect(synced.length).toBeGreaterThan(0);
    const { gone } = t.accounts.noteWhoIsThere(
      synced[0]!.connectionId,
      new Set(),
      true,
      t.clock().toISOString(),
    );
    expect(gone).toHaveLength(synced.length);
    db.close();

    const back = new DatabaseSync(join(dir, 'aerarium.sqlite'));
    const list = () =>
      back.prepare(THEN.list).all() as unknown as { name: string; minor: number | null }[];
    expect(list().map((a) => [a.name, a.minor])).toEqual(
      synced.map((a) => [a.name, a.balance?.minor ?? null]),
    );
    back
      .prepare(THEN.add)
      .run('new', 'manual', 'new', 'Example savings', 'savings', 'GBP', '2026-11-02T08:00:00Z');
    expect(list()).toHaveLength(synced.length + 1);
    const rows = back.prepare(THEN.reports).all(10) as unknown as { report_json: string }[];
    expect(rows.map((r) => THEN.Report.parse(JSON.parse(r.report_json)).weekEnd)).toEqual([
      '2026-11-01',
    ]);
    back.close();
  });
});

describe('health and snapshots', () => {
  it('turns the app amber when the nightly copy is over two days old, not on a fresh install', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'aerarium-snaph-'));
    const t = testApp({ snapshotsDir: dir });
    await t.scheduler.tick();
    expect(t.healthReport().app.state).toBe('ok');
    t.advance(11.5 * 3_600_000);
    await t.scheduler.tick();
    expect(t.healthReport().app).toMatchObject({ state: 'ok', lastSnapshotDay: '2026-11-01' });
    t.advance(71 * 3_600_000);
    await t.scheduler.tick();
    expect(t.healthReport().app).toMatchObject({
      state: 'warn',
      reasons: [{ code: 'snapshot-stale', lastDay: '2026-11-01' }],
    });
  });
});
