---
title: Player tabs, and Explore mode
kind: adr
status: accepted
updated: 2026-12-09
---

# 56. Player tabs, and Explore mode

- Status: Accepted
- Date: 2026-10-15

## Context

Dewi, 2026-10-15: *"in the video player screen … a section for related videos and … a section for what's playing
next … and maybe have a mode for automatically playing related videos instead of the ones in my queue"*. Up next and
Related existed but sat below the description, lyrics and chapters, and Related only showed with the picture on.
He chose: tabs under the controls; an Explore mode that chains related videos and leaves the queue waiting;
Related everywhere (Listen mode and music too); the toggle in the player, the Queue header, the mini player and a
Settings default.

## Decision

- The full player has a tab strip right under the play controls and Like row: **Up next · Related · Comments ·
  Details** (a podcast: Up next · Details). Up next shows the first 8 queued items and a count; Details holds lyrics,
  notes, chapters and SponsorBlock. The toggles grid sits below the tab content.
- Related loads as soon as a YouTube item (song included) is bound, picture or not; comments wait for their tab or
  the picture (`WatchViewModel.loadComments`).
- **Explore** (`playback/ExploreMode.kt`): when on, an item that ends (or Next) is followed by the first related video
  not yet played in this run, played as a *peek* so the queue is not touched. Never a live stream (it never ends), a
  Short or a members-only video; a related list that arrives after you chose something else does not interrupt it.
- **The queue keeps its place** (`QueueSnapshot.anchor`, revised after review): a peek records the queue item it left,
  and every way of moving on with no cursor (gapless arming and crossover, auto-advance, Next, stall and recovery
  moves) carries on from the item after it; Up next lists what follows it. Choosing a queue item yourself clears it,
  and it is kept across restarts (`QueuePlaceStore`). So switching Explore off, or Explore declining (no related list,
  a failed lookup, the cap), carries on from the place rather than the top. This also changes a plain peek (a
  one-off Watch/Listen from a sheet): the queue now resumes after the item you were on, as the peek's own doc promised.
- While Explore is on, gapless does not arm the queue's next item, and turning it on drops one already armed.
- Previous while exploring restarts the current item; it does not walk back through explored videos.
- Explore acts only when auto-play next is on.
- A podcast's "related" is its own show (revised 2026-10-15, `nextEpisodesOf`): the unfinished episodes published
  after it, oldest first, then the older ones, newest first. A show you do not subscribe to has none, so the queue
  carries on from its place.
- Explore never plays something already in the queue (revised 2026-10-15): the queue reaches it in its own order, so
  the place cannot skip or replay it.
- **A cap** (Settings → Explore at most: no limit, 3, 5, 10): after that many explored in a row the queue gets its
  turn, and exploring starts again after it. Something else playing in between (a tapped queue item) starts the
  count again.
- Toggle: `ExploreToggle` in the Queue header, the mini player and an Explore line at the top of the Up next and
  Related tabs; Settings → Start in Explore mode (default off). Every switch and decision is logged under `explore`.

## Consequences

- One extra related request per YouTube item bound while the app is open (through the polite gate).
- Reports carry `explore.on` and `queue.place`; every Explore decision is logged under `explore`, with the related
  lookup's failure reason.
- Tests: `ExploreModeTest`, `AnExcursionKeepsTheQueuesPlaceTest` (the real `PlaybackQueue`: gapless's pick, Up next,
  Next and a restored place all carry on from the place), `AutoAdvancerTest`, `GaplessArmerTest`, `WatchRatingTest`,
  `PlayerKeepsEveryControlTest` (device). Verified on totum-api35: explore → related → off → Next resumed the queue at
  the item after the one it left.

## Amended 2026-11-28: a run that removes the place's own entry keeps the place

Dewi asked whether an album shuffle had ever played other albums. The advance never leaves a shuffled album's run, but
a run that re-adds the entry the place is anchored on lost the place: `QueueSnapshot.removing` dropped the anchor with
the entry, `place` fell to -1, and `playAll` inserted the whole run at the head of the queue instead of after the place.
Report 20261106T084701 shows it: an app that had just started (nothing current, so only a restored or peek anchor),
an album already queued in full (46 of 46, size unchanged at 11,460) and `play-at-0`; what followed the album was the
head of the queue ("Radio · Jackson 5"), not what followed the user's place. `removing` now behaves like
`removingAll`: when the place's entry (the anchor, or the current entry) is removed, the place becomes the nearest
entry before it, so every caller (`playAll`, Play now, Play next, add to end) lands where it was meant to. `playAll`
logs where the run landed and which place it used (`dewidebug play-all(N): run lands at #i …`), and the advance
says when it leaves a group (`— leaves "A" for "B"`). Tests: `RemovingKeepsThePlaceTest` (`:core:data`),
`ShufflingAnAlbumKeepsItsRunTogetherTest` (`:app`).

