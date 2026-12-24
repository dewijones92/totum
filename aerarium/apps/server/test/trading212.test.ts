import { describe, expect, it } from 'vitest';
import { pino } from 'pino';
import { Trading212Connector, TRADING212_ALLOWED } from '../src/connectors/trading212.ts';
import { ReadOnlyHttp, ReadOnlyViolation } from '../src/http/read-only.ts';
import type { ConnectionRecord } from '../src/store/connections.ts';
import type { HealthReport } from '@aerarium/shared';
import { testApp } from './helpers.ts';

const log = pino({ level: 'silent' });
const conn: ConnectionRecord = {
  id: 'c',
  kind: 'trading212',
  label: 'Example ISA',
  createdAt: '2026-11-01T00:00:00Z',
  consentExpiresAt: null,
  config: { accountKind: 'isa-stocks', accountName: 'Example ISA' },
  secrets: { keyId: 'id', secret: 'sec' },
};

function fakeT212(calls: { method: string; url: string; auth: string | null }[]) {
  return (url: string, init: RequestInit) => {
    const headers = init.headers as Record<string, string>;
    calls.push({ method: init.method ?? 'GET', url, auth: headers['authorization'] ?? null });
    const u = new URL(url);
    let body: unknown;
    if (u.pathname.endsWith('/equity/account/summary')) {
      body = { id: 42, currency: 'GBP', totalValue: 12345.678, cash: {}, investments: {} };
    } else if (u.searchParams.get('cursor') === '2') {
      body = {
        items: [
          {
            type: 'WITHDRAW',
            amount: 50,
            currency: 'GBP',
            reference: 'r2',
            dateTime: '2026-09-01T10:00:00Z',
          },
        ],
        nextPagePath: null,
      };
    } else {
      body = {
        items: [
          {
            type: 'DEPOSIT',
            amount: 1000,
            currency: 'GBP',
            reference: 'r1',
            dateTime: '2026-10-10T08:00:00Z',
          },
        ],
        nextPagePath: '/api/v0/history/transactions?limit=50&cursor=2',
      };
    }
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }));
  };
}

describe('Trading212Connector', () => {
  it('reads the value and every page of deposits, with Basic auth', async () => {
    const calls: { method: string; url: string; auth: string | null }[] = [];
    const r = await new Trading212Connector(log, fakeT212(calls)).sync(
      conn,
      new Date('2026-11-01T12:00:00Z'),
    );
    expect(r.accounts).toEqual([
      {
        externalId: 't212-42',
        name: 'Example ISA',
        kind: 'isa-stocks',
        currency: 'GBP',
        balance: { minor: 1_234_568, asOf: '2026-11-01' },
      },
    ]);
    expect(r.transactions.map((t) => [t.externalId, t.minor, t.bookedOn])).toEqual([
      ['r1', 100_000, '2026-10-10'],
      ['r2', -5_000, '2026-09-01'],
    ]);
    expect(calls.every((c) => c.method === 'GET')).toBe(true);
    expect(calls[0]!.auth).toBe(`Basic ${Buffer.from('id:sec').toString('base64')}`);
  });

  it('dates the value and a deposit just after midnight in summer by the day in London', async () => {
    const late = (url: string) =>
      Promise.resolve(
        new Response(
          JSON.stringify(
            url.includes('/summary')
              ? { id: 42, currency: 'GBP', totalValue: 1 }
              : {
                  items: [
                    {
                      type: 'DEPOSIT',
                      amount: 1,
                      reference: 'r1',
                      dateTime: '2026-07-01T23:10:00.000Z',
                    },
                  ],
                },
          ),
        ),
      );
    const r = await new Trading212Connector(log, late).sync(conn, new Date('2026-07-01T23:20:00Z'));
    expect(r.transactions[0]!.bookedOn).toBe('2026-07-02');
    expect(r.accounts[0]!.balance?.asOf).toBe('2026-07-02');
  });

  it('says so when there was more history than it reads', async () => {
    const all = await new Trading212Connector(log, fakeT212([])).sync(conn, new Date());
    expect(all.warnings).toBeUndefined();
    const cut = await new Trading212Connector(log, fakeT212([]), 1).sync(conn, new Date());
    expect(cut.warnings).toEqual([
      expect.stringMatching(/^Example ISA: only the newest 1 deposits and withdrawals were read/),
    ]);
  });

  it('turns a rate limit into a readable error carrying Retry-After', async () => {
    const tooMany = () =>
      Promise.resolve(new Response('slow down', { status: 429, headers: { 'retry-after': '50' } }));
    await expect(
      new Trading212Connector(log, tooMany).sync(conn, new Date()),
    ).rejects.toMatchObject({
      status: 429,
      retryAfterSeconds: 50,
      message: expect.stringContaining('Trading 212 answered HTTP 429') as unknown,
    });
  });

  it('rejects missing credentials before calling anything', async () => {
    const calls: { method: string; url: string; auth: string | null }[] = [];
    await expect(
      new Trading212Connector(log, fakeT212(calls)).sync({ ...conn, secrets: {} }, new Date()),
    ).rejects.toThrow();
    expect(calls).toEqual([]);
  });
});

