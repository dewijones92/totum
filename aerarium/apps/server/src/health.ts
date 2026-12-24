import { statSync } from 'node:fs';
import {
  judgeConnection,
  judgeManual,
  judgeScheduler,
  worst,
  type HealthReport,
  type HealthState,
} from '@aerarium/shared';
import { z } from 'zod';
import type { AccountsStore } from './store/accounts.ts';
import type { ConnectionsStore } from './store/connections.ts';
import type { SyncEngine } from './sync/engine.ts';

export interface HealthDeps {
  accounts: AccountsStore;
  connections: ConnectionsStore;
  engine: SyncEngine;
  version: string;
  schedulerLastTickAt: () => string | null;
  databaseFile: string | null;
  manualStaleDays: number;
  lastSnapshotDay?: () => string | null;
}

export function buildHealthReport(d: HealthDeps, now: Date): HealthReport {
  const accounts = d.accounts.list();
  const countedTwice = d.accounts.countedTwice();
  const sources = d.connections.synced().map((c) => {
    const connector = d.engine.connectorFor(c);
    const lastRun = d.connections.lastRun(c.id);
    const lastOkAt = d.connections.lastOkAt(c.id);
    const judged = judgeConnection(
      {
        lastRun,
        lastOkAt,
        consentExpiresAt: c.consentExpiresAt,
        createdAt: c.createdAt,
        everyHours: connector?.everyHours ?? 24,
        approvalAskedAt: z
          .string()
          .nullable()
          .catch(null)
          .parse(c.config['approvalAskedAt'] ?? null),
        missing: accounts.flatMap((a) =>
          a.connectionId === c.id && a.includeInNetWorth && a.missingSince
            ? [{ name: a.name, since: a.missingSince }]
            : [],
        ),
        countedTwice: countedTwice.filter((x) => x.connectionId === c.id),
      },
      now,
    );
    return {
      connectionId: c.id,
      label: c.label,
      kind: c.kind,
      ...judged,
      lastOkAt,
      consentExpiresAt: c.consentExpiresAt,
      lastRun,
    };
  });
  const manual = accounts
    .filter((a) => a.sourceKind === 'manual')
    .map((a) => ({
      accountId: a.id,
      name: a.name,
      asOf: a.balanceAsOf,
      ...judgeManual(a.balanceAsOf, now, d.manualStaleDays),
    }));
  const scheduler = judgeScheduler(d.schedulerLastTickAt(), now);
  let databaseBytes = 0;
  if (d.databaseFile) {
    try {
      databaseBytes = statSync(d.databaseFile).size;
    } catch {
      databaseBytes = 0;
    }
  }
  const snapshotDay = d.lastSnapshotDay ? d.lastSnapshotDay() : null;
  const installedAt = Math.min(
    ...d.connections.list().map((c) => Date.parse(c.createdAt)),
    now.getTime(),
  );
  const lastCopyAt = snapshotDay ? Date.parse(`${snapshotDay}T23:59:59Z`) : installedAt;
  const snapshotStale =
    d.lastSnapshotDay !== undefined &&
    now.getTime() - Math.max(lastCopyAt, installedAt) > 2 * 86_400_000;
  const appState = snapshotStale && scheduler.state === 'ok' ? 'warn' : scheduler.state;
  const appReasons =
    snapshotStale && scheduler.state === 'ok'
      ? [{ code: 'snapshot-stale' as const, lastDay: snapshotDay }]
      : scheduler.reasons;
  const app = {
    state: appState,
    reasons: appReasons,
    version: d.version,
    schedulerLastTickAt: d.schedulerLastTickAt(),
    databaseBytes,
    lastSnapshotDay: snapshotDay,
  };
  const states: HealthState[] = [
    ...sources.map((s) => s.state),
    ...manual.map((m) => m.state),
    app.state,
  ];
  return { overall: worst(states), sources, manual, app };
}
