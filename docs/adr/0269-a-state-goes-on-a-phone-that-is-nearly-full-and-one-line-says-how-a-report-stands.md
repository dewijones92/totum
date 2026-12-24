---
title: A state goes on a phone that is nearly full, and one line says how a report stands
kind: adr
status: accepted
updated: 2026-12-24
---

# 269. A state goes on a phone that is nearly full, and one line says how a report stands

- Status: Accepted
- Date: 2026-12-24
- Extends: [ADR 266](0266-a-state-dump-is-written-a-row-at-a-time-gives-way-and-is-not-tried-for-ever.md). Its rule 3 (wait and
  stop on Android's `lowMemory` flag) is replaced by the rule below. Everything else in it stands.
- Changes the wording of [ADR 206](0206-diagnostics-reach-the-pi-on-their-own-when-there-is-signal.md)
- Source: the first report from a phone with ADR 266. Dewi asked why it was not sending; how it is fixed is Claude's call.

## Context

The report itself was accepted in under a second. Its state took three tries and two and a half minutes, and Settings showed
three lines that disagreed: "Report sent", "1 report is still waiting to send its state" and "Report saved. The phone is low on
memory, so its state waits".

- **The reading was the big part.** The Java heap grew by about 105 MB while the lists were read, before the first row was
  written. ADR 266's memory test began after the reading, so it could not see that.
- **The flag is ordinary.** The phone (8 GB) had 132, 176 and 208 MB available with `lowMemory` set, 245 and 262 MB without it,
  and 612 to 684 MB when it was quiet. In Android's source `lowMemory` is `availMem < threshold` for any phone, because the two
  levels it takes the middle of are the same one. It is the point where Android begins to clear away apps nobody sees, which
  is everyday life on a full phone.
- **Each stop threw everything away**, and the next try read it all again 30 to 60 seconds later.

## Decision

1. **Reading keeps only what a state shows.** Usage events are handed over one at a time (`StatsLog.each`) and only the newest
   3,000 listens and 200 of each other kind are ever held (`UsageFacts`). Screen on and off events, which no state shows, are
   passed over without being decoded. Saved places are read once and not twice. What a state holds, and its notes about what was
   left out, did not change. Each list is a stage of its own in the build's log line, with the heap after it and the memory
   it asked for.
2. **How much the phone has decides, not the flag** (`MemoryRule`). Android's own line is `MemoryInfo.threshold`, 216 MB on
   that phone.

   | | Gives way below | Begins with | On that phone |
   |---|---|---|---|
   | A tap, or a report a person wrote | a quarter of the line | that and 64 MB | 54 and 118 MB |
   | A crash report, or anything else in the background | half the line | that and 64 MB | 108 and 172 MB |

   64 MB is what one build is allowed. The one measured below took 54 MB, both heaps together. The quarter and the half are a
   judgement. A person is waiting for theirs, and the app they are looking at is the last one Android ends; a background build
   must not be what pushes another app out. A person's reports are also built before the others.
3. **A build that takes more than 160 MB for itself is stopped, however much the phone has.** That is finding 349, where the
   app went to hundreds of MB. It is two and a half times what a build is allowed, and rubbish is cleared before the build is
   blamed. If it passes the limit again within 5 seconds of a clearing that had helped, it stands still until
   it may clear again. It counts as one of the report's five attempts, because the build is at fault and not the phone.
4. **Work is not thrown away.** A build begins only with room for a whole one. If memory then dips, it first clears its
   own rubbish and looks again: a build that stands still asks for nothing, so nothing else would clear it. If that is not
   enough it stands still where it is, for at most 20 seconds, and goes on. It clears at most once in 5 seconds, because a
   collection is work for the whole app and a phone can hover at the floor for thousands of rows; in between it only stands
   still, and clears again as soon as it may. So a build never stops beside rubbish it has not tried to clear: 20 seconds of
   standing still hold a clearing within the first 5. Android may get the freed pages back a few seconds after a collection
   and not at once, and the rest of the 20 seconds covers that. If it does have to stop, no retry for ten minutes begins unless the
   phone has the whole line and 64 MB (280 MB there). Checking costs nothing: nothing is read before the check. A tap may
   always try.
5. **One line, and it is true** (`ReportStatus`). A report that the Pi has is "sent", and only its extra details "follow". Why
   the details wait is kept apart from why a report waits (`WaitingReports.detailsWhy`), so memory is never given as a reason
   that a report waits. Settings and the crash screen show the same line; the toast says "✅ Report sent. 📤 Extra details are on
   their way". When they are there: "✅ Report and details sent". When they were given up: "⚠️ The extra details could not be
   added". The phone remembers what became of the newest report that brings details, by name, so an older report's details never
   speak for it. A newest report that was refused earlier is still called refused, also while an older one waits for its details.
   A tap that finds nothing left to send says "✅ No report is left to send", unless what became of the newest is known.
   With no signal the details "follow by themselves when there's signal". The notice for a late report no longer says the
   same thing in its title and its text.
6. **A dump says how the builds went.** The last five builds and the last time none was begun are kept, also the failed ones,
   and are in the next dump (`builds`, its last field, with the numbers of the build that wrote it) and in the next report's
   state block (`stateDump.earlier`, `stateDump.notBegun`). Each line has the memory available at the start, at least and at the
   end, and Android's line.

## Consequences

- **Measured like for like on the CI emulator**: the made-up library of the same size, in a real database file with real usage
  files.

  | | Java heap | Native heap | Time | Most Java heap added while reading |
  |---|---|---|---|---|
  | Before (run 51652760199) | 23 → 57 MB | 47 → 65 MB | 6.4 s | 27 MB |
  | After (run 51650200355) | 23 → 58 MB | 47 → 66 MB | 8.1 s | 29 MB |

  **So decision 1 did not lower the peak at this size.** Reading asks for about 70 MB in passing, nearly all of it for turning
  7,400 lines of the usage log into events, and that is as true after as before. What decision 1 gives is a bound on what is
  held as the log grows, and it only ever grows. The 105 MB on the phone, from a log of the same length, was therefore very
  probably rubbish not yet collected, which a phone with a larger heap lets lie for longer. That is why decision 4 clears it.
  `StateDumpMemoryTest` now covers the reading and fails above 60 MB more Java heap or 40 MB more native heap.
- **The 160 MB counts what the whole app allocates meanwhile**, music and loading lists too, because Android gives no figure for
  one thread. So other work can stop a good build. That costs one of the five attempts, the details stay owed, and the next try
  measures from where the app then stands. Only a report that uses all five goes without them, and the line then says so.
- A dump has one more field at its end, `builds`. `load-state.sh` and the crash server read by name, so nothing there changes.
- While a build stands still it keeps what it has read, up to 20 seconds. That is the price of not reading it twice.
- Every full read of the usage log now names its reader in the log. By reading the code, two features read all of it twice in
  one go: an Ask question and the morning picks (your taste, then what you have). Which one did it at the time of the report
  is not known; the next log says. It is left alone here.

## Not verified

- No build has been measured on a phone with this. The next report carries the numbers.
- That clearing the rubbish gives a real phone its memory back at once. The tests use a stand-in. The log line `the state build
  cleared its rubbish at …` has the heap and the memory available before and after.
- That 54 and 108 MB are the right floors. They come from one phone's figures.
