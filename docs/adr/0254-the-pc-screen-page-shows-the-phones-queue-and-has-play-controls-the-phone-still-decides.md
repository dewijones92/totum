---
title: The PC screen page shows the phone's queue and has play controls; the phone still decides
kind: adr
status: accepted
updated: 2026-12-24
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
   hello gets the same reply a real one does and does nothing (as the seek did); an older tab gets 409. A screen that
   said goodbye is refused with 400 and "⚠️ say hello first", as its queue read already was (the first version acted on
   its commands; the Opus review found the two disagreed).
2. **Each command goes where the app's own control goes.**
   - A seek in the page's own video goes to `onSeek`, as before, on the phone and on the Pi.
   - The transport commands are `ScreenTransportCommand`s, handed to one callback, `ScreenLink.onCommand`. On the phone
     `PcScreens` runs them, through `ScreenControls`, on the player the media session holds
     (`PlaybackService.currentPlayer`, the one the notification and lock screen drive): play/pause through Media3's `Util.handlePlayPauseButtonAction`, the helper
     the session uses for its own play/pause button; back and forward through `seekBack`/`seekForward`, which each
     player sets from `SeekSteps`; previous and next through `QueueSkipButtons.skip`, which tells the app as the
     notification's ⏮️/⏭️ do (`ACTION_QUEUE_SKIP_REQUEST`, followed by `queueSkips`); a seek to a position on the
     phone's player through `seekTo`.
   - **▶️ with nothing loaded on the phone** (no item in the player, so `nowPlaying` is null) starts the queue's current
     item: `ScreenQueue.startCurrent`, which on the phone is `PhoneScreenQueue` calling `playCurrentOrNext`, the call a
     TV that connects with nothing loaded and ▶️ Watch here already make (the current entry, or the next after the
     remembered place). **A second ▶️ while that start is still loading its item is ignored** (logged with how long ago the
     first was asked), so an impatient press does not start the queue twice. That holds for 25 s: a lookup can wait for
     the network or hang, and ▶️ must not be ignored for ever. A start asked after that takes over from the first and
     joins a lookup still running, so a slow lookup is not thrown away. The app's mini player has no such case to copy:
     the dock shows it only while the player has an item, and then its ▶️ is `togglePlayPause`, which is what the page's
     ▶️ does in that case too. An empty queue is refused with "⚠️ the queue on the phone is empty".
   - A row tap goes to `ScreenQueue.play`, which on the phone is `PhoneScreenQueue` calling `PlaybackQueue.jumpTo`,
     the call the Queue tab's own row tap makes, so it plays where everything else plays (on the phone, a TV or this
     screen). The page sends the item id with the position; if the row moved since the page read it, the item is found
     by its id; if it left the queue, the reply is 404 with "⚠️ that item is no longer in the queue" and the page reads
     the queue again. `jumpTo` takes the item id (`expected`) and checks it again when the jump runs, after the queue
     has loaded, so a queue that changes between the check and the jump still plays the item tapped, or nothing if it
     left (logged either way). The Queue tab's row tap had the same window and now passes its row's id through the same
     parameter. Dewi approved that change to the Queue tab on 23 Dec 2026 (*"that sounds all good"*).
