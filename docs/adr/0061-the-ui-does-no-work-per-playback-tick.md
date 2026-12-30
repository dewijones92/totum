---
title: The UI does no work per playback tick
in_short: Why nothing in the UI may work on every playback tick, and what to read in its place
kind: adr
status: accepted
updated: 2026-12-25
---

# 61. The UI does no work per playback tick

- Status: Accepted
- Date: 2026-10-15
- Amended 2026-11-28 by [ADR 198](0198-a-header-slides-away-on-scrolling-down-and-comes-back-on-scrolling-up.md): the Queue's large title no longer
  collapses on scroll (`CollapsingTitle` is deleted, the title is `ActionsHeader`), which ends the title-feedback loop below; every
  header now slides away on scrolling down and returns on scrolling up

## Context

Dewi reported Pond Show videos stuttering while watching, fullscreen or not, on both the Pixel 4a and the Pixel 7. A
perfetto trace on the 4a showed 43 frames of 130–150 ms, one every ~500 ms, while the Queue tab sat under the player,
and none with Library underneath. The 500 ms was the playback controller's position tick. Causes found:

1. The Queue screen and the app shell collected the whole `PlaybackState`, so each tick recomposed them, and the shell
   handed fresh lambdas to static composition locals, which recomposes everything under them.
2. `LocalPlayStates` and `LocalDownloadStates` were static locals carrying maps: every progress save (5 s) and every
   download progress write (once a second per download, four at a time) recomposed the whole app.
3. The full player recomposed whole on every tick.
4. Video drew into a `TextureView`, so every video frame forced the app's window to redraw.
5. The playing equaliser ran an infinite transition at 60 fps, paused or covered by the player.
6. The busy bar's indeterminate animation ran over the full player whenever anything loaded, a full-screen redraw at
   frame rate on top of the video.
7. The Queue screen called `observeDownloads()` on every recomposition, so each one started a new database query.

## Decision