## Amended 2026-11-28 (second): re-playing the playing item, a refused advance, and one line for every play

Report 20261128T071845 (v0.1.986): the debate Dewi had queued next ("AI researchers debate whether we need to pause AI
now") was ~84 entries behind "now" after seven videos he shared from the YouTube app landed at positions 1 to 7. The queue
size went 6,116 to 6,123, every older entry moved down by exactly seven, and the seven are in the order they were played,
so the first of them went to the head and became the cursor, and the other six followed it.

The cause is the same fault as the first amendment, reached by a more common route. In v0.1.984 (the build running that
morning) `QueueSnapshot.removing` dropped the place when it removed the entry the cursor was on. `playNow` removes the
tapped item before it re-inserts it, so **playing the item that is already playing** (a share sent a second time while the
first was still resolving, which is what a slow start invites: that morning's report 20261128T065701 has two starts of
17 to 18 s; a tap on the playing row; a Watch/Listen switch) sent it to
the head of the queue and made the head the place. `PlayNowKeepsThePlaceTest` plays a video, plays it again, and then
another: on the v0.1.984 `removing` the second play lands at `#0` (`expected:<79> but was:<0>`), on main it stays at 79.
91b8d2bc (in v0.1.986) already fixes this path. **It is the likeliest cause, not a proven one**: the events between 06:57
and 07:12 are in neither report (see below), so no log line says the same video was played twice at 07:00.

Not fixed by 91b8d2bc, and fixed here: `playAt` cleared the remembered place (`anchor = null`) and, when an automatic
advance was refused and rolled back, restored only the cursor. From a peek (cursor -1, anchor set) a refused advance
(offline is the ordinary trigger) therefore left no place at all, and the next play went to the head. The rollback
restores the anchor too (`expected:<MediaItemId(value=q78)> but was:<null>`).

**One line per play, saying where it went and why.** `inserted(run, action)` (Play now, a Pi target's Play now) and
`placingNext` (Play next) log `dewidebug placed play-now <id>: N item(s) [ids] at #i of size, straight after <how> [place=#
cursor=#]`, where `<how>` is `QueueSnapshot.placeHow`: the playing item at #n, the remembered place X at #n, "the
remembered place X is no longer queued, so the head of the queue", or "no item is playing and no place is remembered, so the
head of the queue". `playAll` keeps its own line and now carries the same words. `restorePlace` says when the remembered
place is no longer in the queue or was not restored because something already held the place, and `mutate` warns when a
change arrives before the saved queue has loaded.

**The carried-over log.** The report of 07:18 had no "[before restart]" lines for 07:00 to 07:12 because `EventTail`
carried only the last 300 lines of the old process, and the last 300 of v0.1.984's were a burst of update-download notices
(one per percent), codec lines and 07:12:29's play. It was not an update effect: an update kills the process the same way
any other restart does. `EventTail` now also carries every line of the long-kept lane (the `queue` tag among them, up to
1,000 and 12 hours) beside the last 300 ordinary lines, and update progress is logged every 10 percent, not every one.
`Breadcrumbs.restore` also gave carried lines a sequence number above the live ones, so one from the same millisecond
sorted after the new process's first line (`EventTailTest` failed once in three runs because of it); carried lines now sort
before live ones. Tests: `PlayNowKeepsThePlaceTest`, `PlaceHowTest`, `EventTailTest`, `UpdateNoticesLoggingTest`,
`DiagTest`.

A different hazard, noted not fixed (it needs Dewi's call, because it changes what a tap before the queue loads does): a
play that arrives before the saved queue has loaded (a share that cold-starts the app; the load takes ~1.5 s at 6,100
entries) makes the loaded queue be discarded and then overwrites it in the store. It did not happen in this report (the
queue was 6,123 long), and it is now logged as `… before the saved queue has loaded: the saved queue will be discarded`.

## Amended 2026-12-09: a refused peek leaves the playing item current (Dewi's decision, 9 Dec 2026)

- **Found (wave E, builder F) and seen red:** a peek recorded the item as current before routing it, so a peek that was refused
  (no stream, offline, a kid-lock refusal) left the queue with no current item while the item that was playing kept playing. The
  queue's cursor read `-1`, Up next listed the whole queue, Next had no place to go on from, and the next peek recorded no place.
- **Decided by Dewi on 9 Dec 2026 ("yes"):** a refused peek leaves the previous current item current. `PlaybackQueue.peek` takes
  the cursor, the remembered place and the playing item before it clears the cursor, and when the play is refused puts all three
  back through the same `putBack` that `playAt`'s refused advance already used (one rollback, not a second copy), after the
  refusal is announced. A peek that starts is unchanged. A peek over an earlier peek keeps that earlier peek and the place it left.
- **Log:** `dewidebug refused peek of <id>: it would not play, so "<title>" stays the playing item (cursor back to N, remembered
  place <id|none>)`, then the usual `queue` line for `refused-peek-rolled-back`.
- **Tests:** `ARefusedPeekKeepsThePlayingItemTest` (`:app`, 4; three seen red: `the refused peek took the queue off the playing
  item expected:<1> but was:<-1>`, `expected:<MediaItemId(value=first-peek)> but was:<MediaItemId(value=stream-only)>`, and no
  `refused peek` log line).

## Amended 2026-11-29: a change arriving before the saved queue loads waits for the load and never overwrites the store

Closing the cold-start hazard noted above. Dewi's queue sits around 6,123 entries and takes ~1.5 s to hydrate from Room;
a shared link, shortcut or notification intent arriving during that window used to mutate the empty snapshot, persist a
one-item queue over all 6,123 stored rows via `RoomQueueStore.save` (`DELETE + INSERT ALL`), and discard the loaded queue
when it arrived.

- **Wait, then apply on top (`QueueLoadGuard`).** Every queue change — suspending (`playNow`, `peek`, `playInsteadOfCurrent`,
  `step`, `jumpTo`, `adoptCrossover`, `playAt`) and non-suspending (`enqueue`, `playNext`, `enqueueAll`, `playNextAll`,
  `playAll`, `moveUp`, `addToGroup`, `remove`, `removeAt`, `restoreAt`, `removeGroup`, `reorder`, `move`, `clear`,
  `shuffleUpNext`, `adoptFacts`, `restorePlace`, `restoreNextStack`, and `mutate` itself) — waits for the initial
  `store.load()` to settle and applies in FIFO arrival order on top of the loaded queue. Persistence moves off
  `_state.drop(1)` onto an explicit conflated channel triggered only by mutations after a clean load (which also removes
  the unnecessary 6,123-row rewrite that hydration itself used to trigger).
- **Visible while waiting.** Play requests (`playNow`, `playAll`, `peek`, `playInsteadOfCurrent`) immediately begin a
  `Starting` attempt so the dock shows `⏳ Starting…`; waiting also tracks under `Operations` (`OperationKind.TASK`,
  `⏳ Loading your queue`) on the app's progress strip.
- **Bounded wait (10 s) and fail-closed persistence.** If the load throws or does not finish within 10 s, the waiting
  change runs against an in-memory queue so playback still works, `QueueNotice.SavePaused` tells the user why (`⚠️`), and
  **saving to `QueueStore` stays disabled for the session** (even if the slow load finishes later after in-memory changes
  have already diverged). Every wait and every refused save logs with `dewidebug`:
  `dewidebug waited Nms for the queue to load before applying <action> […]` and
  `dewidebug refused to save queue after <action>: size=… current=… [reason=…]`.
- **Store-side guard (`RoomQueueStore`).** `RoomQueueStore` tracks `@Volatile private var loaded = false`, set only after
  `dao.all()` + mapping completes. `RoomQueueStore.save` refuses to call `dao.replaceAll` while `!loaded` and logs
  `dewidebug refused to save queue to Room: size=… cursor=… [loaded=false]`. Explicit backup import uses
  `QueueStore.replace`, which overwrites Room without unlocking ordinary `save`.
- **Tests:** `ColdStartQueueLoadGuardTest` (`:app`, 8; all 6 initial guard tests failed red against unmodified code, e.g.
  `must not overwrite the store while loading expected:<0> but was:<1>` and
  `expected:<[q1, q2, next, q3, q4, q5, q6, q7, q8, q9, added]> but was:<[added]>`) and `RoomQueueStoreTest`
  (`:core:database`, 4; both pre-load / post-failure save guards failed red with `expected:<0> but was:<1>`). At Dewi's
  scale (~6,123 items) a cold-start share waits ~1.5 s behind `⏳ Starting…`, lands at `#place + 1`, and never wipes Room.
