import type { Dashboard } from '@aerarium/shared';
import { describe, expect, it } from 'vitest';
import { pino } from 'pino';
import { MONZO_ALLOWED, MonzoApi, MonzoConnector } from '../src/connectors/monzo.ts';
import type { FetchLike } from '../src/http/read-only.ts';
import { LogOnlyNotifier } from '../src/notify/notifier.ts';
import type { ConnectionRecord } from '../src/store/connections.ts';
import { testApp } from './helpers.ts';

const log = pino({ level: 'silent' });
const now = new Date('2026-11-01T12:00:00Z');
const creds = {
  clientId: 'oauth2client_1',
  clientSecret: 'mnzconf.s3cr3t',
  redirectUrl: 'https://aerarium.example.com/api/monzo/callback',
};

interface Call {
  method: string;
  path: string;
  query: URLSearchParams;
  body: string | null;
}

function tx(i: number, extra: Record<string, unknown> = {}) {
  return {
    id: `tx_${String(i).padStart(4, '0')}`,
    created: '2026-10-01T09:00:00Z',
    amount: -100 - i,
    currency: 'GBP',
    description: `SHOP ${String(i)}`,
    merchant: { name: 'Example Shop' },
    ...extra,
  };
}

function fakeMonzo(calls: Call[], opts: { forbid?: boolean } = {}) {
  return (url: string, init: RequestInit) => {
    const u = new URL(url);
    calls.push({
      method: init.method ?? 'GET',
      path: u.pathname,
      query: u.searchParams,
      body: typeof init.body === 'string' ? init.body : null,
    });
    const ok = (b: unknown, status = 200) =>
      Promise.resolve(new Response(JSON.stringify(b), { status }));
    if (u.pathname === '/oauth2/token')
      return ok({ access_token: 'new-access', refresh_token: 'new-refresh', expires_in: 3600 });
    if (opts.forbid) return ok({ code: 'forbidden.insufficient_permissions' }, 403);
    if (u.pathname === '/accounts') {
      return ok({
        accounts: [
          { id: 'acc_1', description: 'Example current', type: 'uk_retail', currency: 'GBP' },
          { id: 'acc_old', closed: true },
        ],
      });
    }
    if (u.pathname === '/balance') return ok({ balance: 12345, currency: 'GBP' });
    if (u.pathname === '/pots') {
      return ok({
        pots: [
          { id: 'pot_1', name: 'Holiday', balance: 5000, currency: 'GBP' },
          { id: 'pot_x', name: 'Gone', balance: 0, currency: 'GBP', deleted: true },
        ],
      });
    }
    if (u.pathname === '/transactions') {
      const since = u.searchParams.get('since') ?? '';
      if (since.startsWith('tx_'))
        return ok({ transactions: [tx(100), tx(101, { decline_reason: 'INSUFFICIENT_FUNDS' })] });
      return ok({ transactions: Array.from({ length: 100 }, (_, i) => tx(i)) });
    }
    return ok({}, 404);
  };
}

const connection = (secrets: Record<string, unknown>): ConnectionRecord => ({
  id: 'm',
  kind: 'monzo',
  label: 'Monzo',
  createdAt: now.toISOString(),
  consentExpiresAt: null,
  config: {},
  secrets,
});

