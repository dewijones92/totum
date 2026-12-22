---
title: The PC screen page shows the phone's queue and has play controls; the phone still decides
kind: adr
status: accepted
updated: 2026-12-22
---

# 254. The PC screen page shows the phone's queue and has play controls; the phone still decides

- Status: Accepted
- Date: 2026-12-22
- Related: [ADR 81](0081-the-pc-screen-is-a-page-the-phone-serves.md) (the page the phone serves),
  [ADR 93](0093-the-private-area-opens-the-pc-screen-and-watch-here-takes-over.md) (▶️ Watch here, unchanged),
  [ADR 221](0221-the-pc-screen-page-is-served-under-the-relays-session-path.md) (the relay session path, which the new
  calls use as every other call does), [ADR 141](0141-a-spoiler-shield-hides-results-in-titles-pictures-and-lengths.md)
  (titles through `ItemShield`), [ADR 164](0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md)
  (`SeekSteps`), [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (no work per playback tick)
- Source: Dewi, 22 Dec 2026, relayed by the orchestrator: *"I can view … videos from my phone in the web browser via our
  Totum subdomain but I can't see the queue. It'd be good if I can see the queue, have play controls, etc., like a
  full-fledged experience"* and *"don't repeat. Keep it dry, unified, one brain."* He uses it on a PC. Scope A (see the
  queue, tap a row to play it, transport controls) now; removing, reordering and Play next from the page are a todo
  ([screen-page-queue-editing](../todos/screen-page-queue-editing.md)). Where a tap plays was left to Claude.

## Context

The PC screen page (`screen.html`, served by `ScreenLink` in `:core:cast`) could show a video the phone sent it, seek
in it, and press ▶️ Watch here. It could not see the queue, and once the video was elsewhere (the phone, a TV) it had
no controls at all. Dewi's queue is about 6,869 rows (the state dump of December), so the page must never be sent the
whole of it. The page is served by the phone, and through the relay by the Pi too, and the Pi's own page
(`ScreenHost.PI`, from `:cli`) runs the same file with no queue behind it.

## Decision

**One brain.** The phone owns the queue and what plays; the page only asks and shows. Nothing about the queue is kept
on the page beyond the rows it is showing.

1. **One command route.** `/screen/do?id&key&action=…` is read by `readScreenCommand` (`ScreenRemote.kt`) into a sealed
   `ScreenCommand`: `playpause`, `back`, `forward`, `previous`, `next`, `seek` (`pos`, with `here=1` for the video
   playing on that page) and `row` (`row` and `item`, the row's position and its item id). The old `/screen/seek` is the
   same command with `here=1`, so an open page from before still seeks. Refusals say why in words with ⚠️ and change
   nothing: no action, an unknown action, no usable position, row or item. A command from a screen that never said
   hello gets the same reply a real one does and does nothing (as the seek did); an older tab gets 409.
2. **Each command goes where the app's own control goes.**
   - A seek in the page's own video goes to `onSeek`, as before, on the phone and on the Pi.
   - The transport commands are `ScreenTransportCommand`s, handed to one callback, `ScreenLink.onCommand`. On the phone
     `PcScreens` runs them on the player the media session holds (`PlaybackService.currentPlayer`, the one the
     notification and lock screen drive): play/pause through Media3's `Util.handlePlayPauseButtonAction`, the helper
     the session uses for its own play/pause button; back and forward through `seekBack`/`seekForward`, which each
     player sets from `SeekSteps`; previous and next through `QueueSkipButtons.skip`, which tells the app as the
     notification's ⏮️/⏭️ do (`ACTION_QUEUE_SKIP_REQUEST`, followed by `queueSkips`); a seek to a position on the
     phone's player through `seekTo`.
   - A row tap goes to `ScreenQueue.play`, which on the phone is `PhoneScreenQueue` calling `PlaybackQueue.jumpTo`,
     the call the Queue tab's own row tap makes, so it plays where everything else plays (on the phone, a TV or this
     screen). The page sends the item id with the position; if the row moved since the page read it, the item is found
     by its id; if it left the queue, the reply is 404 with "⚠️ that item is no longer in the queue" and the page reads
     the queue again.
