---
title: Android's record of why the process ended is read at every start, and an unexpected end is reported
kind: adr
status: accepted
updated: 2026-12-22
---

# 252. Android's record of why the process ended is read at every start, and an unexpected end is reported

- Status: Accepted
- Date: 2026-12-22
- Extends: [ADR 159](0159-a-crash-screen-and-a-state-dump-for-every-report.md) (the crash report and its seam),
  [ADR 206](0206-diagnostics-reach-the-pi-on-their-own-when-there-is-signal.md) (the background drain),
  [ADR 234](0234-a-feature-proves-itself-on-its-first-use-and-the-stats-page-reports-play-quality-and-tv-time.md) (first use),
  [ADR 238](0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md)
  (the kept ring)
- Source: Dewi, 22 Dec 2026, on diagnostics report `20261222T061227-8b0d508b`: *"those crashes this morning, can you sort them
  out?"*. Reading Android's exit record was the orchestrator's brief; which ends count as unexpected, the marker, the report's
  shape, the bounds and the 5 s delay are the builder's call, open to change; reporting low memory only while noticeable is the
  orchestrator's call, the same day.

## Context

The report came from the Pixel 7 (Android API 37, v0.1.1217 = `afe6231`). The process restarted four times in eight minutes (new
pids at 06:06:27, 06:08:19, 06:10:01 and 06:11:46). The logcat crash buffer held no Java crash for 22 Dec and our crash handler
wrote nothing, so the deaths were not uncaught JVM exceptions. The state block said `systemAvail=285MB lowMemory=false`, heap 59 of
256 MB, native heap 72 MB. Each death came 60 to 80 s after a channel check started (ADR 253).

What ended the process could have been a native crash, an ANR, the low-memory killer, the freezer or something else, and the
report could not say which: **the app never read Android's own record of why its process ended**
(`ActivityManager.getHistoricalProcessExitReasons`, `ApplicationExitInfo`, API 30). This ADR does not claim a cause for the 22 Dec
deaths; it makes the next report able to.

## Decision

### Read at every start, off the main thread

- `installCrashReporting` (the start-up seam that already installs the crash handler) launches the read on the app scope on
  `Dispatchers.IO`, 5 s after start, so `TotumApplication.onCreate` has finished and the trail saved by the dying process
  (`EventTail`, the `[before restart]` lines) is back in `Breadcrumbs` before a report is built.