3. **The queue is read a page at a time.** `/screen/queue?id&key[&from][&count]` answers `ScreenQueuePage`: the
   version, the total, the current row, the first position and the rows (at most 100 a read, 40 by default; with no
   `from`, starting five rows before the place). Each row carries its key, position, its title through `ItemShield`
   (`ItemShields`, so a shielded result shows its neutral title), the facts the Queue tab shows (`mediaItemFacts`),
   the length chip, the picture, whether it was played (from the container's play states) and whether it is the
   current row. Only a screen that said hello may read it.
   **The length chip and the picture follow the Queue tab's rules, from one place.** The length rule moved into plain
   functions the tab's composables and `PhoneScreenQueue` both call (`ui/common/RowLooks.kt`): the item's own length,
   or the one the app learned for it (`LengthBackfill`), never for a shielded row and none while the item is live
   (`withLearnedLength`, `lengthChipText`, `liveNowIn` and the tab's `liveTagFor` over one `liveTagIn`). The picture
   rule was already one plain function, `:core:domain`'s `withArtworkFrom` (the item's own picture or, for an episode with none, its show's),
   which the tab calls with `LocalSourceArtwork` and the page now calls with the same map (`sourceArtwork`); a
   shielded row's picture is sent with `"blur":true` and blurred on the page as strongly, for its width, as the app
   blurs it (28 dp on a 128 dp thumbnail, which is a sigma of 0.13 of the width). The first version used the face's
   duration and its `artworkUrl`, so learned lengths, the show's picture and the live rule were missing, and a shielded row had no
   picture where the app shows a blurred one (the Opus review).
4. **The page knows when to read again without being sent anything per tick.** `PhoneScreenQueue` bumps a counter on
   each emission of the queue's state, when an item's played mark changes (✅ Played, part played or not: a progress
   save within part played does not count), when the spoiler shield's state changes (a title made safe), when the app
   learns a length or a show's picture, and when a stream goes live or ends (being seen live again does not count).
   Every `/screen/state` reply (the page already reports once a second) carries it as `queue`, and the page reads the
   rows again only when it changes. A page of rows carries the version from before its rows were read, so a change during the
   read makes the page read again (it was read after them at first, so old rows could pass for new ones: the review of
   PR #91). What the phone plays carries its position,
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
   screen the bar stays shown and follows the phone, and with nothing loaded on the phone it still shows while the
   queue has rows, saying "📭 Nothing loaded: ▶️ plays the queue" with the seek bar off (the controls were hidden then
   in the first version). After that ▶️ the bar says "⏳ Starting…" until the phone has something loaded. A refusal ends
   it with the phone's reason, and after 30 s it gives up with "⚠️ Nothing has started on your phone yet: ▶️ asks again".
   **The page holds at most 300 rows** (`QUEUE_WINDOW`): past that, ⬇️ Later lets go of the earliest and ⬆️ Earlier of the
   latest, and the other button brings them back. When the queue changes the page reads again every row it holds, in
   reads of at most 100, so rows brought in with ⬇️ Later stay (the first version re-read at most 100 and dropped the
   rest); it reads around the current row instead only when that row was in view and has left the rows held.
   **The list stays where the person scrolled it, by item**: of the rows in view, the one that moved least keeps its place
   on the screen, so an item leaving or joining the queue above does not slide the list. It jumps to the current row
   only on the first hello, on 🎯 Now, and when another item starts playing while the current row was in view; a hello
   again after a blip keeps the list where the person left it. ⬆️ Earlier, ⬇️ Later or 🎯 Now pressed while rows are
   being read is done after that read. Titles wrap; every state line starts with an emoji; below 760 px wide the panel
   sits under the page. **While a video plays on the page, the 📜 Queue button that brings a hidden panel back shows and
   fades with the bar** (mouse or any key), so nothing stays over the picture; everywhere else it always shows. The
   waiting panel ends where the bar and the status line begin, whose heights the page measures, and scrolls when it
   does not fit, so 🔀 Switch phone can be reached on a phone and in a short window.
7. **Logs.** Every command logs `dewidebug <what>, asked by the PC screen page "<name>" (<id>) from <address>` with
   its outcome (handed over, or refused and why); `PcScreens` logs the player's state before it acts and
   `PhoneScreenQueue` logs a row's position, its item and whether it had moved. Each queue read logs what was asked and
   sent. The first command from a page (not a seek in its own video) is a first use, `SCREEN_PAGE_COMMAND`.

## Consequences

- Every new route needs the screen key, as every other call does, and works on the LAN address and under the relay
  session path (ADR 221).
- The page sees at most 100 rows a read; at 6,869 rows a read slices the in-memory list and builds 40 rows' facts,
  and paging costs nothing per row the page does not show. A queue change triggers one read of every row the page
  holds, in reads of 100, within a second: 40 rows by default, more only after ⬇️ Later or ⬆️ Earlier, and never more
  than 300 rows, so three reads.
- If every row in view is let go (⬇️ Later pressed many times without scrolling), the list has no row to hold on to and
  shows the nearest rows it still has.
- Any change to the queue's state, a played mark, the shield, a learned length, a stream's phase or a show's picture
  bumps the version, including ones the rows on screen do not show; the page then reads the same rows again. Cheap at
  40 rows, and simpler than diffing. Lengths can be learned several a second while the app's lists fill in; the page
  sees the version once a second, so that costs it at most one read of its rows a second.
- The controls act on whatever plays, wherever it plays; ▶️ with nothing loaded starts the queue's current item on
  the phone (or wherever playback is routed), not on this screen: ▶️ Watch here is still the way to play it here.
- Not tested in a real phone and browser together: JVM tests cover the routes, the parsing, the mapping to the
  transport, the queue's rows and the tap's `jumpTo`; `tools/cast-bench/screen/queue-screen.sh` drives the real page in
  a headless Chromium against a stand-in phone with a 6,869-row queue, and CI runs it (the job "PC screen page
  (browser)"). `ScreenControls`, what runs a command on the player, is tested on the JVM against a recorded player;
  `PlaybackService`'s own wiring of it (which player is current, and the skip to the app) is not.

## Tests

`:core:cast` `ScreenLinkQueueAndControlsTest` (18: the key, every control, the old and new seek, refusals, strangers,
an older tab, a row tap and its refusal, paging and the cap, the version, the Pi's refusals, the moving position, the
first use, the transport mapping, ▶️ with nothing loaded and with an empty queue, a screen that said goodbye);
`ScreenLinkTest`'s three seek tests unchanged and green; `:core:playback` `ScreenControlsTest` (8, a recorded player: each key makes its own call and
no other, next and previous go only to the queue, the keys act on the TV while one plays and not on the phone's player,
and with no player nothing happens); `:app` `PhoneScreenQueueTest` (19, a real `PlaybackQueue` of
up to 6,869 rows: the page around the place, the tail, the shield and its blurred picture, a learned length, a show's
picture and a live item as the Queue tab's rules give them, played states, the version on a played mark and a shield
change but not a progress save, on a learned length, a show's picture and a stream that goes live or ends but not one
seen live again, a queue that changes while its rows are being read, a tap ends as the Queue tab's row tap does on a second queue and player, a moved row,
a row that moves between the tap and the jump (on the page and in the Queue tab), a gone row, ▶️ with nothing loaded
and an empty queue, a second ▶️ before the first start has run and while its video is still being looked up, a start
that never ends holding back ▶️ for 25 s and no longer, the version).

**The page in a browser, in CI (since 23 Dec 2026).** The `ci.yml` job "PC screen page (browser)" runs
`tools/cast-bench/screen/queue-screen.sh` with a pinned Playwright on every Totum change: 58 checks on the LAN shape and
the same 58 on the relay shape. A failed check fails the job, and a build only becomes the stable release when it passed.
On a pull request it keeps three pictures of the page and the log of every check. The stand-in phone does its own
ignoring of a second ▶️, so the browser run proves that the page sends it and says "⏳ Starting…"; the phone's own guard
is proved by the JVM tests.

**After the Opus review (22 Dec 2026).** Seen red against the branch before it: "a screen that said goodbye is
refused a command" (`expected:<[400, 400]> but was:<[200, 200]>`); ▶️ with nothing loaded (`expected:<1> but was:<0>`
asks of the queue; the empty queue `expected:<400> but was:<200>`); the `blur` field; "the learned length
expected:<1:02:03> but was:<null>"; the shielded picture (`expected:<[false, true, false]> but was:<[false, false,
false]>`); "✅ Played did not move the version from 2"; the row that moved between the tap and the jump, on the page and
in the Queue tab (`expected:<ep:2[0]> but was:<ep:2[1]>`, both); ▶️ starting nothing (`List is empty`). The test that
"plays as a tap in the Queue tab does" had built both queues on one fake player; it now uses two and compares the
cursor, the place and what each player was asked to play (it passed before and after: it is a truer assertion, not a
fix). The page rig (`tools/cast-bench/screen/queue-screen.sh`, LAN and relay) gained checks for rows past 100 kept and
the list left where it was scrolled after a queue change, a hello again after a blip that does not jump, 🎯 Now, and
the controls and ▶️ with nothing loaded: run against the page from before, all five of those fail on both shapes (100
of 160 rows kept, the scroll moved, 40 rows and the scroll reset after the hello, no controls with nothing loaded);
against the page of that day all 37 checks passed on both.
