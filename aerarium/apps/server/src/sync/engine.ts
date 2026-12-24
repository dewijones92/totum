import { transaction, type Db } from '../store/db.ts';
import type { AccountsStore } from '../store/accounts.ts';
import type { ConnectionRecord, ConnectionsStore } from '../store/connections.ts';
import type { TransactionsStore } from '../store/transactions.ts';
import type { Connector, SyncResult } from '../connectors/types.ts';
import type { Logger } from '../log.ts';
import { londonDay, minor } from '@aerarium/shared';

export interface SyncEngineDeps {
  db: Db;
  accounts: AccountsStore;
  connections: ConnectionsStore;
  transactions: TransactionsStore;
  connectors: ReadonlyMap<string, Connector>;
  log: Logger;
  clock: () => Date;
  onRunSucceeded?: (connectionId: string, runStartedAt: string) => Promise<void>;
}

export type RunOutcome =
  | { kind: 'ok'; accountsSeen: number; transactionsAdded: number }
  | { kind: 'failed'; error: string }
  | { kind: 'busy' }
  | { kind: 'no-connector' };

const describe = (error: unknown): string =>
  error instanceof Error ? error.message : String(error);

export class SyncEngine {
  private readonly inFlight = new Set<string>();

  constructor(private readonly deps: SyncEngineDeps) {}

  isRunning(connectionId: string): boolean {
    return this.inFlight.has(connectionId);
  }

  connectorFor(c: ConnectionRecord): Connector | undefined {
    return this.deps.connectors.get(c.kind);
  }

  async run(connection: ConnectionRecord, reason: string): Promise<RunOutcome> {
    const { log, connections, clock } = this.deps;
    const connector = this.connectorFor(connection);
    if (!connector) {
      log.warn(
        { connection: connection.id, kind: connection.kind, reason },
        'dewidebug sync skipped: no connector for this kind',
      );
      return { kind: 'no-connector' };
    }
    if (this.inFlight.has(connection.id)) {
      log.info({ connection: connection.id, reason }, 'dewidebug sync skipped: already running');
      return { kind: 'busy' };
    }
    this.inFlight.add(connection.id);
    const runStartedAt = clock().toISOString();
    const runId = connections.startRun(connection.id, runStartedAt);
    const started = performance.now();
    log.info(
      { connection: connection.id, kind: connection.kind, label: connection.label, runId, reason },
      'dewidebug sync started',
    );
    try {
      const result = await connector.sync(connection, clock());
      const now = clock().toISOString();
      const { home, added, seen } = transaction(this.deps.db, () => {
        const into = this.homeOf(connection, connector, result);
        return { home: into, ...this.store(into, result, now) };
      });
      connections.finishRun(
        runId,
        {
          outcome: 'ok',
          accountsSeen: seen,
          transactionsAdded: added,
          error: null,
          warning: result.warnings?.join('; ') ?? null,
        },
        now,
      );
      log.info(
        {
          connection: home.id,
          runId,
          accounts: seen,
          transactionsFetched: result.transactions.length,
          transactionsAdded: added,
          consentExpiresAt: result.consentExpiresAt ?? connection.consentExpiresAt,
          ms: Math.round(performance.now() - started),
        },
        'dewidebug sync finished',
      );
      try {
        await this.deps.onRunSucceeded?.(home.id, runStartedAt);
      } catch (error) {
        log.error({ connection: connection.id, err: error }, 'dewidebug after-sync checks failed');
      }
      return { kind: 'ok', accountsSeen: seen, transactionsAdded: added };
    } catch (error) {
      const message = describe(error);
      connections.finishRun(
        runId,
        { outcome: 'failed', accountsSeen: 0, transactionsAdded: 0, error: message },
        clock().toISOString(),
      );
      log.error(
        {
          connection: connection.id,
          runId,
          err: error,
          ms: Math.round(performance.now() - started),
        },
        'dewidebug sync failed',
      );
      return { kind: 'failed', error: message };
    } finally {
      this.inFlight.delete(connection.id);
    }
  }

  private homeOf(
    connection: ConnectionRecord,
    connector: Connector,
    result: SyncResult,
  ): ConnectionRecord {
    const { accounts, connections, log } = this.deps;
    if (!connections.get(connection.id)) throw new Error('Disconnected while it was syncing');
    const owns = (id: string) =>
      result.accounts.some((a) => accounts.idFor(id, a.externalId) !== null);
    if (!connector.oneConnectionPerAccount || owns(connection.id)) return connection;
    const known = connections.list().find((c) => c.kind === connection.kind && owns(c.id));
    if (!known) return connection;
    connections.handOver(connection.id, known.id);
    log.info(
      { added: connection.id, kept: known.id },
      'dewidebug this account was connected already: its new key moved to the old connection',
    );
    return known;
  }

  private store(
    connection: ConnectionRecord,
    result: SyncResult,
    now: string,
  ): { added: number; seen: number } {
    const { accounts, connections, transactions, log } = this.deps;
    const today = londonDay(new Date(now));
    const ids = new Map<string, string>();
    for (const a of result.accounts) {
      if (a.closed && accounts.idFor(connection.id, a.externalId) === null) continue;
      const id = accounts.upsert(
        {
          connectionId: connection.id,
          externalId: a.externalId,
          name: a.name,
          kind: a.kind,
          currency: a.currency,
        },
        now,
      );
      ids.set(a.externalId, id);
      if (a.balance) {
        const asOf = a.balance.asOf > today ? today : a.balance.asOf;
        accounts.recordBalance(id, asOf, minor(a.balance.minor), a.currency, now);
      }
    }
    const listIsComplete = (result.warnings ?? []).length === 0;
    const { returned, gone } = accounts.noteWhoIsThere(
      connection.id,
      new Set(ids.values()),
      listIsComplete,
      now,
    );
    if (returned.length > 0 || gone.length > 0) {
      log.warn(
        { connection: connection.id, returned, gone },
        'dewidebug accounts came back or are no longer listed, so they count or stop counting',
      );
    }
    const rows = result.transactions.flatMap((t) => {
      const accountId =
        ids.get(t.accountExternalId) ?? accounts.idFor(connection.id, t.accountExternalId);
      if (!accountId) return [];
      return [
        {
          accountId,
          externalId: t.externalId,
          bookedOn: t.bookedOn,
          minor: t.minor,
          currency: t.currency,
          description: t.description,
          counterparty: t.counterparty,
        },
      ];
    });
    const added = transactions.insertNew(rows, now);
    if (
      result.consentExpiresAt !== undefined ||
      result.secrets !== undefined ||
      result.config !== undefined
    ) {
      const fresh = connections.get(connection.id) ?? connection;
      connections.update(connection.id, {
        ...(result.consentExpiresAt !== undefined
          ? { consentExpiresAt: result.consentExpiresAt }
          : {}),
        ...(result.secrets !== undefined
          ? { secrets: { ...fresh.secrets, ...result.secrets } }
          : {}),
        ...(result.config !== undefined ? { config: { ...fresh.config, ...result.config } } : {}),
      });
    }
    return { added, seen: ids.size };
  }
}