describe('MonzoConnector', () => {
  it('reads accounts, live pots, and pages through settled transactions', async () => {
    const calls: Call[] = [];
    const api = new MonzoApi(() => creds, log, fakeMonzo(calls));
    const r = await new MonzoConnector(api, log).sync(
      connection({ accessToken: 'a', refreshToken: 'r', expiresAt: '2026-11-02T00:00:00Z' }),
      now,
    );
    expect(r.accounts.map((a) => [a.externalId, a.kind, a.balance?.minor])).toEqual([
      ['acc_1', 'current', 12345],
      ['pot_1', 'savings', 5000],
      ['pot_x', 'savings', 0],
    ]);
    expect(r.accounts.map((a) => a.closed ?? false)).toEqual([false, false, true]);
    expect(r.transactions).toHaveLength(101);
    expect(r.transactions[0]).toMatchObject({
      externalId: 'tx_0000',
      minor: -100,
      counterparty: 'Example Shop',
      bookedOn: '2026-10-01',
    });
    const pages = calls.filter((c) => c.path === '/transactions');
    expect(pages.map((c) => c.query.get('since'))).toEqual(['2023-11-02T12:00:00.000Z', 'tx_0099']);
    expect(r.secrets).toBeUndefined();
    expect(r.config).toEqual({ syncedThrough: { acc_1: '2026-10-22T12:00:00.000Z' } });
    expect(calls.every((c) => c.method === 'GET')).toBe(true);
  });

  it('refreshes an expiring token first and hands the new one back to be stored', async () => {
    const calls: Call[] = [];
    const api = new MonzoApi(() => creds, log, fakeMonzo(calls));
    const r = await new MonzoConnector(api, log).sync(
      connection({ accessToken: 'old', refreshToken: 'r', expiresAt: '2026-11-01T12:01:00Z' }),
      now,
    );
    expect(calls[0]).toMatchObject({ method: 'POST', path: '/oauth2/token' });
    expect(new URLSearchParams(calls[0]!.body ?? '').get('grant_type')).toBe('refresh_token');
    expect(r.secrets).toEqual({
      accessToken: 'new-access',
      refreshToken: 'new-refresh',
      expiresAt: '2026-11-01T13:00:00.000Z',
    });
  });

  it('says to approve in the Monzo app when access is refused', async () => {
    const api = new MonzoApi(() => creds, log, fakeMonzo([], { forbid: true }));
    await expect(
      new MonzoConnector(api, log).sync(
        connection({ accessToken: 'a', refreshToken: 'r', expiresAt: '2026-11-02T00:00:00Z' }),
        now,
      ),
    ).rejects.toThrow(/approve Aerarium in the Monzo app/);
  });

  it('can never call a pot deposit or any write besides the token exchange', async () => {
    const methods = new Set(MONZO_ALLOWED.map((a) => `${a.method} ${a.path.source}`));
    expect([...methods].filter((m) => !m.startsWith('GET'))).toEqual(['POST ^\\/oauth2\\/token$']);
    const calls: Call[] = [];
    const api = new MonzoApi(() => creds, log, fakeMonzo(calls));
    await expect(api.http.json('POST', 'https://api.monzo.com/pots/pot_1/deposit')).rejects.toThrow(
      /read-only/,
    );
    expect(calls).toEqual([]);
  });
});

describe('Monzo routes', () => {
  it('stores the developer client sealed, signs in, and creates one connection', async () => {
    const calls: Call[] = [];
    const t = testApp({ publicUrl: 'https://aerarium.example.com', monzoFetch: fakeMonzo(calls) });
    expect((await t.call('GET', '/api/monzo/status')).body).toEqual({
      available: true,
      configured: false,
      redirectUrl: 'https://aerarium.example.com/api/monzo/callback',
    });
    await t.call('POST', '/api/monzo/credentials', {
      clientId: 'oauth2client_1',
      clientSecret: 'mnzconf.s3cr3t',
    });
    expect(JSON.stringify((await t.call('GET', '/api/monzo/status')).body)).not.toContain('s3cr3t');
    const { url } = (await t.call('POST', '/api/monzo/start')).body as { url: string };
    const u = new URL(url);
    expect(u.host).toBe('auth.monzo.com');
    expect(u.searchParams.get('client_id')).toBe('oauth2client_1');
    const state = u.searchParams.get('state')!;
    const res = await t.app.request(`/api/monzo/callback?code=abc&state=${state}`);
    expect(res.headers.get('location')).toMatch(
      /^\/connections\?connected=Monzo&renewed=0&approve=monzo&id=/,
    );
    const exchange = new URLSearchParams(calls.find((c) => c.path === '/oauth2/token')!.body ?? '');
    expect(exchange.get('grant_type')).toBe('authorization_code');
    expect(exchange.get('redirect_uri')).toBe('https://aerarium.example.com/api/monzo/callback');
    expect(t.connections.synced().map((c) => c.kind)).toEqual(['monzo']);
    const replay = await t.app.request(`/api/monzo/callback?code=abc&state=${state}`);
    expect(replay.headers.get('location')).toMatch(/^\/connections\?failed=/);
  });

  const signIn = async (fetchImpl: FetchLike, notifier: LogOnlyNotifier) => {
    const t = testApp({
      publicUrl: 'https://aerarium.example.com',
      monzoFetch: fetchImpl,
      notifier,
    });
    await t.call('POST', '/api/monzo/credentials', { clientId: 'c', clientSecret: 's' });
    const back = async () => {
      const { url } = (await t.call('POST', '/api/monzo/start')).body as { url: string };
      const state = new URL(url).searchParams.get('state')!;
      const res = await t.app.request(`/api/monzo/callback?code=abc&state=${state}`);
      return res.headers.get('location') ?? '';
    };
    return { t, back };
  };

  it('sends you back to Connections with a plain sentence when Monzo fails on the way back', async () => {
    const down = () => Promise.resolve(new Response('<html>upstream 503</html>', { status: 503 }));
    const { t, back } = await signIn(down, new LogOnlyNotifier(log));
    const location = decodeURIComponent(await back());
    expect(location).toMatch(/^\/connections\?failed=Monzo did not answer as expected/);
    expect(location).not.toContain('upstream');
    expect(t.connections.synced()).toEqual([]);
  });

  it('waits a day for the approval in the Monzo app before calling it broken', async () => {
    const opts = { forbid: true };
    const notifier = new LogOnlyNotifier(log);
    const { t, back } = await signIn(fakeMonzo([], opts), notifier);
    const loud = () => notifier.sent.filter((m) => /broken|working again/.test(m));
    await back();
    await t.scheduler.tick();
    expect(t.healthReport().sources).toMatchObject([
      { state: 'warn', reasons: [{ code: 'awaiting-approval' }] },
    ]);
    expect(loud()).toEqual([]);

    t.advance(25 * 3_600_000);
    await t.scheduler.tick();
    expect(t.healthReport().sources).toMatchObject([
      { state: 'fail', reasons: [{ code: 'last-run-failed' }] },
    ]);
    expect(loud()).toHaveLength(1);

    await back();
    await t.scheduler.tick();
    expect(loud()).toHaveLength(1);
    opts.forbid = false;
    await t.engine.run(t.connections.synced()[0]!, 'approved');
    await t.scheduler.tick();
    expect(loud()).toHaveLength(2);
    expect(loud()[1]).toContain('🟢 Aerarium: Monzo is working again');
  });

  it('is unavailable without PUBLIC_URL', async () => {
    const t = testApp();
    expect((await t.call('POST', '/api/monzo/start')).status).toBe(409);
  });
});

