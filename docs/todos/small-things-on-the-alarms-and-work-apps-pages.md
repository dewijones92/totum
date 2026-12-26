---
title: Small things on the alarms, work apps and phone use pages
kind: todo
status: done 2026-12-26 (ADR 23 amended)
priority: low
updated: 2026-12-26
---

# Small things on the alarms, work apps and phone use pages

**Done 2026-12-26.** All six were real, the work apps line too. Two things came out otherwise than written below: "Turn on" does not
offer the ones that were on last, because alarms are switched off one at a time and all but the last would be forgotten
([ADR 23](../adr/0023-pinned-notifications-alert-silently.md), amended); and the grid under "When you listen" had the same
squeeze as the chart, so its last hours were missing on a narrow screen. What follows is how they were found.

Found on 2026-12-25 by reading the code and looking at pictures; none stops an alarm. See
[daily-alarms](../features/daily-alarms.md), [work-apps-quiet-hours](../features/work-apps-quiet-hours.md) and
[phone-use](../features/phone-use.md).

- **The board's "Turn on" switches on every alarm, also one that was off on purpose.** `DailyAlarmReceiver` sets `enabled` on the
  whole list. It matters a little more once an alarm switched on after its last ask is set for today without asking. Cure (as
  done): with one alarm switch it on, with several open the page.
- **Deleting every alarm brings "Pick up time" back**, switched off, after a restart: an empty list is read as "never set up"
  (`DailyAlarmController`, `ifEmpty`). Cure: remember that the first alarm was made, as the seeds are.
- **"Rings in …" on the quick alarm page stands still** while the page is open. Cure: the ticking clock the bedtime page uses.
- **The work apps page left open past a boundary seems to keep its old line** ("on until 17:30" at 17:31). To be checked first.
  Cure: the same ticking clock.
- **The labels under the phone use charts break in two on a narrow screen**: "03" stands as "0" above "3" (`BarChart` in
  `StatsCharts.kt`, seen 320 pixels wide in the picture `phone-use-average`). Cure: fewer labels, each as wide as its words need.
- **Sunday's circle is squeezed to a strip on a narrow screen**, so it is hard to see and to tap (the day row in `AlarmCard.kt`,
  seen 320 pixels wide in the picture `reminder-day-switched-off`). Cure: let the seven circles share the width, or wrap.