- **Playback state is read narrowly.** Screens collect one derived, `distinctUntilChanged` field through
  `PlaybackController.rememberField` (the shell's `ShellPlayback`, the Queue's `isPlaying`/`progress`, the Shorts reel's
  `ReelPlayback`, the skip-silence preview's title). Players and the
  mini player are composed under `SteadyPlayback`: a state with the position fields zeroed, plus `LocalLivePosition`,
  read only by the leaves that show position (seek bar, transcript, skip section, mini-player progress). The video
  stage's buffer-ahead gauge reads it in its own small scope (`BufferAheadProbe`) and hands the controls a `State`. The
  sleep timer's countdown reaches its control as a `State` too, so a running timer no longer recomposes the player
  each second.
- **Values that change are dynamic locals; lambdas given to locals are remembered.** Play and download states are a
  `State<Map>` in a static local; a row reads its own entry through `playStateOf` / `downloadStateOf`
  (`derivedStateOf`), and a feed filters through `filteredByProgress`, so another item's progress redraws nothing. The
  Queue's rows read their own entry the same way, its offline summary reads the map in its own scope, and the summary's
  per-item lookup is a map rather than a scan of the queue for every item. Because a download change no longer redraws
  the whole Queue, its "unavailable offline" wording follows the network through `AppContainer.offlineChanges` (a
  `ConnectivityManager` default-network callback) instead of a read that only refreshed on a redraw.
- **Video draws into a `SurfaceView`** (`SURFACE_TYPE_SURFACE_VIEW`) in the player, the floating window and the Shorts
  reel, so the compositor shows frames without the app redrawing.
- **Nothing animates unseen.** The equaliser steps at 8 fps only while playing and not covered by the full player,
  the Shorts reel or (since 2026-12-18, [ADR 255](0255-a-yellow-banner-hides-itself-after-five-seconds-and-a-red-one-stays.md),
  which also counts a yellow banner's 5 s only while uncovered) a page over the shell such as a channel opened from a row
  (`LocalAnimationsHidden`), and waits for a frame each step, so it stops with the app in the
  background. Over the full player and the Shorts reel the busy bar is a still line rather than an animation: it still
  says "working" from every screen, as Dewi asked, without a redraw per frame.
- **Idle means idle.** The controller's position ticker suspends while nothing plays (`PlayingSignal`) and wakes on
  `onIsPlayingChanged`; both edges are logged ("position ticker idle until something plays" / "running again").
- Release builds are `profileable` from the shell, so a phone can be traced without a debug build.
- **The Queue's large title moves only while the list is scrolled** (or to expand at the very top). Its height sets
  the list's viewport, so following every position change fed back into itself: whenever the rows overflowed the
  viewport by less than the 48 dp the title gives back, title and list flipped every frame for ever. v0.1.635 does it
  too (seen at CI's 640 dp screen; `QueueTitleSettlesAtAnyHeightTest` sweeps 300–900 dp and was red at 426 dp).
  Known and unchanged: once collapsed, the title does not re-expand on returning to the top, because the jump to the
  playing item leaves the list one row below its zero-height top spacer (v0.1.635 opens collapsed for the same reason).
- **Recompositions are counted.** `CountRecompositions` in the shell, Queue, full player, video stage and dock. Every
  30 s snapshot drains the counts, and when any screen recomposed 20 times or more in that window (a per-tick screen
  does 60) the line adds "busy recompositions in the last 30s: …", so a report from the phone shows a screen
  recomposing per tick again without breaking the snapshot's collapsing of repeated lines.

## Consequences

- Emulator, 15 s, v0.1.635 against this change (`tools/emulator/ui-perf.sh`): player open over Queue, frames over
  50 ms 30 → 0, worst 333 → 12.5 ms, main thread busy 9.3 s → 0.4 s; fling through an 1,800-item queue, frames over
  50 ms 35 → 0, worst 413 → 47 ms, main thread 10.2 s → 4.5 s. Not yet re-traced on the 4a.
- A screen that collects the whole `PlaybackState` again brings the stutter back; read a derived field or go through
  `SteadyPlayback`. `PlaybackTicksRedrawNoScreenTest` drives five ticks through the shell with three queued rows under the full player
  and a stub player, so the video stage composes, and expects no screen to recompose (red with the Queue reading the
  whole state, queue 1 → 6, and with the stage reading the position, stage 1 → 6);
  `QueueOfflineWordingFollowsTheNetworkTest` guards the offline wording; `RowReadsOnlyItsOwnStateTest` guards the per-row reads, `PlayingSignalTest` the idle
  ticker and `PlayingEqualiserTest` the equaliser's paused clock.
- A `SurfaceView` sits behind the window: anything opaque drawn over the video area hides the picture, and it ignores
  an ancestor's alpha, so while the stage is dragged down to dismiss the picture may stay opaque as the page fades.
  Screenshots on the emulator show the video black with either surface type, so check on a device: drag to dismiss,
  fullscreen on and off, into the floating window, and paging through Shorts.
- Also fixed on the way: a seek-bar drag was reset by every position tick, so a release just after one lost the seek;
  the drag now lasts until it ends, the item changes, or the slider leaves (the same item reloading drops its duration
  for a moment), so a cut-off drag cannot freeze the bar (`SeekSurvivesATickTest`, both cases).
- `rememberField`'s lambda must be a pure read of the state: it is applied to each emission, so one that read anything
  else would only refresh when playback state next changed.

## Big queues and the main thread (2026-10-28)

Dewi, 2026-10-28: with ~1,000 items in the queue the UI was slow, *"pausing and playing items … is slow and laggy"*,
and moves in the queue. Measured on `totum-api35` with Perfetto (main-thread call-stack sampling at 500 Hz), a
1,800-item queue in one group, six play/pause presses and three swipes: samples in queue code on the main thread
133 → 22, all main-thread samples 736 → 483, frames over 50 ms 14 → 4.

- **The queue list is laid out once per change of the queue, in one pass** (`queueRows`, `QueueLayout`). Each row
  used to scan every row above it (`entries.take(index)`) and each group header filtered the whole queue, and the
  whole DSL ran again on every play/pause because `isPlaying` was read at the top of the screen. `isPlaying` is now a
  `State` read only by the rows that show it. `QueueLayoutTest` checks the new layout against the old scan on 300
  random queues.
- **Edits are single passes**: adding or playing-next many items, and removing or moving a selection, are one
  mutation instead of one per item (`QueueBulkEditsTest` checks each against doing it one item at a time);
  `blocks()` is linear.
- **Off the main thread**: the queue's Room rows are mapped on `Dispatchers.Default` (`RoomQueueStore`); every
  InnerTube response is parsed through `InnerTubeResponse.Success.parsed` on `Dispatchers.Default` (it was parsed on
  the caller's thread in 22 places, often main, and a watch page is about 1 MB of JSON); Exsurge's flat-phone sensor
  listener has its own thread and judges once per second of sensor time.
- **No work per tick that is not needed**: the gapless armer asks the queue for its next item only near the end of an
  item (`GaplessArmerTest`), and the cast end watch runs only while the TV plays.
- **A queue of rows that never resolve no longer asks YouTube for ever**: the metadata repair tries a placeholder row
  five times, 30 s, 2, 8 and 32 min apart, then leaves it for the session (`SharedMetadataRepairTest`). A test queue
  of 1,800 made-up ids had YouTube answering 429.
- The 30 s `[snapshot]` line says what the busy bar is waiting on (`busy bar on for N: […]`), so a bar that will not
  go away can be read from a report.

Amended 2026-12-24 ([ADR 262](0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md)): the bottom bar's episode and group flows are remembered (each recomposition built a new
one and read the whole table again), and `RoomSubscriptionStore` maps episodes on `Dispatchers.Default`.

Amended 2026-12-24 ([ADR 271](0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md)): a download's tick no longer scans the queue for missing facts or
sorts the list on screen again (`SortedOnce`), and the downloads table is read once per change for all its watchers.

Amended 2026-12-25: a saved place (every 5 s while playing) is read from the table once for everybody who follows it, and merged with
the account's places on `Dispatchers.Default` (`RowPlayStates`). It was read three or four times and merged on Main. A read that
fails is logged and made again after 5 s: with one read for all, a single failure would stop the places until the app restarts.