3. **The queue is read a page at a time.** `/screen/queue?id&key[&from][&count]` answers `ScreenQueuePage`: the
   version, the total, the current row, the first position and the rows (at most 100 a read, 40 by default; with no
   `from`, starting five rows before the place). Each row carries its key, position, title and picture through
   `ItemShield` (`ItemShields`, so a shielded result shows its neutral title and no picture), the facts the Queue tab
   shows (`mediaItemFacts`), the length chip, whether it was played (from the container's play states) and whether it
   is the current row. Only a screen that said hello may read it.
4. **The page knows when to read again without being sent anything per tick.** `PhoneScreenQueue` bumps a counter on
   each emission of the queue's state; every `/screen/state` reply (the page already reports once a second) carries it
   as `queue`, and the page reads the rows again only when it changes. What the phone plays carries its position,
   length, speed and the time it was read, taken on the player's events as before, and the reply works the position
   out from the clock, so the page's seek bar moves with no work on the phone per playback tick.
5. **What a host offers is said once.** The hello reply carries `"can":{"queue":…,"control":…}`; the page shows the
   queue panel and the keys only for what is offered. The Pi's page offers neither (its `ScreenLink` has no queue and no
   `onCommand`), so `queue` and the controls answer 400 with "⚠️ no queue to show on this host yet" and "⚠️ no play
   controls on the pi yet", while its seek bar works as before. A Pi deck could later offer the same through the same
   two interfaces (`ScreenQueue`, `onCommand`) without changing the page.
6. **The page.** Beside the video (or the waiting panel) a 📜 Queue panel lists the rows with the current one marked
   ▶️ and scrolled into view, ⬆️ Earlier and ⬇️ Later to read more, 🎯 Now to go back to the current row, and ✖️ to
   hide it (remembered in the browser). The bar under the video gets ⏮️ ⏪ ⏯️ ⏩ ⏭️; when the video is not on this
   screen the bar stays shown and follows the phone. Titles wrap; every state line starts with an emoji; below 760 px
   wide the panel sits under the page.
7. **Logs.** Every command logs `dewidebug <what>, asked by the PC screen page "<name>" (<id>) from <address>` with
   its outcome (handed over, or refused and why); `PcScreens` logs the player's state before it acts and
   `PhoneScreenQueue` logs a row's position, its item and whether it had moved. Each queue read logs what was asked and
   sent. The first command from a page (not a seek in its own video) is a first use, `SCREEN_PAGE_COMMAND`.

## Consequences

- Every new route needs the screen key, as every other call does, and works on the LAN address and under the relay
  session path (ADR 221).
- The page sees at most 100 rows a read; at 6,869 rows a read slices the in-memory list and builds 40 rows' facts,
  and paging costs nothing per row the page does not show. A queue change that the page is showing triggers one read
  of the rows on screen (or around the current row, when that was in view) within a second.
- Any change to the queue's state bumps the version, including ones the rows on screen do not show; the page then
  reads the same rows again. Cheap at 40 rows, and simpler than diffing.
- The controls act on whatever plays, wherever it plays. Pressing ⏯️ while nothing is loaded does what the
  notification's would (nothing useful); a row tap is the way to start the queue from the page.
- Not tested in a real phone and browser together: JVM tests cover the routes, the parsing, the mapping to the
  transport, the queue's rows and the tap's `jumpTo`; `tools/cast-bench/screen/queue-screen.sh` drives the real page in
  a headless Chromium against a stand-in phone with a 6,869-row queue. `PcScreens.control` (Android player glue) is
  covered by neither; CI runs no browser.

## Tests

`:core:cast` `ScreenLinkQueueAndControlsTest` (15: the key, every control, the old and new seek, refusals, strangers,
an older tab, a row tap and its refusal, paging and the cap, the version, the Pi's refusals, the moving position, the
first use, the transport mapping); `ScreenLinkTest`'s three seek tests unchanged and green; `:app` `PhoneScreenQueueTest`
(8, a real `PlaybackQueue` of 6,869 rows: the page around the place, the tail, the shield, played states, a tap moves
the cursor as the Queue tab's does, a moved row, a gone row, the version).
