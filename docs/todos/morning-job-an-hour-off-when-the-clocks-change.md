---
title: The morning job runs an hour off on the two nights the clocks change
kind: todo
area: platform
priority: low
status: done 2026-12-12 (wave F pack F5, ADR 240 section 5: the aim is computed in the device's zone; red-first tests for both Europe/London change dates; not seen on a phone)
updated: 2026-12-12
---

# The morning job runs an hour off on the two nights the clocks change

**Fixed in wave F, pack F5** ([ADR 240](../adr/0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
section 5; the account is in [Periodic jobs](../features/periodic-jobs.md#wall-clock-durations-across-a-clock-change)).

`MorningWorker.untilMorning` and `untilNextMorningAfterARun` (`app/.../jobs/MorningWorker.kt`) took a `LocalDateTime` and returned
`Duration.between(now, next)`, the wall-clock gap. `PeriodicJob.rearm` hands that to WorkManager as an initial delay, which waits
in real time. Across a clock change the two differ by an hour.

Shown 2026-12-12 with a copy of `untilNextMorningAfterARun` and `Europe/London` (a throwaway Java file, not committed), and seen
red in `MorningWorkerTest` against the old code the same day:

| Ran at | Armed for | Fired at | Wanted |
|---|---|---|---|
| Sat 28 Mar 2026 07:31 (clocks go forward overnight) | 23 h 59 min | Sun 29 Mar 08:30 BST | 07:30 |
| Sat 24 Oct 2026 07:31 (clocks go back overnight) | 23 h 59 min | Sun 25 Oct 06:30 GMT | 07:30 |
| Sat 7 Nov 2026 07:31 | 23 h 59 min | Sun 8 Nov 07:30 | 07:30 |

The fix takes a `ZonedDateTime` and computes the gap between instants. Not examined: the other periodic jobs, which are plain
intervals and do not aim at a time of day.