- Under instrumentation nothing is read and the state block says why (`exits.lastRead = not read: a test run is driving this
  process`). An emulator reads and logs as a phone does; its reports are not sent by themselves (the uploader's own emulator guard).
- `readProcessExits` (`app/…/diagnostics/ProcessExitsReader.kt`) is the only Android code: it lists the records
  (`getHistoricalProcessExitReasons(packageName, 0, 0)`), maps each to a plain `ProcessExit` and opens a trace only when asked.
  Every decision is in `ProcessExits`, `ExitReasons` and `ExitTraces` (`:core:data`, `data/diagnostics/`), pure JVM and tested.

### A marker, so each end is handled once

- The marker is the newest handled end's timestamp and the pids that ended in that millisecond
  (`files/process-exit-marker.txt`, `<timestampMs>;<pid>,<pid>`). A record is new when it ended later, or in the same millisecond
  with a pid not in the marker.
- **No marker** (the first start of a build with this change) means every record Android still holds is handled, so the first
  report after the update can still explain the 22 Dec deaths if Android kept them. How many records Android keeps, and for how
  long, is the platform's choice and was not checked on API 37.
- The marker moves only after the report is written (or when nothing needed one). If the report cannot be written, the marker
  stays and the next start tries again; a process that dies between writing the report and saving the marker sends that report
  twice, which was preferred to losing it.

### One line per end, in words

Each new end is one `[exits]` line (a kept tag, 12 hours): when it ended and how long before this read, the pid and process name,
the reason in words, Android's description, the status in words (`signal N` for a signal, `exit code N` for an own exit), the
importance in words (on screen, a foreground service, perceptible, cached …), pss and rss in MB, and the handling decision with its
reason. Never an enum or class name: R8 renames them.

### Which ends are unexpected

| Android's reason (code) | Handling |
|---|---|
| unknown (0), signalled (2), native crash (5), ANR (6), failed while starting (7), excessive resource use (9), a dependency died (12), the freezer (14), and any code this build does not know | **reported** |
| low memory (3) and other (13), while the process was perceptible or more important (importance 230 or lower: on screen, a foreground service, visible, playing sound) | **reported** |
| low memory (3) and other (13), while in a background service, cached or lower | logged only: Android ended a process nobody could notice |
| a Java crash (4) | logged as already reported: `CrashReporter`'s handler writes that report, so it is not sent twice |
| the app ended itself (1), a permission changed (8), the person stopped it (10), the user was stopped (11), the package changed (15), the app was updated (16) | logged only |

Low memory and other are one rule (`ExitReasons.REPORTED_ONLY_WHEN_NOTICEABLE`, the same importance test): Android kills cached
and background processes for memory in normal use, so reporting those would send ends nobody noticed. The orchestrator's call
(22 Dec 2026, amending the builder's first version, which reported low memory at any importance). A low-memory end the person
could notice is still reported, and every one, reported or not, has its `[exits]` line and its place in `exits.recent`, so a
report can still show a run of background low-memory kills.

### One report per start, through the existing seam

- All the unexpected ends found at one start go in **one** report, written by `CrashReporter.writeReport` (the one report writer,
  now with an `about` block for the kind's own fields) as kind `exit`. So it carries everything a crash report does (the trail,
  the `[before restart]` lines, the state block, vitals, logcat, flight recorder) and goes through `DiagnosticsStore` and the
  uploader's drain like any other: `reportWritten("exit")` queues the background drain. There is no second report path.
- Its `exception` is `process ended: <the newest end's reason in words>` and its `message` Android's description, so the sink's
  index groups exit reports by reason. Its `note` lists every end; `exits` holds each one's fields (`endedAt`, `reason`,
  `reasonCode`, `description`, `status`, `importance`, `importanceCode`, `pssKb`, `rssKb`, `process`, `pid`, `handling`, `trace`).
- **Traces:** for the newest three reported ends, `getTraceInputStream()` is read up to 256 KiB and cut to 20,000 characters. An
  ANR trace is text and is kept as text. A native crash's trace is a tombstone in protobuf form, so only its readable runs of six
  or more characters are kept (the abort message, library and function names). Each excerpt says when it was cut or when Android
  kept no trace.
- **No state dump** follows an exit report (`exit` is not in `STATE_KINDS`): the state would be the new process's, not the one
  that ended, and the trail already carries the dying process's last lines.

### The state block and first use

- `exits.lastRead`: when it was read, how many records Android holds, how many were new, whether it was the first read on this
  install, and how many were reported (with the report's file name), already reported and logged only.
- `exits.recent`: the newest eight records Android holds, each with its time, reason, importance, pss and rss, status, pid,
  description and handling, so every report can answer "why did it die last time?".
- `FirstUses.Feature.PROCESS_EXIT_READ`: the first read on a phone that found a new record.
- The memory line in a report (`memory`) and the channel check's lines use one describer, `memoryNow` (`diagnostics/MemoryNow.kt`,
  moved out of `CrashReporter`): heap used and max, **native heap** (new) and the system's available memory and low-memory flag.

## Alternatives not taken

- **One report per end.** The first read on a phone with a long history would send up to the whole record at once; one report per
  start carries the same detail.
- **Treating "other" or low memory as unexpected whatever the importance.** Android uses both for routine tidying of cached and
  background processes. (Low memory at any importance was the first version of this ADR, the same day.)
- **`setProcessStateSummary`.** Android can store a few bytes the app chose with the record of how its process ended (for example
  "channel check 150 of 400"). It would tie an end to what the process was doing; not done here, listed under follow-ups.

## Consequences

- The next report after a death says what Android recorded about it, and every report's state block lists the recent ends.
- An exit report reaches the sink as kind `exit`; the sink stores any kind, and its index groups it by the `exception` text.
- The first start after this change may send one report listing several old ends.
- Not covered by a test: `readProcessExits` and `CrashReporter.reportExits` (they need Android's `ApplicationExitInfo` and a real
  `Context`; the JVM tests cover every decision they hand to). Not seen on a phone yet.

## Tests

`:core:data` `ProcessExitsTest` (16: the first read handles everything in one report, a later read only what is newer, nothing new
sends nothing, two ends in one millisecond, the Java crash, force stop and update are not reported, the exact unexpected set, "other"
by importance, low memory reported while noticeable and only logged when in the background or cached, the line in words with no enum names, traces for the newest three only, a failed write keeps the marker, the state
block's per-item detail, not reading says why, the first use, the marker file) and `ExitTracesTest` (5: text kept, a tombstone's
strings, cut and said, the read limit said, no trace said).
