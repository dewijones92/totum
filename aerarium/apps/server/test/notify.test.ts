import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { pino } from 'pino';
import type { Connector, FetchedTransaction } from '../src/connectors/types.ts';
import { LogOnlyNotifier, MatrixNotifier, type Notifier } from '../src/notify/notifier.ts';
import { diffHealth } from '../src/notify/watchers.ts';
import { testApp } from './helpers.ts';

const log = pino({ level: 'silent' });
const HOUR = 3_600_000;

describe('diffHealth', () => {
  const now = (state: 'ok' | 'warn' | 'fail') =>
    new Map([['source:a', { label: 'Example Bank', state, reason: 'HTTP 503' }]]);
  it('speaks only when something breaks or recovers, never for amber wobbles', () => {
    expect(diffHealth({ 'source:a': 'ok' }, now('fail'))).toMatchObject([
      { from: 'ok', to: 'fail' },
    ]);
    expect(diffHealth({ 'source:a': 'fail' }, now('ok'))).toMatchObject([
      { from: 'fail', to: 'ok' },
    ]);
    expect(diffHealth({ 'source:a': 'ok' }, now('warn'))).toEqual([]);
    expect(diffHealth({ 'source:a': 'fail' }, now('fail'))).toEqual([]);
    expect(diffHealth({}, now('fail'))).toMatchObject([{ from: null, to: 'fail' }]);
  });
});

describe('alerts through the scheduler', () => {
  it('sends one message when a source breaks, none while it stays broken, one when it recovers', async () => {
    const notifier = new LogOnlyNotifier(log);
    const t = testApp({ fakeProviders: true, notifier, publicUrl: 'https://aerarium.example.com' });
    const id = ((await t.call('POST', '/api/dev/fake/connect')).body as { id: string }).id;
    await t.scheduler.tick();
    const afterFirst = notifier.sent.length;
    t.fake!.failWith = 'HTTP 503 from the bank';
    for (let i = 0; i < 14; i++) {
      t.advance(HOUR);
      await t.scheduler.tick();
    }
    const broken = notifier.sent.slice(afterFirst).filter((m) => m.includes('broken'));
    expect(broken).toHaveLength(1);
    expect(broken[0]).toContain('Example Bank (fake) is broken (HTTP 503 from the bank)');
    expect(broken[0]).toContain('https://aerarium.example.com/health');
    t.fake!.failWith = null;
    await t.engine.run(t.connections.get(id)!, 'test');
    await t.scheduler.tick();
    expect(notifier.sent.filter((m) => m.includes('working again'))).toHaveLength(1);
  });

  it('flags a large new transaction once, a day after it is stored, but not old backfill', async () => {
    const notifier = new LogOnlyNotifier(log);
    const t = testApp({ fakeProviders: true, notifier, publicUrl: 'https://aerarium.example.com' });
    t.advance(4 * 24 * HOUR);
    await t.call('POST', '/api/dev/fake/connect');
    const large = () => notifier.sent.filter((m) => m.startsWith('💷'));
    for (let h = 0; h < 24; h++) {
      await t.scheduler.tick();
      t.advance(HOUR);
    }
    expect(large()).toEqual([]);
    t.advance(60_000);
    await t.scheduler.tick();
    expect(large()).toEqual([
      '💷 Aerarium: £3,000.00 into Example Bank current account: EXAMPLE EMPLOYER SALARY (2026-11-01)',
    ]);
    t.advance(7 * HOUR);
    await t.scheduler.tick();
    expect(large()).toHaveLength(1);
  });
});

