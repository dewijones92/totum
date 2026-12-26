---
title: Queue positions are gapped, a Pi deck has a revision, and a target whose source keeps failing stops
kind: adr
status: accepted
updated: 2026-12-26
---

# 239. Queue positions are gapped, a Pi deck has a revision, and a target whose source keeps failing stops

- Status: Accepted
- Date: 2026-12-12 (wave F, pack F4; the number is the pack's working number and the orchestrator renumbers if it clashes)
- Extends: [ADR 226](0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md) (a queue save writes only what changed), [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (a target and its queue), [ADR 237](0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md) (a target says when it cannot reach its source), [ADR 120](0120-a-flight-recorder-and-reasons-for-every-pause.md) (a reason for every pause)

Three items from the 11 Dec 2026 ideas pass (items 6, 7 and the brake ADR 237 left open). Dewi gave no shape for any of them; every
default below is the builder's call, recorded so it can be changed.

## 1. Queue positions are an order, not an index

### Context

`queue_items.position` was dense (`0..n-1`), so an insert or removal at index `i` wrote one position-only update for every row after
it. On the real phone: `moved=6086 took=422ms` for a Play next. In the newest state dump the queue has about 6,760 rows.

### Decision

- **`QueueRowDiff.plan` is the one place.** Wanted rows are matched to stored rows by item id as before. The longest run of
  matched rows whose stored positions still increase in the wanted order (patience sort, O(n log n)) are the **anchors** and keep
  their position. Each run of other rows (new, or out of place) takes positions between its two neighbouring anchors: the integer
  step `(above - below) / (run + 1)`, or `STRIDE` beyond either end of the table. Only when a gap has no room (the step would be
  under 1) or an end would pass `LIMIT` (2^61) is the whole table spaced out again, as `index * STRIDE`, and the plan says why
  (`respacedBecause`). `STRIDE` is 2^40, so about 40 inserts at the same spot fit before a gap runs out, and a head insert takes a
  negative position (positions are signed `Long`).
- **A whole-queue write** (`replaceAll`, no mirror, or after a failed write) writes `index * STRIDE`.
- **No schema change.** The column is the same `Long`; the table read back with `ORDER BY position` is exactly the wanted queue.
  The "identical table" proof of ADR 226 moved from equal rows to equal order plus strictly increasing positions
  (`QueueSavesOnlyWhatChangedTest`: 40 seeds of 60 random edits).
- **A queue stored by an older build is dense** and has no room, so the first insert after the update respaces it once (one write of
  every row, what any cold save wrote before) and every later insert writes one row.
- **Logged:** the diff line now carries `written=` and `[positions: N kept, M given a new one, queue respaced=<reason|no>; ...]`.

### Every reader of the column, checked

`QueueDao.all()` (`ORDER BY position`) is the only reader; `setPosition` and the inserts are the only writers, all through
`QueueRowDiff`/`rowsOf`. Nothing uses a position as an index: restore and `load()` read in order and number the entries by their
place in the list; the backup and export read the entries, not the column; `tools/emulator/load-state.sh` and the state dump carry
queue entries, not rows; the Pi's queue copies (`target-<id>.json`) are lists with their own `currentIndex`, no position column.
The whole `:core:database` instrumented suite builds its rows through `RoomQueueStore` or sets positions by hand as dense integers,
which are valid gapped positions, so it needed no change (still to be run on the emulator by the orchestrator).

### At the scale of the newest state dump (6,000 rows in the tests; about 6,760 in the dump)

| Save | Rows written before | After |
|---|---|---|
| Play next near the cursor | 3,000 | 1 |
| Remove one row from the middle | 4,000 | 1 (the delete) |
| Drag one row a long way | 4,901 | 1 |
| Swap two neighbours | 2 | 1 |
| Put one first, one last | 6,001 | 1 each |
| A run of 50 put next | 6,039 | 50 |
| 100 inserts at the same spot | about 3,000 each | 1 each, with at most 3 respaces in all (each one write of every row) |

Counted on `FakeQueueDao`, not timed on a device.

## 2. A revision per Pi target deck

### Context

The queue screen reads every target with `GET /targets` every 2 s while it is open (`TargetChips` -> `watchWhile`, `WATCH_MS`),
and each answer carried every deck's whole entry list. The largest deck in the newest dump is about 1,548 entries.

### Decision

- **A deck serves a `revision` of its entries.** `TargetDeck.state()` compares the entries it has just built (the queue as the
  phone shows it, with provenance stamped) with the ones it last served; a difference adds 1 to a counter, a match changes nothing.
  This is exact: it cannot miss a change (no hash, no list of mutation sites to keep in step, and provenance that changes outside
  the queue still counts) and cannot collide. The counter starts at the clock's time in milliseconds, so a restarted Pi can never
  repeat a revision a phone still holds. A place, a playing flag, a position or a volume is not an entry change.
- **`GET /targets?have=<revision>@<target id>`**, repeated once per deck the phone holds (`TargetRevisions.encodeHave`, tolerant
  `decodeHave`; junk, a revision of 0 and a foreign id are ignored). A deck whose revision matches is answered with `entries` empty
  and `entriesUnchanged: true`, with every other field (place, state, problem) as usual (`TargetRevisions.answer`). One new route
  parameter, no new route, no new enum value (an older phone's JSON decoder would fail on one).
- **The phone refills** unchanged decks from the entries it holds (`TargetRevisions.restore`, called in
  `TargetsRepository.refresh` before `RequestOrder.newestOnly`, so a stale read is still dropped as before). If the revision it
  holds is not the one the Pi says is unchanged, it keeps what it holds and asks again; if it holds nothing for the deck, the deck
  is left out of that read and the next one, which sends no revision for it, fetches it whole.
- **Compatible both ways.** An older phone sends no `have`: full answer. A newer phone against an older Pi: the Pi ignores `have`
  and answers with `revision` 0 on every deck, which the phone never sends back, so it reads in full as today. `revision` and
  `entriesUnchanged` are `EncodeDefault.NEVER`, so an old-format answer is byte-identical.
- **Reused:** `TargetsClient`/`TargetsApi` (one new overload), `TargetState`, `TargetsJson`, `RequestOrder`, `HttpExchange.query`
  (now over a new `queryAll`). **New:** `TargetRevisions` (`:core:data`, the one place that encodes, decodes, answers and restores),
  `TargetReadTally` (the Pi's periodic counted log).
- **Logged:** the Pi says when a deck's entries changed and its new revision, and every 30 reads how many reads named revisions,
  how many decks were answered without entries (and the entries not sent again), how many in full, and the bytes sent; the phone
  logs the first and every 30th unchanged read with the entries not downloaded, and a line when the Pi named a revision it does not
  hold.

### Size, measured (`TargetRevisionsTest`, 1,548 realistic entries)

One read of that deck: **978,300 bytes in full, 565 bytes when unchanged**. At the 2 s watch that is about 29 MB a minute for that
deck alone, against about 17 KB a minute. The entries in the test are synthetic (a title, a source, a duration, provenance), so the
real answer's size will differ; the ratio will not. Not measured against the real Pi.

### The Pi must be redeployed

The route, the revision and the brake below are on the Pi. A phone on this build against a Pi that is not rebuilt works exactly as
before (full reads).

## 3. A target whose source keeps failing stops

### Context

ADR 237 makes a target say, per item, that it could not reach its source (`SourceUnreachable`, about 20 s an item) and move on. A
queue of 1,500 items from a dead host is then worked through at 20 s an item for hours, each with its own line.

### Decision

- **After 3 items in a row end as source-unreachable, the deck stops** and keeps its place on the third item (`finish(...,
  keepPlace = true)`, so a Play tries it again), hands the target back, and serves one state: `problem` is "⚠️ Stopped after 3
  items in a row could not be reached". 3 is Claude's call: one is a blip, two can be two bad items, three in a row is a pattern,
  and at 20 s each it costs a minute.
- **A typed signal, not a string match:** `TargetPlayer.sourceUnreachable` (default false; `ChromecastPlayer` says true when the
  item ended with `SourceUnreachable`, the same value its `failure` already carries). The deck counts consecutive ends with it.
- **The notice goes through the existing `problem` field** (the phone's `troubleLine` returns `state.problem` when `trouble` is
  null), so the strip and toast of ADR 120 show it and no phone change, no `TroubleKind` value and no older-phone break is needed.
- **What resets the count:** an item that ends without being unreachable (finished or failed another way), and any action that
  plays: a queue sent, Play, Next, Previous, Jump, Stop. The notice clears with it. The last item of a short queue ending
  unreachable is the ordinary "Couldn't play" and the end, not a stop.
- **Logged:** each unreachable item with its count, the queue position, whether another item follows and the reason; the stop with
  the place kept and how many items were not tried; every reset with why.

## Dry runs

Nothing here asks an AI. The behaviours are proved by JVM tests, each seen failing first against inert stubs of the new types (the
red run, before any implementation): `GappedQueuePositionsTest` 10 of 10 red, `TargetRevisionsTest` 7 of 11, `TargetsClientTest` 1
of 3 new, `TargetDeckRevisionTest` 5 of 6, `TargetRoutesTest` 3 of 4 new, `TargetDeckSourceDownBrakeTest` 3 of 9,
`TargetsRepositoryRevisionTest` 4 of 6. The ones that passed on the stubs guard the other direction and were written to: a failure
that is not unreachable breaks the run, the last item of a short queue is not a stop, an older Pi is read in full, a read with no
`have` is answered in full.

## Not done

- Not timed on a phone with the real 6,760-row queue, and not run against the real Pi or a real TV.
- The `:core:database` instrumented suite compiles (`compileDebugAndroidTestKotlin`) but was not run (hard stops 1 and 2). The two
  classes that save and load a queue through `RoomQueueStore` are `ItemFactsSurviveStorageTest` and `VideoIdMigrationTest`; neither
  asserts a position, and they are the ones to run on the emulator.
- The revision is per read of a deck's whole entries; a change to one entry of a 1,548-entry deck still sends the whole deck. A
  per-entry delta would need an entry id on the wire and is not built.

## Amendment 2026-12-26: a device that will not play is waited at

**What happened.** A failure that is not about reaching the source always sent the deck to the next item. A device that plays nothing went
through its whole queue in a minute, and the test for it said so on purpose ("any number of ordinary failures never trips it").

**Decision** (Claude's while Dewi is away; the same rule as for a TV the phone casts to, [ADR 201](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md)).
One failure after something played is the item's: the deck goes on, and the failed item stays named with its reason. The first item after
the device was taken, or a second in a row, is the device's: the deck stops there, keeps the place and hands the device back. Play tries
that item again. The counting is `DeviceTries` in `:core:cast`, used by the phone's `CastControlPlayer` and the Pi's `TargetDeck`.

- Something has played when its place moved 2 s, when mpv says its sound was cut short, or when it ended well.
- A source that cannot be reached counts for the brake above and not here. An item with no stream at all is passed over as before.
- The last item of a queue that fails ends the queue, as before.
- Logged: `<title> would not play there -> it waits here, because it is the device|the queue goes on [hasPlayed= failuresInARow= …]`.
