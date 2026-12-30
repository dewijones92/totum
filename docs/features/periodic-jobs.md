---
title: Periodic jobs and their last run
kind: feature
status: built 2026-11-06; tests written in part 2026-12-12 (the last-run record, `agoOf` and the morning timing; `PeriodicJob.run`'s outcome mapping still owed)
area: platform
updated: 2026-12-30
---

> **Status correction (2026-12-12).** This said "tests to follow" for five weeks. `MorningWorkerTest` had in fact existed since the
> morning job was written (it pinned `untilMorning` and `untilNextMorningAfterARun`), so the idea list's claim that no test named the
> jobs kit was wrong about that half; the other half was right: nothing pinned `LastRun`, `LastRuns` or `agoOf`. They are covered now
> (below), and `PeriodicJob.run` is still not.

# Periodic jobs and their last run

Batch A's shared seam ([ADR 129](../adr/0129-periodic-jobs-remember-their-last-run-and-data-is-counted-from-the-uid.md)).
`PeriodicJob(name, interval, network, …, whileCharging)` (`app/.../jobs/PeriodicJob.kt`) schedules a unique periodic WorkManager job and
runs it: a start line, a `JobOutcome` (`Done(detail)`, `Failed(reason, retry)`, `Skipped(why)`) mapped to the result,
a thrown exception recorded as a failure, cancellation rethrown. `LastRuns` (`LastRun.kt`) persists per job when it
last ran, whether it succeeded, a detail line and when it last succeeded; `Context.agoText` is the one formatter for
"2 days ago".

| Job (unique name) | Worker | Every | Network | Records |
|---|---|---|---|---|
| `new-content-refresh` | `NewContentWorker` | 6 h | connected | "3 new", how many had their alerts off, how many sources could not be read, or why it failed (retry) |
| `new-uploads` | `NewUploadsWorker` | 2 h | unmetered | "3 new", how many sources could not be read, and after refreshing 🧘 Long ones how many are ready (skipped under instrumentation; nothing when the system stopped it part way, since 25 Dec 2026), see [long-ones](long-ones.md) |
| `group-news` | `GroupNewsWorker` | 60 min | connected | "3 new" (a video in two groups counts once) and how many members could not be read (skipped under instrumentation) |
| `queue-tidy` | `QueueTidyWorker` | 7 days | none | what moved, see [queue-tidy-up](queue-tidy-up.md) |
| `backup-check` | `BackupCheckWorker` | 7 days | connected | which copy read, or why not, see [backup-checked](backup-checked.md) |
| `trip-mode` | `TripWorker` | 15 min | unmetered | one trip pass while a trip is armed ("12 of 18 on the phone"), skipped otherwise, see [trip-mode](trip-mode.md) |
| `saved-pictures` | `SavedPicturesWorker` | 2 h | unmetered | how many downloaded items have a saved picture (skipped under instrumentation), see [saved-pictures](saved-pictures.md) |
| `labels` | `LabelsWorker` | 60 min | unmetered, on the charger, battery not low | why it stopped, how many watch pages are noted, and what the night brought (skipped while Totum is used, and under instrumentation), see [labels](labels.md) |

The three older workers kept their unique names, intervals and constraints, so existing scheduled work is kept.

## What Totum looks for by itself

Four checks run in the background and show nothing while they do ([ADR 108](../adr/0108-consistent-everywhere-and-its-recorded-exceptions.md)):
new content, new uploads, group news and saved pictures (`BackgroundCheck`). Settings, under "🔎 What Totum looks for by itself", has one line for
each, all made by `lastLookLine`: "last looked 2 hours ago: 3 new", "not looked yet", or "❌ failed 6 hours ago" and why; then "📶 It waits for Wi-Fi"
for the two that need it, while the phone is on mobile data. The labels say it in their own row, because they have a switch.

The time is that of the last look, whoever asked for it. New uploads and group news also look when the app opens, and "Check for new content now" is the
same check as the one every six hours, so these write their result down too (`LastRuns.note`). A look on opening that fails is only logged. When the check itself ran in the last ten minutes and the look
on opening finds nothing new, it is only logged as well (`LastRuns.lookedOnOpening`): Android may have started the app for that very check, and "nothing new" would hide its "3 new".

## Diagnostics

`jobs` lines: `<name> scheduled every N min`, `<name> starting (every N min, last ran …)`, `<name> skipped: …`,
`<name> threw`, and `dewidebug <name> succeeded|FAILED: <detail> [previous=… lastSucceeded=…]` on every recorded run.

## Adding a job

A `PeriodicJob` constant, a worker whose `doWork` is `JOB.run(container.lastRuns) { … }`, one `schedule` line in
`TotumApplication`, and a row that reads `LastRuns.observe(name)`.

## Tests

Written (JVM, `app/src/test/.../jobs/`):

- `LastRunTest`: the stored text is four fields in a fixed order with `-1` for "never succeeded" (the stored format is pinned
  as `100|true|-1|ok`); a detail holding `|` (also leading, trailing and alone) comes back whole, because `decoded` splits into at
  most four parts; an empty detail round trips; damaged or older text (too few fields, a non-number, `yes`, `True`, an empty
  field) reads as no run rather than throwing.
- `LastRunsTest`, over `InMemoryLastRunStore` and a fixed clock: a success records its time as the last success; a failure
  keeps the previous success's time, through several failures in a row; a failure with no success before it has never
  succeeded; a success after failures moves it; jobs are independent; a new `LastRuns` over the same store reads back what the
  old one wrote; an undecodable stored value is ignored without hiding the others; `observe` gives the latest record; a look on opening does
  not write over what the job found a moment ago, counts ten minutes later, and counts at once when it finds something or after a failure.
- `NewUploadsWorkerTest` (in `uploads/`): a run stopped while the channels are read, or while the long ones are chosen, is
  recorded as nothing at all (it used to say "ok"); an ordinary failure of either still ends as done.
- `BackgroundCheckTest`: every check counts in the same words; each end of the check for new content has its own; a skipped check leaves
  the last one standing.
- `TheChecksSayWhenTheyLastLookedTest` (instrumented): the lines in Settings, before the first look, after one that found something, after one that
  failed and on mobile data, and that nothing is cut off with the largest letters.
- `AgoOfTest`: 59.999 s is just now, 1 min, 59 min, 59 min 59.999 s, 1 h, 23 h, 23 h 59 min 59.999 s, 1 day, 2 days; counts round
  down; a time in the future reads as just now.
- `AJobWaitsForTheChargerTest` (instrumented): with `whileCharging` a job does not run on the battery, and runs once the phone is plugged in.
- `MorningWorkerTest` (the original four, plus three): the one-hour "too soon" rule at exactly 06:30:00 and a second either side;
  07:29:59 and 07:30:01; and every minute of a day, where both the first run and the re-armed run land on 07:30, the first run is
  ahead and within a day, and the re-armed one is at least an hour and at most 25 hours away.

Still owed: `PeriodicJob.run`'s outcome mapping (done, failed with and without retry, skipped, thrown, cancelled). It needs
`TotumApplication.warmEngineAfterLaunch` and WorkManager's `Result`, which a plain JVM test does not give it.

Found while writing them: the morning timing counted wall-clock time and ignored a clock change overnight; fixed 2026-12-12, see
[below](#wall-clock-durations-across-a-clock-change).

### Wall-clock durations across a clock change

`Duration.between(now, next)` on two `LocalDateTime`s is the wall-clock gap, and WorkManager waits that long in real time. Checked
2026-12-12 by running a copy of `untilNextMorningAfterARun` in `Europe/London` (a throwaway Java file, not committed): a run at
07:31 on Saturday 28 March 2026 (clocks go forward overnight) re-armed for 23 h 59 min and fired at **08:30** on the Sunday; a run
at 07:31 on Saturday 24 October 2026 (clocks go back) fired at **06:30**; an ordinary day fired at 07:30.

**Fixed 2026-12-12 (wave F pack F5, [ADR 240](../adr/0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
section 5).** `untilMorning` and `untilNextMorningAfterARun` take a `ZonedDateTime` (the device's zone, `ZonedDateTime.now()`),
work out 07:30 on a local date in that zone and take the gap between the two instants, so the delay WorkManager waits is real
time and the run lands on 07:30 local on both change nights. `MorningWorkerTest` has the three cases (forward night, back night,
a first run armed the evening before either) and one armed inside the repeated hour. The three change-night tests were seen red
on the old code first (`expected 07:30+01:00 but was 08:30+01:00`, `expected 07:30Z but was 06:30Z`). Each arming logs
`morning job aimed ...: 07:30 in <zone>, so it fires at <local time> [now= delay=]`. Not seen on a phone. Zones whose clocks
change at 07:30 would have their 07:30 moved by `ZonedDateTime`'s gap rule, which no zone the phone is in does today.
