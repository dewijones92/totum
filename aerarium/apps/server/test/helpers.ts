import { pino } from 'pino';
import { SecretBox } from '../src/secret-box.ts';
import { openMemoryDb, type Db } from '../src/store/db.ts';
import { wire } from '../src/wire.ts';
import type { Connector } from '../src/connectors/types.ts';
import type { EnableBankingClient } from '../src/connectors/enable-banking.ts';
import type { FetchLike } from '../src/http/read-only.ts';
import type { Notifier } from '../src/notify/notifier.ts';

export function installedAt(db: Db, now: Date): Db {
  db.prepare("UPDATE connections SET created_at = ? WHERE id = 'manual'").run(now.toISOString());
  return db;
}

export function testApp(
  opts: {
    db?: Db;
    ownerEmail?: string;
    ip?: string;
    fakeProviders?: boolean;
    connectors?: Connector[];
    enableBanking?: { client: EnableBankingClient; maxConsentDays: number };
    publicUrl?: string;
    monzoFetch?: FetchLike;
    notifier?: Notifier;
    snapshotsDir?: string;
    now?: () => Date;
    healthReaderOrigin?: string;
  } = {},
) {
  let current = new Date('2026-11-01T12:00:00Z');
  const clock = opts.now ?? (() => current);
  const db = opts.db ?? installedAt(openMemoryDb(), clock());
  const w = wire({
    db,
    secrets: SecretBox.ephemeral(),
    databaseFile: null,
    log: pino({ level: 'silent' }),
    version: 'test',
    trustedCidrs: ['172.21.0.0/16'],
    ownerEmail: opts.ownerEmail ?? '',
    fakeProviders: opts.fakeProviders ?? false,
    manualStaleDays: 90,
    ...(opts.healthReaderOrigin ? { healthReaderOrigin: opts.healthReaderOrigin } : {}),
    ...(opts.connectors ? { connectors: opts.connectors } : {}),
    ...(opts.enableBanking ? { enableBanking: opts.enableBanking } : {}),
    ...(opts.publicUrl ? { publicUrl: opts.publicUrl } : {}),
    ...(opts.monzoFetch ? { monzoFetch: opts.monzoFetch } : {}),
    ...(opts.notifier ? { notifier: opts.notifier } : {}),
    ...(opts.snapshotsDir ? { snapshotsDir: opts.snapshotsDir } : {}),
    clock,
    remoteAddress: () => opts.ip ?? '172.21.0.5',
  });
  const call = async (method: string, path: string, body?: unknown) => {
    const res = await w.app.request(path, {
      method,
      headers: { 'content-type': 'application/json' },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });
    const text = await res.text();
    return { status: res.status, body: text ? (JSON.parse(text) as unknown) : null };
  };
  return {
    ...w,
    db,
    call,
    advance: (ms: number) => {
      current = new Date(current.getTime() + ms);
    },
    clock,
  };
}
