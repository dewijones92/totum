---
title: A state dump is written a row at a time, gives way to the phone, and is not tried for ever
kind: adr
status: accepted
updated: 2026-12-24
---

# 266. A state dump is written a row at a time, gives way to the phone, and is not tried for ever

- Status: Accepted
- Date: 2026-12-24
- Extends: [ADR 159](0159-a-crash-screen-and-a-state-dump-for-every-report.md) (the state dump),
  [ADR 206](0206-diagnostics-reach-the-pi-on-their-own-when-there-is-signal.md) (one drain, the saved state)
- Keeps the rule of [ADR 263](0263-a-report-goes-in-parts-and-goes-on-from-where-it-stopped.md): only a dump that could not be
  gathered counts towards a report's five attempts, never a bad link
- Related: [ADR 252](0252-android-s-record-of-why-the-process-ended-is-read-at-every-start-and-an-unexpected-end-is-reported.md) (Android's record of why the app ended)
- Source: finding 349. Dewi asked for the fix; how it is done is Claude's call.

## Context

After a report is accepted the phone builds a state dump. For a library of about 6,900 queued items, 1,640 subscriptions,
800 downloads and 2,400 listens that took 22 to 60 seconds. In one sample the native heap went from 64 to 391 MB and the Java
heap from 62 to 161 MB. One 60-second build was stopped just as it finished, and its result was thrown away. Android's
low-memory killer ended the app the same day, very probably during such builds; the records do not prove it.

Read from the code, the work was:

- **Every string met about 15 regular expressions**, and the state part went through them twice. On Android each match attempt
  makes a matcher with native memory that is freed only by a later garbage collection, so millions of them pile up. This is the
  likeliest cause of the native growth. It is inferred from the code and from the numbers below, not from a native heap profile.
- **Everything was whole in memory at once:** the state's tree, the backup's tree and its pretty-printed text, the two joined,
  and a cleaned copy of all of it.
- **Work that grew with the square of the library:** every hidden title was looked for in every event and stat line, after
  sorting the titles again for each line, and every row was compared with every member of every group.

## Decision

**What is in a dump does not change. How it is built does.**

1. **A row at a time.** `StateDump.build` makes, cleans and writes one row into gzip before it makes the next (`JsonStream`,
   `StateScrubber`). A field that is not one of the long lists, also one that somebody adds later, is written whole, so
   nothing can be left out by forgetting it here.
2. **A rule runs only on a text it could match.** Each redaction rule says what a text must hold (`Needs`): an `@`, a `:` or
   `=`, one of its words. `TextGlance` looks once over the text and rules out the rest. It errs towards running a rule: any
   letter outside ASCII makes every word test pass, because Android matches `K` (the kelvin sign) as `k` and the JVM does not.
   A rule that changed the text makes the next rules look afresh. The rules themselves are untouched.
3. **It gives way.** A build has its own thread at background priority, one build at a time. It waits up to 30 seconds while
   `ActivityManager.MemoryInfo.lowMemory` is set, looks at that flag ten times a second while it runs, and stops at the next
   row if it is set. A state that was not built for lack of memory stays owed and **does not count** towards the five
   attempts, so a person's own report gets its state in the end (the existing seven days still hold). The reason shown is
   `WaitReason.LOW_MEMORY`. `onTrimMemory` is not used: since Android 14 the "running low" levels are not delivered.
   "Send my state" keeps nothing owed, so there the person is told that memory is the reason (`StateSend.LowMemory`).
4. **A finished build is kept.** The build belongs to the app, not to the pass that asked (`SharedBuild`). When the pass is
   stopped the build has 10 more seconds; then it stops at the next row. If it finishes it is saved, and the next pass sends it.
   A pass that asks meanwhile gets the same build.
5. **Two builds the app did not live through are enough, on the one counter there is.** `StateBuildJournal` notes on disk that
   a build began, for which reports, and the stage it reached. If the next process finds that note, the build counts as **three
   of the five attempts** of each of those reports (`Receipt.stateAttempts`), because it cost the person the app. So two use
   them up, and so does one with two ordinary failures. The report then goes without its state, the log says so, and the next
   report's state block does too (`stateDump.sentWithout`). A state that is already saved is still sent. Any process end counts,
   also an app update or a restart of the phone, because the note cannot tell them apart. The worst that can do is cost a
   report its state.
6. **It measures itself.** One log line and `stateDump.last` in the state block give the time and processor time of each
   stage, and the Java and native heap before and at most.

## Consequences

- Measured on the CI emulator (API 35, x86_64) with a made-up library of the same size (`LargeLibrary`), sampled every 20 ms:

  | | Time | Native heap | Java heap |
  |---|---|---|---|
  | Old code (run 51585587021) | 81.8 s | 64 to 2,256 MB | 26 to 185 MB |
  | New code (run 51595737848) | 9.2 s | 52 to 75 MB | 25 to 58 MB |

  The two texts have the same SHA-256 (`e380dfc1…f34b`), once the field ADR 262 added to every progress entry in between is
  taken out. The Java figures include objects that are already dead and not yet collected. The aim was under 50 MB more in
  all; the two heaps together grew by at most 56 MB. The test calls `StateDump.build` itself, so it does not include reading
  the library from the database, nor the background thread's lower priority.
- The queue is still in a dump twice, once in the backup (to restore) and once in the state (to read). Changing that would
  change what `load-state.sh` and the crash server read.
- A background thread mostly runs on the phone's small cores, so a build can take longer by the clock than the same work did
  before. The per-stage processor time in the log tells the two apart.
- **What else does the same heavy work.** An Ask snapshot uses the same row maker and the same redactor, so it gets the cheaper
  matching and lookups, but it still builds its whole tree and does not wait for memory. `AskStateSource.resolve` builds a
  whole cleaned state only to look up a few items. A backup makes its whole text at once, without redaction. None of these is
  changed here.

## Not verified

- No build has been measured on a phone. The first report after this ships carries the numbers.
- That the low-memory killer ended the app because of these builds.