describe('read-only enforcement', () => {
  it('only ever allows GETs for Trading 212', () => {
    const methods: string[] = TRADING212_ALLOWED.map((a) => a.method);
    expect(new Set(methods)).toEqual(new Set(['GET']));
  });

  it('refuses an order or any unlisted path before a request leaves the process', async () => {
    let called = 0;
    const http = new ReadOnlyHttp({
      provider: 'Trading 212',
      allowed: TRADING212_ALLOWED,
      log,
      fetch: () => {
        called++;
        return Promise.resolve(new Response('{}'));
      },
    });
    await expect(
      http.json('POST', 'https://live.trading212.com/api/v0/equity/orders/market'),
    ).rejects.toBeInstanceOf(ReadOnlyViolation);
    await expect(
      http.json('GET', 'https://live.trading212.com/api/v0/equity/orders'),
    ).rejects.toBeInstanceOf(ReadOnlyViolation);
    await expect(
      http.json('GET', 'https://evil.example.com/api/v0/equity/account/summary'),
    ).rejects.toBeInstanceOf(ReadOnlyViolation);
    expect(called).toBe(0);
  });

  it('reports an unreachable provider as such', async () => {
    const http = new ReadOnlyHttp({
      provider: 'Trading 212',
      allowed: TRADING212_ALLOWED,
      log,
      fetch: () => Promise.reject(new Error('ECONNRESET')),
    });
    await expect(
      http.json('GET', 'https://live.trading212.com/api/v0/equity/account/summary'),
    ).rejects.toThrow('Trading 212 could not be reached: ECONNRESET');
  });
});

describe('connecting Trading 212', () => {
  it('stores the key encrypted, never returns it, and starts a first sync', async () => {
    const calls: { method: string; url: string; auth: string | null }[] = [];
    const t = testApp({ connectors: [new Trading212Connector(log, fakeT212(calls))] });
    const res = await t.call('POST', '/api/connections/trading212', {
      keyId: 'id',
      secret: 'sec',
      accountName: 'Example ISA',
    });
    expect(res.status).toBe(201);
    await new Promise((r) => setTimeout(r, 20));
    expect(calls.length).toBeGreaterThan(0);
    const conns = await t.call('GET', '/api/connections');
    expect(JSON.stringify(conns.body)).not.toContain('sec');
    expect(conns.body).toMatchObject([
      { kind: 'trading212', label: 'Example ISA', lastRun: { outcome: 'ok' } },
    ]);
  });
});

describe('adding Trading 212 again', () => {
  const settle = () => new Promise((r) => setTimeout(r, 20));
  const setUp = () => {
    const calls: { method: string; url: string; auth: string | null }[] = [];
    const t = testApp({ connectors: [new Trading212Connector(log, fakeT212(calls))] });
    const add = async (keyId: string, accountName: string) => {
      await t.call('POST', '/api/connections/trading212', { keyId, secret: 'sec', accountName });
      await settle();
    };
    return { t, calls, add };
  };

  it('moves the new key to the connection that has the account, and counts it once', async () => {
    const { t, calls, add } = setUp();
    await add('old', 'Example ISA');
    const [before] = t.connections.synced();
    const [account] = t.accounts.list();
    t.advance(24 * 3_600_000);
    await add('new', 'Example ISA again');

    expect(t.connections.synced().map((c) => [c.id, c.label, c.secrets['keyId']])).toEqual([
      [before!.id, 'Example ISA', 'new'],
    ]);
    expect(t.accounts.list().map((a) => a.id)).toEqual([account!.id]);
    expect(t.accounts.balanceHistory(account!.id).map((b) => b.asOf)).toEqual([
      '2026-11-01',
      '2026-11-02',
    ]);
    expect(t.connections.runs(before!.id, 10).map((r) => r.outcome)).toEqual(['ok', 'ok']);
    expect(t.healthReport().sources).toMatchObject([{ state: 'ok' }]);

    calls.length = 0;
    await t.engine.run(t.connections.get(before!.id)!, 'test');
    expect(calls[0]!.auth).toBe(`Basic ${Buffer.from('new:sec').toString('base64')}`);
  });

  it('keeps two copies an older version stored, and says what to do until one is not counted', async () => {
    const { t } = setUp();
    const copy = (label: string, at: string) => {
      const id = t.connections.create(
        { kind: 'trading212', label, secrets: { keyId: label, secret: 'sec' } },
        at,
      );
      const upsert = { connectionId: id, externalId: 't212-42', name: label, currency: 'GBP' };
      return { id, account: t.accounts.upsert({ ...upsert, kind: 'isa-stocks' }, at) };
    };
    const first = copy('First', '2026-10-01T00:00:00Z');
    const second = copy('Second', '2026-10-02T00:00:00Z');
    await t.scheduler.tick();
    expect(t.connections.synced()).toHaveLength(2);
    expect(t.accounts.list()).toHaveLength(2);

    const health = (await t.call('GET', '/api/health')).body as HealthReport;
    const of = (id: string, h: HealthReport) => h.sources.find((s) => s.connectionId === id);
    expect(of(first.id, health)).toMatchObject({ state: 'ok' });
    expect(of(second.id, health)).toMatchObject({
      state: 'warn',
      reasons: [{ code: 'counted-twice', name: 'Second', alsoUnder: 'First' }],
    });

    await t.call('PATCH', `/api/accounts/${first.account}`, { includeInNetWorth: false });
    expect(of(second.id, t.healthReport())).toMatchObject({ state: 'ok' });
    expect(t.accounts.list()).toHaveLength(2);
  });
});
