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
  shape and the bounds are the builder's call, open to change; reporting low memory and the freezer only while noticeable is the
  orchestrator's call, the same day, as are the fixes from the Opus review of the branch (no delay, the marker as a set, the
  Java-crash check, no tombstone strings).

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

- `installCrashReporting` (the start-up seam that already installs the crash handler) launches the read on the app scope
  (`Dispatchers.Main`, not immediate) and does it in `Dispatchers.IO`. With no delay: the launch runs once
  `TotumApplication.onCreate` has returned, so the trail saved by the dying process (`EventTail`, the `[before restart]` lines,
  restored synchronously just after `installCrashReporting`) is back in `Breadcrumbs` before a report is built, and a crash loop
  shorter than a few seconds is still read. (The first version waited 5 s; the review's call, the same day.)
- Under instrumentation nothing is read and the state block says why (`exits.lastRead = not read: a test run is driving this
  process`). An emulator reads and logs as a phone does; its reports are not sent by themselves (the uploader's own emulator guard).
- `readProcessExits` (`app/…/diagnostics/ProcessExitsReader.kt`) is the only Android code: it lists the records
  (`getHistoricalProcessExitReasons(packageName, 0, 0)`), maps each to a plain `ProcessExit` and opens a trace only when asked.
  Every decision is in `ProcessExits`, `ExitReasons` and `ExitTraces` (`:core:data`, `data/diagnostics/`), pure JVM and tested.

### A marker, so each end is handled once

- The marker is the set of handled ends, each its end time and pid (`files/process-exit-marker.txt`, one `<timestampMs><TAB><pid>`
  line each). A record is new when its (time, pid) is not in the set. After a read the set is replaced by every record Android
  then holds, so it is as long as Android's own list (it keeps a bounded number per app; how many on API 37 was not checked).
  Not a high-water mark: a clock that jumps back stamps a later end with an earlier time, which a high-water mark would skip
  (the review's finding, fixed the same day).
- **No marker** (the first start of a build with this change) means every record Android still holds is handled, so the first
  report after the update can still explain the 22 Dec deaths if Android kept them. How many records Android keeps, and for how
  long, is the platform's choice and was not checked on API 37.
- The marker moves only after the report is written (or when nothing needed one). If the report cannot be written, the marker
  stays and the next start tries again; a process that dies between writing the report and saving the marker sends that report
  twice, which was preferred to losing it.
- **An exit report never pushes out another report** (CodeRabbit's review of PR #85). The pending store keeps at most 50
  reports and 40 MB, and an ordinary write drops the oldest to make room, with its receipt, before the home server has them.
  An exit report is written by `DiagnosticsStore.writeWithoutDisplacing` instead: when 50 reports are already waiting, or this
  one would take them past 40 MB (reports older than the 14-day cap not counted, as the next prune drops them anyway), it is
  not written, the store says why in one `diagnostics` warning (`the exit report not written, so that no report still waiting is
  dropped for it: …`), and the marker stays, so a later start tries again. It does not prune when it writes. If Android drops
  those records before the phone drains, they are lost; that is the trade the review asked for (a crash or a person's report
  outranks a record of an end). Once written, an exit report can still be dropped by a later ordinary write like any other,
  said by the existing `dropped report … without sending it` line; its ends stay in every later report's `exits.recent`.

### One line per end, in words

Each new end is one `[exits]` line (a kept tag, 12 hours): when it ended and how long before this read, the pid and process name,
the reason in words, Android's description, the status in words (`signal N` for a signal, `exit code N` for an own exit), the
importance in words (on screen, a foreground service, perceptible, cached …), pss and rss in MB, and the handling decision with its
reason. Never an enum or class name: R8 renames them.

### Which ends are unexpected

| Android's reason (code) | Handling |
|---|---|
| unknown (0), signalled (2), native crash (5), ANR (6), failed while starting (7), excessive resource use (9), a dependency died (12), and any code this build does not know | **reported** |
| low memory (3), other (13) and the freezer (14), while the process was perceptible or more important (importance 230 or lower: on screen, a foreground service, visible, playing sound) | **reported** |
| low memory (3), other (13) and the freezer (14), while in a background service, cached or lower | logged only: Android ended a process nobody could notice |
| a Java crash (4) that our handler noted reporting (same pid, the death at most 10 minutes after the note, never before it) | logged as already reported, so it is not sent twice |
| a Java crash (4) with no such note | **reported**: the handler did not get a report out (it failed, or the process died first) |
| the app ended itself (1), a permission changed (8), the person stopped it (10: a swipe away from Recents, force stop, clear data), the user was stopped (11), the package changed (15), the app was updated (16) | logged only |

Low memory, other and the freezer are one rule (`ExitReasons.REPORTED_ONLY_WHEN_NOTICEABLE`, the same importance test): Android
kills cached and background processes for memory, tidying or while frozen in normal use, so reporting those would send ends
nobody noticed. The orchestrator's call (22 Dec 2026: low memory amending the builder's first version, which reported it at any
importance; the freezer after the review). One the person could notice is still reported, and every end, reported or not, has its
`[exits]` line and its place in `exits.recent`, so a report can still show a run of background kills.

A swipe away from Recents is reason 10 with the hidden sub-reason `SUBREASON_REMOVE_TASK` (read in the API 37 source of
`ApplicationExitInfo`), so it is logged only. The Java-crash note is written by `CrashReporter`'s handler once its report file is
written (`files/reported-crashes.txt`, `<pid><TAB><epochMs>`, the newest 32), and read through `ReportedCrashes`; writing and
reading it are synchronized, so two threads crashing at once do not lose a note. The match is one-sided and keyed on the pid
(`ReportedCrashes.DEATH_WITHIN_MS`): the note comes first and the death up to 10 minutes later, because the "keeps stopping"
dialog can hold a crashed process alive for a while. (The first version matched within 60 s either side, which a slow dialog would
miss and so report the crash twice.)

### One report per start, through the existing seam

- All the unexpected ends found at one start go in **one** report, built by `CrashReporter.buildReport` (the one report
  builder, with an `about` block for the kind's own fields) as kind `exit`, and written as the section above says. So it carries everything a crash report does (the trail,
  the `[before restart]` lines, the state block, vitals, logcat, flight recorder) and goes through `DiagnosticsStore` and the
  uploader's drain like any other: `reportWritten("exit")` queues the background drain. There is no second report path.
- Its `exception` is `process ended: <the newest end's reason in words>` and its `message` Android's description, so the sink's
  index groups exit reports by reason. Its `note` lists every end; `exits` holds each one's fields (`endedAt`, `reason`,
  `reasonCode`, `description`, `status`, `importance`, `importanceCode`, `pssKb`, `rssKb`, `process`, `pid`, `handling`, `trace`).
- **Traces:** for the newest three reported ends, `getTraceInputStream()` is read up to 256 KiB. A text trace (an ANR's) goes
  through the report redactor (`reportRedactorFor`: the shared `ReportRedactor` with the home-server token, the Prowlarr key and
  the home hosts, ADRs 140 and 159) and is then cut to 20,000 characters. Android's description goes through the same redactor,
  in the report, the state block and the `[exits]` line alike.
  **A native crash's trace is never read** (`ExitTraces.neverRead`, by reason 5), whatever its bytes look like, and the excerpt
  says why. Any other **binary trace is not included** either: a native crash's is a tombstone in protobuf form, which carries raw memory dumps and
  registers, where a token can sit; the excerpt says so and its size. (The first version kept its readable runs of six or more
  characters; the review showed a memory dump holding `X-Totum-Token: …` would leave the phone that way. Parsing only the abort
  message, signal and backtrace from the protobuf was not done: the schema could not be checked here against a real tombstone.)
  Each excerpt says when it was cut or when Android kept no trace.
- **No state dump** follows an exit report (`exit` is not in `STATE_KINDS`): the state would be the new process's, not the one
  that ended, and the trail already carries the dying process's last lines.

### The state block and first use

- `exits.lastRead`: when it was read, how many records Android holds, how many were new, whether it was the first read on this
  install, and how many were reported (with the report's file name), already reported and logged only. While the exit report
  is being built it already says this read (`reported=N in the report being written now`), so the report carries its own read
  and `exits.recent` (before the review it said `not read yet in this process`). A report that was not written counts nothing
  as reported, here and in the first use: `reported=0 (N to report NOT written; the next start tries again)`.
- `exits.recent`: the newest eight records Android holds, each with its time, reason, importance, pss and rss, status, pid,
  description and handling, so every report can answer "why did it die last time?".
- `FirstUses.Feature.PROCESS_EXIT_READ`: the first read on a phone that found a new record.
- The memory line in a report (`memory`) and the channel check's lines use one describer, `memoryNow` (`diagnostics/MemoryNow.kt`,
  moved out of `CrashReporter`), which starts from `:core:data`'s `jvmHeapNow` (heap used and max) and adds **native heap** (new)
  and the system's available memory and low-memory flag.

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
- Not covered by a test: `readProcessExits`, `CrashReporter.reportExits` and the handler's crash note (they need Android's
  `ApplicationExitInfo`, a real `Context` or a real crash; the JVM tests cover every decision they hand to). Not seen on a phone
  yet, so whether a native crash's trace ever reads as text, and how many records Android keeps, are unconfirmed.

## Tests

`:core:data` `ProcessExitsTest` (26: the first read handles everything in one report, a later read only what is newer, nothing new
sends nothing, two ends in one millisecond, an end stamped earlier after a clock jump, a reported Java crash, force stop and update
not reported, a Java crash with no report from our handler sent, a swipe away logged only, the exact unexpected set, "other", low
memory and the freezer by importance, the line in words with no enum names, traces for the newest three only, a failed write keeps
the marker, the state block's per-item detail, not reading says why, the first use, the reported-crashes file, the marker file) and
`ExitTracesTest` (6: text kept, nothing from a tombstone and so no token from its memory, a text trace redacted, cut and said, the
read limit said, no trace said). Seen red against the first version: the clock jump, the unreported Java crash, the freezer, the
swipe-away wording, the tombstone token and the text redaction. Seen red after the second review: a crash note five minutes
before the death did not cover it; the `[exits]` line carried a bearer token from Android's description; a native crash's trace
was read. Seen red after CodeRabbit's review: the exit report's own state block said `not read yet in this process`; a report
that was not written still counted all 4 as reported. `:app` `DiagnosticsStoreWriteTest` (3 new, red against a write that
prunes: with 50 reports waiting, or 40 MB less 10 bytes, the exit report was written, `expected null`; with room it is written
and nothing is dropped).