describe('Monzo edge cases the review found', () => {
  const base = { accessToken: 'a', refreshToken: 'r', expiresAt: '2026-11-02T00:00:00Z' };
  const ok = (b: unknown, status = 200) =>
    Promise.resolve(new Response(JSON.stringify(b), { status }));

  it('saves a refreshed token at once, even when the sync then fails', async () => {
    const saved: unknown[] = [];
    const fetchFail = (url: string) => {
      const u = new URL(url);
      if (u.pathname === '/oauth2/token')
        return ok({ access_token: 'new-access', refresh_token: 'new-refresh', expires_in: 3600 });
      if (u.pathname === '/accounts')
        return ok({ accounts: [{ id: 'acc_1', description: 'Example current' }] });
      return ok({ error: 'unavailable' }, 503);
    };
    const api = new MonzoApi(() => creds, log, fetchFail);
    await expect(
      new MonzoConnector(api, log, (_id, s) => saved.push(s)).sync(
        connection({ ...base, expiresAt: '2026-11-01T12:01:00Z' }),
        now,
      ),
    ).rejects.toThrow(/503/);
    expect(saved).toEqual([
      {
        accessToken: 'new-access',
        refreshToken: 'new-refresh',
        expiresAt: '2026-11-01T13:00:00.000Z',
      },
    ]);
  });

  it('falls back to 89 days when the first sync missed the 5-minute window, and says so', async () => {
    const sinces: string[] = [];
    const fetchLate = (url: string) => {
      const u = new URL(url);
      if (u.pathname === '/accounts')
        return ok({ accounts: [{ id: 'acc_1', description: 'Example current' }] });
      if (u.pathname === '/balance') return ok({ balance: 1, currency: 'GBP' });
      if (u.pathname === '/pots') return ok({ pots: [] });
      const since = u.searchParams.get('since') ?? '';
      sinces.push(since);
      if (since < '2026-08-01') return ok({ code: 'forbidden.verification_required' }, 403);
      return ok({ transactions: [tx(1)] });
    };
    const r = await new MonzoConnector(new MonzoApi(() => creds, log, fetchLate), log).sync(
      connection(base),
      now,
    );
    expect(sinces).toEqual(['2023-11-02T12:00:00.000Z', '2026-08-04T12:00:00.000Z']);
    expect(r.transactions).toHaveLength(1);
    expect(r.warnings?.[0]).toMatch(/only the last 89 days/);
  });

  it('skips pending payments and mirrors pot moves onto the pot so they pair as transfers', async () => {
    const fetchPots = (url: string) => {
      const u = new URL(url);
      if (u.pathname === '/accounts')
        return ok({ accounts: [{ id: 'acc_1', description: 'Example current' }] });
      if (u.pathname === '/balance') return ok({ balance: 1, currency: 'GBP' });
      if (u.pathname === '/pots')
        return ok({ pots: [{ id: 'pot_1', name: 'Holiday', balance: 2000, currency: 'GBP' }] });
      return ok({
        transactions: [
          tx(1, { settled: '' }),
          tx(2, {
            amount: -2000,
            description: 'pot_1',
            merchant: null,
            metadata: { pot_id: 'pot_1' },
            settled: '2026-10-01T10:00:00Z',
          }),
        ],
      });
    };
    const r = await new MonzoConnector(new MonzoApi(() => creds, log, fetchPots), log).sync(
      connection(base),
      now,
    );
    expect(r.transactions.map((t) => [t.accountExternalId, t.externalId, t.minor])).toEqual([
      ['acc_1', 'tx_0002', -2000],
      ['pot_1', 'tx_0002:pot', 2000],
    ]);
  });
});

