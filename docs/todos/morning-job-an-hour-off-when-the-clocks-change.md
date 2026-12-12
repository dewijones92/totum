---
title: The morning job runs an hour off on the two nights the clocks change
kind: todo
area: platform
priority: low
status: open 2026-12-12 (found writing the jobs kit's tests, wave F pack F3; shown by a copy of the function in Europe/London, not seen on a phone; not fixed)
updated: 2026-12-12
---

# The morning job runs an hour off on the two nights the clocks change

`MorningWorker.untilMorning` and `untilNextMorningAfterARun` (`app/.../jobs/MorningWorker.kt`) take a `LocalDateTime` and return
`Duration.between(now, next)`, the wall-clock gap. `PeriodicJob.rearm` hands that to WorkManager as an initial delay, which waits
in real time. Across a clock change the two differ by an hour.

Shown 2026-12-12 with a copy of `untilNextMorningAfterARun` and `Europe/London` (a throwaway Java file, not committed):

| Ran at | Armed for | Fires at | Wanted |
|---|---|---|---|
| Sat 28 Mar 2026 07:31 (clocks go forward overnight) | 23 h 59 min | Sun 29 Mar 08:30 BST | 07:30 |
| Sat 24 Oct 2026 07:31 (clocks go back overnight) | 23 h 59 min | Sun 25 Oct 06:30 GMT | 07:30 |
| Sat 7 Nov 2026 07:31 | 23 h 59 min | Sun 8 Nov 07:30 | 07:30 |

The job re-arms itself after every run, so the next day is right again: one morning an hour late and one an hour early, a year.

Fix, if wanted: take a `ZonedDateTime` (or a `Clock` and a `ZoneId`) and compute the gap between instants, then add the two cases
above to `MorningWorkerTest` (they would fail on the current code). It changes something shipped, so it is Dewi's call, and it is
cheap to leave: nothing is lost, the digest simply arrives at a different hour twice a year.

Not examined: the other periodic jobs, which are plain intervals and do not aim at a time of day.