describe('a large payment between your own accounts', () => {
  const move = (externalId: string, minor: number): FetchedTransaction => ({
    accountExternalId: 'acc',
    externalId,
    bookedOn: '2026-11-01',
    minor,
    currency: 'GBP',
    description: 'EXAMPLE MOVE',
    counterparty: null,
  });

  function twoBanks(notifier: Notifier) {
    const seen: Record<string, FetchedTransaction[]> = { First: [], Second: [] };
    const bank: Connector = {
      kind: 'enable-banking',
      everyHours: 6,
      retryAfterHours: 6,
      sync: (c) =>
        Promise.resolve({
          accounts: [
            {
              externalId: 'acc',
              name: `${c.label} current`,
              kind: 'current',
              currency: 'GBP',
              balance: null,
            },
          ],
          transactions: seen[c.label] ?? [],
        }),
    };
    const t = testApp({ connectors: [bank], notifier });
    for (const label of ['First', 'Second'])
      t.connections.create({ kind: 'enable-banking', label }, t.clock().toISOString());
    const hours = async (n: number) => {
      for (let h = 0; h < n; h++) {
        t.advance(HOUR);
        await t.scheduler.tick();
      }
    };
    return { seen, hours };
  }

  it('stays quiet when the other half arrives with a later sync', async () => {
    const notifier = new LogOnlyNotifier(log);
    const { seen, hours } = twoBanks(notifier);
    seen['First'] = [move('out', -90_000)];
    await hours(2);
    seen['Second'] = [move('in', 90_000)];
    await hours(40);
    expect(notifier.sent.filter((m) => m.startsWith('💷'))).toEqual([]);
  });

  it('is told once when no other half turns up, even if Matrix was down at the time', async () => {
    const sent: string[] = [];
    let up = false;
    const { seen, hours } = twoBanks({
      kind: 'matrix',
      send: (text) => {
        if (up) sent.push(text);
        return Promise.resolve(up);
      },
    });
    seen['First'] = [move('out', -90_000)];
    await hours(30);
    up = true;
    await hours(30);
    expect(sent.filter((m) => m.startsWith('💷'))).toEqual([
      '💷 Aerarium: £900.00 out of First current: EXAMPLE MOVE (2026-11-01)',
    ]);
  });
});

describe('MatrixNotifier', () => {
  it('posts the text to the room with the token from the shared credentials file', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'aerarium-matrix-'));
    const creds = join(dir, 'creds.txt');
    writeFileSync(creds, 'user: @bot:example.com\naccess_token: tok123\n');
    const seen: { url: string; init: RequestInit }[] = [];
    const n = new MatrixNotifier({
      homeserver: 'https://matrix.example.com/',
      room: '!room:example.com',
      credsFile: creds,
      log,
      fetch: (url, init) => {
        seen.push({ url, init });
        return Promise.resolve(new Response('{}', { status: 200 }));
      },
    });
    expect(await n.send('hello')).toBe(true);
    expect(seen[0]!.url).toMatch(
      /^https:\/\/matrix\.example\.com\/_matrix\/client\/v3\/rooms\/!room%3Aexample\.com\/send\/m\.room\.message\//,
    );
    expect(seen[0]!.init.method).toBe('PUT');
    expect((seen[0]!.init.headers as Record<string, string>)['authorization']).toBe(
      'Bearer tok123',
    );
    expect(JSON.parse(seen[0]!.init.body as string)).toEqual({ msgtype: 'm.text', body: 'hello' });
  });

  it('repeats a message under the same id, so Matrix itself drops a second copy', async () => {
    const creds = join(mkdtempSync(join(tmpdir(), 'aerarium-matrix-')), 'creds.txt');
    writeFileSync(creds, 'access_token: tok123\n');
    const urls: string[] = [];
    const n = new MatrixNotifier({
      homeserver: 'https://matrix.example.com',
      room: 'r',
      credsFile: creds,
      log,
      fetch: (url) => {
        urls.push(url);
        return Promise.resolve(new Response('{}'));
      },
    });
    await n.send('hello', 'weekly:2026-11-01');
    await n.send('hello', 'weekly:2026-11-01');
    await n.send('hello');
    expect(urls[0]).toMatch(/\/aerarium-weekly%3A2026-11-01$/);
    expect(urls[1]).toBe(urls[0]);
    expect(urls[2]).not.toBe(urls[0]);
  });

  it('gives up quietly and says so when the token cannot be read', async () => {
    const n = new MatrixNotifier({
      homeserver: 'https://m',
      room: 'r',
      credsFile: '/nonexistent',
      log,
    });
    expect(await n.send('x')).toBe(false);
  });
});
