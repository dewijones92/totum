import { z } from 'zod';
import type { Logger } from '../log.ts';
import type { SettingsStore } from '../store/settings.ts';
import type { Notifier } from './notifier.ts';

const OUTBOX = 'outbox';

const Letter = z.object({ key: z.string(), text: z.string(), since: z.string() });
type Letter = z.infer<typeof Letter>;

export class Outbox {
  constructor(private readonly d: { settings: SettingsStore; notifier: Notifier; log: Logger }) {}

  waiting(): Letter[] {
    return z.array(Letter).catch([]).parse(this.d.settings.get(OUTBOX));
  }

  post(key: string, text: string, now: Date): void {
    const waiting = this.waiting();
    if (waiting.some((l) => l.key === key)) return;
    this.d.settings.set(OUTBOX, [...waiting, { key, text, since: now.toISOString() }]);
  }

  async flush(): Promise<number> {
    let sent = 0;
    for (const letter of this.waiting()) {
      if (!(await this.d.notifier.send(letter.text, letter.key))) {
        this.d.log.warn(
          { key: letter.key, since: letter.since, waiting: this.waiting().length },
          'dewidebug message not delivered, kept and tried again next tick',
        );
        break;
      }
      this.d.settings.set(
        OUTBOX,
        this.waiting().filter((l) => l.key !== letter.key),
      );
      sent++;
    }
    return sent;
  }
}
