---
title: Small things on the alarms and work apps pages
kind: todo
status: open 2026-12-25
priority: low
updated: 2026-12-25
---

# Small things on the alarms and work apps pages

Found by reading the code on 2026-12-25; none stops an alarm. See [daily-alarms](../features/daily-alarms.md) and
[work-apps-quiet-hours](../features/work-apps-quiet-hours.md).

- **The board's "Turn on" switches on every alarm, also one that was off on purpose.** `DailyAlarmReceiver` sets `enabled` on the
  whole list. It matters a little more once an alarm switched on after its last ask is set for today without asking. Cure:
  offer the ones that were on last, or open the page.
- **Deleting every alarm brings "Pick up time" back**, switched off, after a restart: an empty list is read as "never set up"
  (`DailyAlarmController`, `ifEmpty`). Cure: remember that the first alarm was made, as the seeds are.
- **"Rings in …" on the quick alarm page stands still** while the page is open. Cure: the ticking clock the bedtime page uses.
- **The work apps page left open past a boundary seems to keep its old line** ("on until 17:30" at 17:31). To be checked first.
  Cure: the same ticking clock.
