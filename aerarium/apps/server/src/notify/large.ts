import { addDays, findTransfers, londonDay } from '@aerarium/shared';
import { z } from 'zod';
import type { Logger } from '../log.ts';
import type { AccountsStore } from '../store/accounts.ts';
import type { SettingsStore } from '../store/settings.ts';
import type { TransactionsStore } from '../store/transactions.ts';
import type { Outbox } from './outbox.ts';
import { describeLarge } from './watchers.ts';

const CHECKED_TO = 'large-checked-to';
const HOUR = 3_600_000;
const HOLD = 24 * HOUR;

export class LargeTransactions {
  constructor(
    private readonly d: {
      accounts: AccountsStore;
      transactions: TransactionsStore;
      settings: SettingsStore;
      outbox: Outbox;
      log: Logger;
      thresholdMinor: number;
    },
  ) {}

  private checkedTo(): string | null {
    return z.iso.datetime().nullable().catch(null).parse(this.d.settings.get(CHECKED_TO));
  }

  startFrom(now: Date): void {
    if (this.checkedTo() === null) this.d.settings.set(CHECKED_TO, now.toISOString());
  }

  check(now: Date): number {
    const { accounts, transactions, settings, outbox, log, thresholdMinor } = this.d;
    const from = this.checkedTo() ?? now.toISOString();
    const to = new Date(now.getTime() - HOLD).toISOString();
    if (to <= from) return 0;
    const held = transactions
      .storedBetween(from, to, thresholdMinor)
      .filter((t) => t.bookedOn >= addDays(londonDay(new Date(t.createdAt)), -7));
    if (held.length === 0) {
      if (Date.parse(to) - Date.parse(from) >= HOUR) settings.set(CHECKED_TO, to);
      return 0;
    }
    const first = held.map((t) => t.bookedOn).sort()[0] ?? londonDay(now);
    const transfers = findTransfers(
      transactions.list({ since: addDays(first, -7), limit: 50_000 }),
    );
    const names = new Map(accounts.list().map((a) => [a.id, a.name]));
    const large = held.filter((t) => !transfers.has(t.id));
    for (const t of large) {
      const text = describeLarge({ ...t, accountName: names.get(t.accountId) ?? '—' });
      outbox.post(`large:${t.id}`, text, now);
    }
    settings.set(CHECKED_TO, to);
    log.info(
      { from, to, held: held.length, transfers: held.length - large.length, thresholdMinor },
      'dewidebug large transactions stored a day ago checked: transfers stay quiet',
    );
    return large.length;
  }
}