describe('payments just after midnight in summer', () => {
  const july = new Date('2026-07-02T08:00:00Z');
  const secrets = { accessToken: 'a', refreshToken: 'r', expiresAt: '2026-07-03T00:00:00Z' };
  const fetchOne = (url: string) => {
    const u = new URL(url);
    const body =
      u.pathname === '/accounts'
        ? { accounts: [{ id: 'acc_1', description: 'Example current' }] }
        : u.pathname === '/balance'
          ? { balance: 1, currency: 'GBP' }
          : u.pathname === '/pots'
            ? { pots: [] }
            : { transactions: [tx(1, { created: '2026-07-01T23:30:00Z' })] };
    return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }));
  };

  it('are booked on the day it was in London', async () => {
    const r = await new MonzoConnector(new MonzoApi(() => creds, log, fetchOne), log).sync(
      connection(secrets),
      july,
    );
    expect(r.transactions.map((t) => t.bookedOn)).toEqual(['2026-07-02']);
  });

  it('are not stored a second time when an older version stored them a day early', async () => {
    const t = testApp({
      now: () => july,
      connectors: [new MonzoConnector(new MonzoApi(() => creds, log, fetchOne), log)],
    });
    const id = t.connections.create(
      { kind: 'monzo', label: 'Monzo', secrets },
      '2026-07-01T00:00:00Z',
    );
    const accountId = t.accounts.upsert(
      { connectionId: id, externalId: 'acc_1', name: 'x', kind: 'current', currency: 'GBP' },
      '2026-07-01T00:00:00Z',
    );
    t.transactions.insertNew(
      [
        {
          accountId,
          externalId: 'tx_0001',
          bookedOn: '2026-07-01',
          minor: -101,
          currency: 'GBP',
          description: 'SHOP 1',
          counterparty: 'Example Shop',
        },
      ],
      '2026-07-02T00:00:00Z',
    );
    expect(await t.engine.run(t.connections.get(id)!, 'test')).toMatchObject({ kind: 'ok' });
    expect(t.transactions.list({ limit: 10 }).map((x) => x.externalId)).toEqual(['tx_0001']);
  });
});

describe('a pot deleted in the Monzo app', () => {
  const secrets = { accessToken: 'a', refreshToken: 'r', expiresAt: '2027-11-02T00:00:00Z' };
  const move = (i: number, amount: number, created: string) =>
    tx(i, { amount, created, merchant: null, metadata: { pot_id: 'pot_1' }, settled: created });

  it('ends at zero, its last move is a transfer, and one never seen is not added', async () => {
    let deleted = false;
    const fetchPot = (url: string) => {
      const { pathname } = new URL(url);
      const body =
        pathname === '/accounts'
          ? { accounts: [{ id: 'acc_1', description: 'Example current' }] }
          : pathname === '/balance'
            ? { balance: deleted ? 12_000 : 10_000, currency: 'GBP' }
            : pathname === '/pots'
              ? {
                  pots: [
                    { id: 'pot_1', name: 'Holiday', balance: 2000, currency: 'GBP', deleted },
                    { id: 'pot_0', name: 'Old', balance: 0, currency: 'GBP', deleted: true },
                  ],
                }
              : {
                  transactions: [
                    move(1, -2000, '2026-10-30T10:00:00Z'),
                    ...(deleted ? [move(2, 2000, '2026-11-01T10:00:00Z')] : []),
                  ],
                };
      return Promise.resolve(new Response(JSON.stringify(body), { status: 200 }));
    };
    const t = testApp({
      connectors: [new MonzoConnector(new MonzoApi(() => creds, log, fetchPot), log)],
    });
    const id = t.connections.create({ kind: 'monzo', label: 'Monzo', secrets }, now.toISOString());
    const worth = async () =>
      ((await t.call('GET', '/api/dashboard')).body as Dashboard).netWorth.household;

    await t.scheduler.tick();
    expect(await worth()).toBe(12_000);
    expect(t.connections.lastRun(id)).toMatchObject({ outcome: 'ok', accountsSeen: 2 });

    deleted = true;
    t.advance(7 * 3_600_000);
    await t.scheduler.tick();
    expect(await worth()).toBe(12_000);
    expect(t.accounts.list().map((a) => [a.name, a.balance?.minor, a.missingSince])).toEqual([
      ['Example current', 12_000, null],
      ['Holiday (pot)', 0, null],
    ]);
    const rows = (await t.call('GET', '/api/transactions')).body as { transfer: boolean }[];
    expect(rows.map((r) => r.transfer)).toEqual([true, true, true, true]);
    expect(t.healthReport().sources).toMatchObject([{ state: 'ok' }]);
  });
});
