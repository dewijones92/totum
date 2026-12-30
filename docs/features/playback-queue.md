---
title: Playback queue
kind: feature
area: playback
status: shipped
updated: 2026-12-30
---

# Playback queue

> **What is where in the title row (28 Dec 2026).** The row has filter, jump to playing, search and **More**. Sort, both shuffles, Put in
> order, Collapse all, Send to…, music ⇄ talk, Explore, Clear all and Ask are in **More**, by name ([ADR 312](../adr/0312-extras-fold-to-one-line-and-a-title-row-keeps-few-actions-beside-one-more-menu.md)).
> Where this doc says "the header's button" for one of those, it is now an item of that menu.

One up-next list for both pillars (`app/…/queue/PlaybackQueue.kt`), persisted and restored at
launch. This doc started on 2026-09-26 with the row actions; the rest of the queue's behaviour is
still described in the code and in `offline-queue.md`.

## In a very big group (ADR 325, 28 Dec 2026)

- The heading of the group you are in **stays at the top of the list** with its fold, shuffle and menu, until the next one pushes it
  away. So does "Added by you". To drag a group, scroll to where its heading belongs: the handle is only there.
- **Fold** from there, and you are at that heading. **Move** or **remove** the group from there, and what came after it takes its
  place. The list does not run to the start of the queue.
- A row's own menu has **Group: <name>**, which opens the group's menu. It works in a filtered list too.
- With very large letters the heading held at the top is shorter: its name, the fold and the menu.
- Removing a group asks first and has to be held. It has no undo.

## One queue page, for the phone and every device (ADR 260, 24 Dec 2026)

Dewi: *"I want the queue to have exactly the same functionality, moving items, groups etc, working exactly the same but just a
different colour."*

- The Queue tab shows one page (`QueuePage`) whichever device is chosen, in that device's colour. On a TV, a speaker or a browser
  you can drag a row or a group, move to the top or bottom, play instead, shuffle, sort, filter, select several, fold groups,
  put in order, clear all, and undo.
- A change to a device shows at once, then goes to the Pi. If the Pi refuses it, the row goes back and a message says why.
- Every change is one `QueueEdit`, made by the same code on the phone and on the Pi.
- Not on a device: auto-download, Keep at home, Pull new, Send to phone, Send to, Tune, random starts, Explore, Listen/Watch.
- Removing what a device is playing starts its next item. Clear all stops the device.
- With a Pi not yet updated, order changes and removals work and the rest says "⚠️ The home server needs updating for this".

## A group looks like one thing, 24 Dec 2026 (ADR 268)

Dewi: *"I think this song is in the group but it doesn't look like it"*. Every queue group is one tinted panel with a bar down its
start edge, from its header to its last row on screen, with a gap before the next one. The group that is playing is orange (on a
device, that device's colour), the others are neutral, and songs in no group sit on the plain background.

- **Folded and playing:** the song is inside the panel, straight under the header, labelled "▶️ Now playing from this group".
  "🙈 N items hidden" counts the group's songs that are not on screen.
- **The same everywhere:** the phone's queue, a device's queue and Up next in the player (which now has group headings) share one rule
  (`groupPlaces`) and one look (`Modifier.groupPanel`).
- **A filtered row** has no header above it, so it says "📂 In <group>". TalkBack hears the group on every row of a panel.
- **Dragging:** a lifted row leaves the panel until it is dropped. The panel never changes a row's height.
  The lifted row's shadow is its card's shape, not the width of the screen.
- Logged: `dewidebug the queue draws N group panel(s), N group(s) folded; what is playing is in <group id>, which hides N`.
- Tests: `GroupPlacesTest` (JVM), `WhatIsInAGroupLooksInItTest` (instrumented, with pictures).

## Queue placement, 12 Dec 2026 (ADR 243)

Dewi's morning workflow, four changes that share one idea: the person says where something goes in the queue.

- **Put what's playing after this one.** A row's menu, on the phone's Queue tab, on a device's Queue page and in both players'
  Up next, has "Put what's playing after this one" on every row that is not the playing one. The playing entry moves to
  directly behind that row (a row above it takes it up, a row below takes it down), stays the playing entry and keeps its
  position, so playback is untouched. A group the move splits keeps its entries and labels. A snackbar offers Undo. The rule is
  `QueueSnapshot.placingCurrentAfter` (`:core:data`), sent as `QueueEdit.CurrentAfter` on the phone and to a Pi deck alike
  (the playing item the phone saw goes with it; stale means a 409 and nothing moves). Seen only in tests so far (no emulator for this pack).
- **Play next moves what is already queued.** Play next on an item that is already in the queue (and not the playing one)
  moves it into the Play next chain and says "moved up to play next, was #5, now #2", from every entry point (row menu, item
  page, notification action, pin tile) and on a device. It used to toast "already queued" and offer Move up (the section
  "Adding something already queued asks first" below still describes Add to queue, which keeps that offer).
- **A row tap that plays a run asks.** The Videos / Audio list on the phone, a Jellyfin list, a local playlist's "play from
  here", an Ask card's rows, the Downloads rows of a torrent group at home, a torrent search hit and an audiobook (Play or a
  chapter) ask Now / After this one / End through the one chooser. Now does what the tap always did; After and End queue the
  tapped row and the rest as one group. Single-item Play, a Jellyfin episode that plays its series and the Shorts reel's own
  binding stay direct (ADR 108 exceptions).
- **A device's Queue page opens on what is playing**, like the phone's, and its playing row wears the same "Now playing"
  label with the equaliser and the progress bar. Switching the device chip jumps again.
- Logged: `dewidebug current placed after`, `dewidebug put the playing item after`, `dewidebug play-next of <id>: already
  queued, moved from #a to #b`, `dewidebug play-from-here <entry point>`, `dewidebug the jump on open for <queue> waits`.
- Tests: `PlacingCurrentAfterTest`, `PlaceCurrentAfterOnThePhoneTest`, `PlayNextMovesWhatIsQueuedTest`, `PlayFromHereTest`,
  `TargetDeckPlaceCurrentAfterTest`, `TargetDeckPlayNextStackTest`; instrumented
  `RemoteQueueTest` (opens on the playing row, the row menu sends the edit).

## Play next stacks (ADR 195)

Dewi, 2026-11-27: Play next on A, then B, then C plays A, B, C (it used to play C, B, A). Play next puts the item
straight after the **last item you put next**, as long as that item is still queued, still ahead of the playing item and
the same item is still playing; otherwise straight after the playing item. A group (an album, a playlist, a multi-select)
goes in as one block and the next Play next lands after it. The chain starts again when the playing item changes, the last
item is removed, or it has been dragged behind the playing item. There is no extra menu option.

- **One rule** (`placingNext` in `:core:data`), used by every way in: item menus in every list, multi-select, search, Shorts,
  pins and albums (`playNext`, `playNextAll`), "Move up" on an already-queued item, a queue group header's Play next, and a
  Pi target's queue (`QueueMode.NEXT` on a `TargetDeck`, so Play on… behaves the same). Play now on a target still starts the
  item at once, straight after what is playing.
- **Remembered across a restart** in a small preferences value (`stack_tail`, `stack_behind` in `totum_queue_place`), and
  on a Pi target in the deck's own saved state.
- Logged: `dewidebug play-next: N item(s) [ids] at #i of size (anchor X | head: why) [place= via <how the place was found>
  playing= tail=]`.
- Tests: `PlayNextStacksInOrderTest`, `PlayNextStacksOnThePhoneTest`, `PlayNextChainSurvivesARestartTest`,
  `TargetDeckPlayNextStackTest`.
- Seen on `totum-api35` (27 Nov 2026): three single Play nexts sent one at a time through a debug broadcast
  (`DEBUG_PLAY_NEXT`, debug builds only) into an empty queue list A, B, C in that order, at 1080x2400 and 320x640@160
  (screenshots are scratch: `play-next-order-big.png`, `play-next-order-small.png`).

## Bulk plays ask where they go (ADR 203, 2026-12-02)

Dewi, 2026-12-02: *"if we press shuffle on an artist I want an option to do that after the current item … across the
board … maybe ask me oh play now or after this"*. Every bulk play asks one question through ONE dialog
(`PlacementChooser` + `PlacementChoiceAsk`, mounted in `ShellOverlays`) and goes in through ONE entry
(`PlaybackQueue.placeAll`):

- **▶️ Now** plays the run at once (today's behaviour); **⏭️ After this one** puts it behind the playing item and any Play
  next chain (the ADR 195 rule), leaving the current item to finish; **➕ End of queue** appends it. The last pick is
  highlighted ("Last chosen") and remembered across restarts (`AppPreferences.playPlacement`) and in the settings backup
  (`playPlacement`; an older backup without it restores fine and keeps Now), but every choice is offered.
- **On a Pi target** the placement is sent as `QueueMode` PLAY, NEXT or END through the same redirect Play next and Add to
  queue already use; the deck applies it with the same `placingRun` the phone does. An idle deck starts the first item.
- **A shuffle asks once**: the random-starts tick sits in the placement dialog, and a shuffled run keeps its shuffled order
  wherever it lands. A channel's dialog also carries a 🎬 Include Shorts tick (shown only when the source has Shorts),
  so a channel shuffle is still one dialog. From 2026-12-03 the tick opens as it was last left
  (`AppPreferences.shuffleIncludeShorts`, in the settings backup; an older backup keeps it unticked); cancelling, or a
  dialog that offers no Shorts tick, leaves it alone. The 🎲 random-starts tick is remembered the same way from 2026-12-03
  (`AppPreferences.shuffleRandomStarts`, stored as `shuffle_random_starts`, in the settings backup; an older backup keeps it
  unticked), written only by a dialog that offers it; the session-only `LastShuffleChoice` of ADR 46 is gone, and the
  queue's own Shuffle dialog opens on the same stored value.
- **Where it asks**: artist Play and Shuffle all songs, See all songs Play and Shuffle, album Play and Shuffle, local playlist
  Play all, Library albums on this phone, Ask card Play all, Shuffle all on a channel, podcast feed, group and the bulk
  Subscriptions action, and pinned rows / tile menu for pins that play a run. **Radio, Mix and Discover stations ask too**
  (asked inside `MusicRadio`, before anything is fetched; Cancel starts nothing), and so do the Radio, Discover and Artist
  pins and the tile menu's radio and Discover actions. A station's top-ups keep appending to its run and never ask again.
  **From 2026-12-12 (ADR 243) a row tap that plays the rest of a list asks too** (see "Queue placement" above).
  **It does not ask** on a single item, the buttons that already name their placement (Add to end, Queue all,
  Play next, Add to queue), resumes, the Shorts reel, Kid TV, home-screen shortcuts and the music-toggle pin.
- **With nothing loaded, After and End start the run too** (queue empty, no player state, or the current item ended). One
  rule, `PlayPlacement.somethingLoaded` + `PlayPlacement.startsRun`, used by the phone and by a Pi deck. **A paused item is
  loaded**, on the phone and (from 2026-12-03) on a Pi deck, so After and End only queue the run and leave the pause alone;
  Now always starts it. On a deck "ended" means the queue ran off its end (or a sleep timer stopped it after the last
  item); a start still waiting for the link counts as loaded.
- Logged: `dewidebug placement: <entry point> "<title>" xN -> <placement> [remembered= changed= shuffles= randomStarts=
  includeShorts= shortsWasRemembered= shortsNowRemembered=]`, `dewidebug place-all <placement> xN: <reason> -> the run starts |
  the run only queues`, and `dewidebug place-all <placement> xN: first item now at #i of M on this phone (playing #p)`. A deck
  logs `dewidebug <id>: place-all <mode> xN: <reason> [playing= hadCurrentItem= startWaiting= currentEnded=] -> ...`.
- Tests: `PlayPlacementTest` (`:core:data`), `PlaceAllWhereTheListenerChoseTest`, `PlacementChooserTest`,
  `PreferenceBackupTest` (`:app`), `TargetDeckPlacementTest` (`:cli`), `PlacementChoiceTest`, `PlayPlacementPreferenceTest`
  (instrumented).

## Put in order (2026-12-11, [ADR 233](../adr/0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md))

Dewi, 11 Dec 2026 (top priority): *"each morning I download a load of episodes from YouTube into my queue but they're not in
the right order. I want to specify: that item is position number one, that is position number two, that is three … easily
assign first, second, third, fourth without dragging … use sensible decisions"*. The choices are Claude's, from "sensible
decisions", and none was put to Dewi.

- **How:** the Queue header's **Put in order** icon (a numbered list; offered when the list has two or more items) starts a numbering mode. Tap a
  row and it gets the next number, a badge over its artwork; tap a numbered row and its number goes and the later ones move
  down. A bar under the header says "🔢 3 in order" and that tapping a row to play it is paused, with **Done**, **Clear** and
  **Cancel** (Back is Cancel; Done waits for at least one number). A row's ⋮ menu offers **🔢 Put in order from here**, which
  starts the mode with that row as 1. A bulk selection in progress is cleared when the mode starts; the drag grips are hidden
  while it is on. **Choose a number** (18 Dec 2026): while numbering, hold any row (TalkBack: its "Choose its number" action)
  and "🔢 Make this number…" offers a button for every number in use plus the next (a numbered row of N numbered gets 1 to N,
  an unnumbered one 1 to N+1; its own number is shown as the current one). Each number is the rows' own orange badge
  circle (`OrderNumberCircle`, the one the row's `OrderBadge` draws), filled for the row's current number and outlined for
  the others, in a 48 dp tap target, wrapping onto more lines as the numbers grow. The row takes the number picked and the rows from
  there on move down one; a numbered row moved from one number to another shifts the ones it passes, as a list move does (X1 Y2
  Z3, hold W, pick 2: X1 W2 Y3 Z4; hold Z, pick 1: Z1 X2 W3 Y4). Cancel on the chooser changes nothing. Outside the mode a hold
  does what it did (a bulk selection on the phone's list, the row's menu on a device's list); while numbering it used to open
  the row's menu, which is still on the ⋮ button.
- **Refine (29 Dec 2026):** from two numbers on, **↕️ Refine** on the bar opens a page over the whole app with only the numbered
  rows, small, in their order. Drag a row by its grip, or hold it and drag. Touch its number to choose another. ✕ takes its
  number away. **Done** places them as the bar's Done does, with the same Undo; Back and the arrow return to the numbering with
  the new order. A screen reader hears the number and can move a row up, down, to the top and to the end. The list is the one
  that rearranges the pins, `ui/common/RearrangeList.kt`. About ten rows fit on a phone of 360x800 dp. With
  the large letters the rows have no picture, so that the title has more width.
- **A tap numbers every row (29 Dec 2026),** also one that cannot play here, such as a file on another device. Before, only holding
  such a row did.
- **Little height (29 Dec 2026):** on a phone on its side, or a small one with the largest letters, the bar is the count and the
  buttons only, and the header of the page makes way while you number, so that a row still shows.
- **The numbers stay (29 Dec 2026):** another tab, another queue, the player or the app in the background keeps them, for each
  queue on its own (`OrderPicksOfQueues`). They go with Done, Cancel, Back while the queue is in front, when the queue has nothing
  left, or when the app's process ends. Before, leaving the tab cancelled them.
- **Where the numbered rows go:** straight after the queue's place (the playing item; after a peek or a removal, the
  remembered place; with neither, the very top), in number order. The playing item is never moved, so it keeps playing; you may
  number it (it stays and the rest follow it). Everything not numbered keeps its relative order behind them. A numbered item
  taken out of a group splits the run, as a drag does. The play-next chain starts again, so a Play next afterwards goes straight
  after the playing item, before the numbered rows. One diff save writes it ([ADR 226](../adr/0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md)).
- **Undo:** the snackbar says "🔢 N put in order at the front of the queue" with Undo (the one `SnackbarOffers`, ADR 128).
  On the phone it restores the exact previous snapshot and is refused, with a message, once the queue has changed; on a device
  the phone sends `RESTORE_ORDER` with the ids it held before.
- **Every queue view:** the phone's list (filters, the offline chip and collapsed groups included: the numbering is by item)
  and a device's list (any target: speaker, TV, Chromecast, DLNA, AirPlay, Kodi, Jellyfin app, browser) share `OrderPicks`,
  the bar, the badge and the header button. A device is sent `PLACE_IN_ORDER` and its deck applies the same
  `placingInOrder`; the Pi must be on this build for that. The player's Up next does not offer it.
- **There is no sort mode to leave:** the queue's sort is a one-off reorder with an Undo ([ADR 66](../adr/0066-one-sort-and-filter-menu-everywhere.md)),
  so Done has nothing to switch to "manual order".
- **Logged:** `dewidebug put in order on <queue>: placed N of M numbered, after the playing item <id> | after the remembered
  place <id> | at the top [newFirst= oldPositions= left= size= cursor=]`, a `cancelled (<why>) with N numbered` line, and a line
  for each tap, start, Clear, send and undo; a hold logs `<id> (row #i) asked for its number, offering 1..N [its number= numbered=]`,
  and a pick `<id> chose number k (had number j | no number), m other row(s) moved [numbered=]`, `is already number k, nothing
  moved`, `asked for number k, outside 1..N, so it takes …` or `chose no number, nothing changed`.
- **At Dewi's scale (about 5,860 queued):** the operation is one pass over the list and one diff save. With gapped positions
  (ADR 239, 12 Dec 2026) the save writes only the rows whose position had to change: the numbered rows that moved, not every row
  between the place and the furthest numbered row as it did while positions were dense; it was not timed on a device. Numbering
  itself is a list of ids, and a row's number is one lookup in a list as long as the numbers given.
- **Tests:** `PlacingInOrderTest` (`:core:data`), `PutInOrderOnThePhoneTest`, `PutInOrderChooseANumberTest` and `RefineTheOrderRulesTest` (`:app`),
  `TargetDeckPutInOrderTest` (`:cli`), `PutInOrderTest`, `RefineTheOrderTest` and `ARowHeldAtTheEdgeTest` (instrumented).

## Gapless hand-over

Since 2026-10-07 ([ADR 20](../adr/0020-gapless-queue-the-player-holds-the-next-item.md)): in an item's last
75 s (45 s until 2026-10-28, now longer than the 60 s silent tail that can end an item early), on Wi-Fi or when the next item is downloaded, the next item is routed as usual and put in line in the
player, which crosses over by itself with no rebuild; the queue then adopts it. Settings › Queue ›
**Gapless queue** (on by default) turns it off. Not armed with auto-play next off or the sleep timer set to
stop after this item. Every decision is a `dewidebug [gapless]` line. Only this phone and a Chromecast can line up a next item, so on every other
device it is not armed, and the next item starts with a short gap (30 Dec 2026, [ADR 362](../adr/0362-a-control-shows-what-was-given.md)).

## What a queue row can do

Tap a row to jump to it: the cursor moves there and nothing is reordered. The jump names the row's item
(`jumpTo(index, expected = id)`) and checks it again when it runs, after the queue has loaded: a row that moved in between
still plays the item tapped, and one that left plays nothing, each logged as `[queue] dewidebug jump to row #… (…): …`
(2026-12-22, ADR 254: the PC screen page's row tap takes the same path; before, a change between the tap and the jump
played whatever had taken that index). The row's ⋮ sheet adds:

| Action | What happens |
|---|---|
| **Play now, then back to what's playing** | The row takes the now-playing slot and starts; what was playing drops one place and is up next, resuming where it was. Offered on every row except the playing one, when something is playing or marked as playing |
| Play next | Moves the row to just after the last item you put next, else just after the playing item ([ADR 195](../adr/0195-play-next-stacks-in-the-order-you-chose.md)) |
| **Put what's playing after this one** | What is playing moves to directly behind this row and keeps playing, with Undo. Offered on every row except the playing one, on a device's page too ([ADR 243](../adr/0243-queue-placement-put-the-playing-item-after-a-row-play-next-moves-what-is-queued-a-row-tap-asks-and-a-device-queue-opens-on-what-is-playing.md)) |
| Remove from queue | Removes it, with Undo in a snackbar |
| Move to top / Move to bottom | Reorders it |

**Dragging** (ADR 40): the ≡ grip drags a row; it follows the finger by the list's real positions, the other
rows slide aside, and holding it at an edge scrolls. A group header's ≡ drags the **whole group** (it folds
first). While any drag is in flight a split group's second header is hidden, so the layout cannot shift under
the finger.

**Music ⇄ talk** (ADR 42): 🎵 / 🎙️ in the mini player, the full player's Up next, the Queue header and the
media notification jumps to the other kind within the queue (the one left last, else the nearest); with no
music queued it plays the newest music from Recently. `dewidebug [switch]` lines say what it chose and why.

**Groups** (ADR 40; Dewi, 2026-10-14: *"i want to be able to shuffle them and move them (just like any other
queue item)"*): a group header's ⋮ has Play next, Move to top, Move to bottom, Shuffle this group and Remove
these. A group moves as one block, gathered in order even if it had been split. The Queue header's 🔀 asks
**Shuffle up next** or **Shuffle the order of groups** when up next has a group (each group stays together and
in order). Neither touches what has played or what is playing.

A group keeps what has played (Dewi, 2026-10-14: *"I don't want the group to shrink if I've played
things"*): playing through it and tapping a song already in it both leave the song in its group.
`QueueGroupPlaybackTest`.

A group header's 🔀 shuffles the whole group and plays it (ADR 40, amended 2026-10-14); never the same song
again when the group is already playing.

**Play now, then back to what's playing** (Dewi, 2026-09-26: *"an option on a queue item to move it
in to the position of the current in play one? And the current in play one just moves down one
position"*):

- Acts on the entry the row shows, matched **by item id** (as removal and de-duplication are), never
  by an index read at composition. That index is stale the moment anything above it moves, which is
  how one swipe once removed several rows.
- "What is playing" is the item the player has, or, only when the player has nothing loaded
  (straight after a restart), the entry the queue shows as **Now playing**. The screen and the action
  agree on which one moves down; the first on-device try found that they did not. When the playing
  item has been taken out of the queue, nothing already heard is promoted: the chosen entry plays
  where it is.
- **If the chosen entry will not play** (offline with no copy, a failed resolve), the queue is put
  back as it was, with what is still playing as current, so it does not replay when it ends.
- An entry that has already left the queue plays nothing. On the playing entry it changes nothing.
- Every use logs `[queue] play-instead: …` with the slot the entry took, and whether the one moved
  down was playing or only marked as playing.

Tests: `PlayInsteadOfCurrentTest` (9): after the current, before it, after a restart with nothing
loaded, nothing marked at all, the playing entry itself, an entry that has left, what was playing
coming back when the chosen entry ends, a chosen entry that will not play, and the playing row
having been removed. Two failed against what a tap does today (jump to it); the restart case
failed against the first version; the refusal and removed-row cases failed until the review fixes.
Checked on the emulator twice: two rows swapped, and in a queue of three the chosen one took the
playing slot with the playing one next.

## Titles after an offline share

A shared link queued under its placeholder title learns its metadata in the background once the
network returns, even when its audio was downloaded and playback takes the local-file route. The
same repair reaches downloads kept only in Library. See [shared-link metadata](shared-link-metadata.md).

## Changing the playing item's mode

The player Watch/Listen buttons and a mode action on the playing row reroute the actual playing
item through the shared queue, retaining its current position and queue slot. A stale item id is
ignored. A mode change disarms the prepared successor so it can be routed for the new mode.
Shorts uses this same route to request the picture for the playing short without changing the
saved playback mode. It requests the picture once per playing item, so recovery can keep audio
playing after a failed picture without the reel requesting it again. A full downloaded video stays on disk in Listen mode, with its video track disabled; switching
back to Watch restores that track. An audio-only copy can switch to its stream for Watch.
Every local-file play clears the launcher's previous stream choices and forwards its resume point.
The file route carries an explicit audio-only flag. A podcast enclosure can contain video, so its
picture is retained unless Listen or an audio-only copy requires sound alone. Immediate playback
and gapless preparation apply the same flag.

Sponsor refresh returns the latest segment list even when a concurrent download refresh has
already stored it. The player keeps updates arriving before its asynchronous resume lookup finishes.

These repairs ship in [v0.1.603](https://github.com/dewijones92/totum/releases/tag/v0.1.603),
verified on 2026-10-12 with failing-before/passing-after regressions, real-player and Shorts cases,
and the paired playback/queue comparison. Release attempt `v0.1.602` remains withdrawn from stable
updates; 603 includes the podcast-picture correction and passes the full local gate, affected
device cases and fresh paired soak criteria. Its downloaded APK version, signature and release
commit were verified.
CI's build and offline device suites passed. The separate live-streaming suite remains red on
a repeated long-video stall and a SABR failure also present in 601; those streaming issues remain open.
See [current phone findings](../todos/playback-defects-0.1.601.md).

## Jump to what's playing, and collapse all (2026-10-15)

Dewi asked for a button to scroll the queue to the playing item, and one to collapse every group. The header has
⌖ (jump), which also runs each time the Queue tab opens, and a collapse-all / expand-all toggle shown when the queue
has groups. Jumping expands the playing item's group if it is collapsed, scrolls to the row the list draws for it
(`playingRowIndex`, taken from `queueRows` itself), then settles on the row by its key. The collapsed set now lives
above the header, so the toggle and the list share it. Logged: `jumped to the playing item on this phone (…): row N key=…, found at M`.

**Just after the page opens it looks once more (29 Dec 2026; the choice is Claude's).** An item asked for on another tab, or by back and
forward, reaches the queue a moment later, so a page opened at once jumped for the old item and stayed there. When another item becomes
the playing one within 5 seconds of opening and the list has not been moved, it jumps to that one too, if nothing of its row is on the screen: a row that shows in part may be the one that was just tapped.
Later than that, or once the list was moved, it stays: it would move under somebody who is reading it. Logged: `another item
started just after the queue opened`, or `another item started just after <queue> opened; the list was moved, so it stays`. Tests: `JumpToPlayingLandsOnItTest`.

**A device's queue has the same button (2026-12-02, [ADR 180](../adr/0180-the-selected-device-owns-the-dock-bar-and-the-remote-page-is-a-card-over-its-list.md), amended).**
Dewi: *"the Target icon that skips to the current playing item within the queue? Yeah that's not within other cues and it should
be."* The remote page of a Pi target (speaker, TV, Chromecast, DLNA, AirPlay, Kodi, Jellyfin app, browser: they all share it) shows
the same ⌖ at the right of a slim row above its list, which slides away on scrolling down and returns on scrolling up. It only
scrolls (a jump sent to the target would restart the item) and logs `jumped to the playing item on target <id> (…)`. The phone's
jump when the tab opens is not repeated there: the remote page opens on its card ([ADR 108](../adr/0108-consistent-everywhere-and-its-recorded-exceptions.md)).

> 🐛 **The playing item vanished in a collapsed group. Fixed 2026-10-31.** Report 20261031T073503-745b9438 (v0.1.778):
> *"it says … added by you, but there's nothing there. It plays the wrong thing … [the Mallet] film isn't visible"*. A
> collapsed group is drawn once, at its first run, with no rows, so the Mallet pack's third run (5717, the playing
> item) had no header and no row: "➕ Added by you · 39" followed Percy Hutchins directly. Collapsing was not logged,
> so the report could not show it (most likely collapse all after the queue opened, since the open-time jump found the
> row). Now `queueRows` never hides the playing item: its row is drawn, under a header for its run, however collapsed
> its group is; and collapsing, expanding and collapse all are logged (`collapsed group …`, `collapse all: N of M`).

> 🐛 **The jump missed in a long queue. Fixed 2026-10-30.** Report 20261030T080734-101ffbf8 (v0.1.755, 5,739 items):
> *"when I press the target icon … it doesn't scroll down"*, logged `estimate 62, not on screen after the estimate`.
> The estimate was a second copy of the list's layout that never learnt the "➕ Added by you" headings (ADR 62) or the
> top spacer, so it fell one row short per ungrouped run above the playing item. It now comes from `queueRows`.
> Tests: `PlayingRowIndexTest` (rows worked out by hand, seen red: row 0 for row 2) and `JumpToPlayingLandsOnItTest`
> on the device (20 runs above the playing item: old code `estimate 99, not on screen`, now `row 121, found at 121`).

## A tap that cannot play says so (2026-10-15)

A queue tap, play now or play all that cannot start says so: ❌ Couldn't play "X": not downloaded and no
network / its stream will not play / YouTube gave no stream. Signed out it is "🔑 Sign in to play this: Library → Account". An
automatic advance or a gapless adoption stays quiet. `PlaybackQueue.refusedTaps`, told by `TellRefusedTaps`.
Test: `ARefusedTapSaysSoTest`.

## ⏳ Starting… (2026-10-15)

From the tap until the play lands or fails, the queue publishes what is starting (`PlaybackQueue.starting`,
`PlayAttempts`): the mini player shows the tapped title with "⏳ Starting…" and a spinner, and its queue row says
the same. The log says how long it took (`"X" started 2140ms after the tap`). Report 0.1.625 showed a song tapped
about 40 times while it resolved, because nothing on screen changed. Only a tap shows it (automatic plays are quiet), and any other item becoming current clears it; with nothing played yet, the dock shows a starting bar instead. Tests: `PlayAttemptsTest`, `ARefusedTapSaysSoTest`, `DockStartingTest` (device).

## The queue keeps its place through an excursion (2026-10-15)

A peek (a one-off Watch/Listen, or Explore's related videos) records the queue item it left (`QueueSnapshot.anchor`);
gapless, auto-advance, Next and recovery all carry on from the item after it, Up next lists what follows it, and it
survives a restart. Choosing a queue item clears it. Gapless also stays off while Explore is on ("Explore is on: a
related video follows, not the queue's next"). See ADR 56.

**A refused peek leaves the playing item current** (Dewi's decision, 9 Dec 2026). If the peek will not play (no stream,
offline, a refusal), the cursor, the remembered place and the playing item go back to what they were, so Up next, Next and
the next peek carry on as before; a peek that starts is unchanged. Logged as `dewidebug refused peek of <id>: …`. Test:
`ARefusedPeekKeepsThePlayingItemTest`.

## New uploads (2026-10-15)

A shuffle-all group keeps receiving its sources' new uploads, next in the group (when the whole group is behind
what is playing they join the end of its own section and never play next, 2026-11-20), and sources switched into the inbox
(their page's 📥 button, Settings → 📥 New uploads, or every subscription) feed a "📥 New" group at the end. Checked
every 2 hours on Wi-Fi, on opening, or by ⋮ → 🔄 Pull new uploads. See [ADR 59](../adr/0059-new-uploads-flow-into-shuffled-groups-and-an-inbox.md).

## Headings, sorting and staying in kind (2026-10-16)

- A run of items you added yourself, in a queue that has groups, sits under "➕ Added by you · N"; the group holding the
  playing item is tinted (since 24 Dec 2026 down to its last row, ADR 268), titled "▶️ <group>", and says "🔊 Playing now" or "⏸️ Paused here" ([ADR 63](../adr/0063-the-queue-says-whose-each-run-is.md)).
- Auto-play and gapless arming stay in music or in talk; the other kind is passed over and stays queued; with only the
  other kind left, Explore takes over if on, else the queue stops ([ADR 64](../adr/0064-auto-play-stays-in-music-or-talk.md)).
- With auto-play next off the queue stays at the end of an item, unless repeat one plays it again. When that setting is the only reason
  and something would follow, the player, the small player and the card of the TV say so, with a button that turns it on and goes on
  (29 Dec 2026, [ADR 336](../adr/0336-a-device-that-goes-away-by-itself-leaves-the-item-paused-on-the-phone.md)). Tests: `AutoAdvancerTest`, `NextLineTest`, `QueueStaysLineTest`.
- The header's sort sheet sorts every group within itself; a group's ⋮ sorts that group. Both change the play order
  after the playing item, with Undo; its filters only hide rows ([sort-and-filter.md](sort-and-filter.md)).
- The header's buttons wrap under the title; the title used to be squeezed to one letter at phone width.

## Group parity (2026-10-22)

Dewi: *"operations on my whole queue, I want replicated to subsets of the queue, i.e. the groups"*. A group's ⋮ now
also has **☑️ Select these** (every item of the group selected, so every bulk action works on a group: download,
add to playlist, remove, mark played or unplayed), **↩️ Start again** (the group's items marked unplayed, positions
cleared), and **remove group asks first** (hold to confirm, like clearing the queue). The repeat picker gains
**🔁 This group**: when the group's last item ends, its first plays again (`repeatGroupAfter`, `RepeatGroupTest`);
gapless does not arm past a group's last item while it is on. Start again on a YouTube item clears the app's
position; the account's own watched position can still resume it.

## Shuffle together (2026-10-22)

Dewi: *"select multiple and shuffle them … artist A, artist B … just shuffle them both"*. With two or more items
ticked (☑️ Select these on each group, or single rows), the selection bar offers **🔀 Shuffle together**: everything
ticked that is still to play becomes one shuffled group, "🔀 ArtistA + ArtistB" (the source groups' titles; "🔀
Shuffled together" when none had one), placed where the first of them was. The playing item and what has already
played stay where they are. `QueueShuffleTogether.kt`, `ShuffleTogetherTest`; logged as `shuffle together xN as
"…" from {group=count}`. Verified on totum-api35 with two debug groups (7 mixed, the playing video kept in place).

## Reshuffled repeats (2026-10-22)

The repeat picker offers ⚪ Off · 🔁 Queue · 🔀 Queue, reshuffled each round · 🔁 This group · 🔀 This group,
reshuffled each round · 🔂 This one. A reshuffled round mixes the group (or the queue's groups and their items)
again before starting over, never on the item that just ended; logged as `repeat group: "…" reshuffled for its next
round`. Verified on totum-api35 with a three-item group. ADR 27's amendment.

## Rows drawn twice (2026-10-22, not reproduced)

Report 0.1.680 ("queue looks double overlapped"): a screenshot of the queue with rows drawn twice, half-faded and about
half a row apart, just after the queue expanded a 1,400-item group to show the playing item and jumped there. Not
reproduced on totum-api35 (a 28-item queue, the same expand and jump). Two changes: row placement and fade animations
(`animateItem`, applied by `ReorderableItem`) now run only while a drag is in progress, the one time they are needed,
so an expand-and-jump cannot leave half-faded copies; and `WatchForOverlappingRows` checks the settled layout after
every scroll or jump and warns with the rows' keys, offsets and heights if any overlap. If the doubling comes back with
no such warning, it is drawing, not layout. Drag tests (`QueueRowDragTest`, `GroupHeaderShufflePlayTest`) pass.


## Quick skips land on the last press (2026-10-23)

Media keys, the notification and the app's ⏭/⏮ all go through `QueueSkips`, which starts every press at once rather
than waiting for the previous item's lookup; the newest-play guards mean only the last press plays. Media-key skips used
to run one at a time, so a burst of ⏭ marched through the queue one video every ~17 s with "Now playing" a step ahead
of the player ([todo](../todos/now-playing-drifts-after-quick-skips.md)).

## Repeat one and the Shorts reel (2026-11-06)

Opening the Shorts reel switches "🔁 This one" off and says so, like starting an album or a group
(`PlaybackQueue.playAll(endsRepeatOne = …)`; the reel is still not "by you" for the listen offers). Once per opening.

## Every remove can be taken back (2026-11-06)

Removing a queue row offers Undo and puts the row back at the same index. The helper is the app's one
`rememberRemoveWithUndo` (`ui/common/SnackbarOffers.kt`): it takes what to remove, how to describe it and how to put it
back, and shows the Undo on a `SnackbarOffers`. The shell hosts one snackbar for every tab and overlay
(`LocalSnackbarOffers`); the Queue tab and the alarms page keep their own host and pass it in, because both are tested on
their own. The same helper serves the alarms page, Ask's earlier chats and the downloads below. A group delete keeps its
hold to confirm.

Added in the 2026-11-06 consistency sweep: the full player's **Up next ✕** offers the same Undo
(`upNextControls` uses `rememberQueueRemoveWithUndo`), un-pinning and forgetting from Recently (`PinStore.unpin` and
`RecentActions.forget` return a `PinSlot`, Undo puts the tile back in its slot), forgetting a recent search (✕ or
long-press, `HistorySlot`, in search and in every filter, channel, transcript and Ask box), and unticking a channel in a
group's edit sheet (the sheet hosts its own snackbar, because a modal sheet covers the shell's; Undo re-adds the channel at the end of the group).

Up next rows in the player also have the ordinary item menu on a long press (`ItemActionSheet`), like every other row. A row in a group has
"Group: <name>" there too, which opens the menu of that group, as on the queue page (ADR 326; without Select).

### Removing the playing entry (the coordinator's call; Dewi delegated it, 2026-11-06)

Removing the entry that is playing (✕, Remove, 🙅 Not for me) keeps the sound playing, but **no row is shown as playing**:
the cursor is cleared and the queue's place is the entry above (`QueueSnapshot.removingAt` sets `currentIndex` to
`NOTHING_PLAYING` and `anchor` to the entry before it), so the next advance plays what followed the removed entry. Undo
puts the entry back in its old slot **as the current entry** when it is still what is playing and nothing else is current
(`restoreAt`); if something else has started since, it only puts the row back. **🙅 Not for me on what is playing now
skips to the next item** (a rejection should not keep playing; with nothing after it, playback is paused; also the
coordinator's call, Dewi delegated it, 2026-11-06), through `NotForMeRejecter` (`app/…/notforme/`), which also removes and restores the queued files of a torrent pack.
Tests: `PlaybackQueueTest` (removing the playing entry) and `NotForMeRejecterTest`.

## Adding something already queued asks first (2026-11-06)

**Amended 2026-12-12 (ADR 243): `playNext` no longer does this.** Play next on a queued item moves it into the Play next
chain (and the notice says where it moved from and to); only `enqueue` (Add to queue) keeps the behaviour below.

`PlaybackQueue.enqueue` and (until 2026-12-12) `playNext` read the queue before changing it. An item already queued is **not** moved:
the queue leaves it where it is and emits `QueueNotice.AlreadyQueued` (position `#N`, whether it is playing or next).
The one shared piece, `TellQueueNotices` (in the shell), turns that into "already queued at #N. Move it up?" on the
message bar with a **Move up** action (`PlaybackQueue.moveUp`: to play next, keeping the entry's group); "already
playing" and "already next" have nothing to tap. Callers (row menus, the podcast screens) do nothing:
they call the same two methods. The playing entry still adopts a better route from the new copy.

Bulk adds (`enqueueAll`, `playNextAll`, play-all, `addToGroup`) keep their dedup and say `N already queued` once
(`QueueNotice.SomeAlreadyQueued`). `addToGroup` and play-all say it only for a person's request (`byYou`); the new-uploads
check and radio top-ups pass `byYou = false`, so a background check never toasts.

## Offline chip, group time left and group share (2026-11-06)

Under the offline summary a chip says "✈️ N playable now" (while online, "N play with no signal") and filters the queue to
those items; "playable offline" is whatever `routeNow` would play from the device ([offline-playable-chip.md](offline-playable-chip.md),
ADR 136). Each group header has a line "⏳ 4 h 12 min left at 2x", or "at least" when a length is unknown, counting what the
queue would still play ([group-time-left.md](group-time-left.md), ADR 138). A group's ⋮ menu has "📤 Share the list of
titles" ([share-link.md](share-link.md), ADR 134).

## Items that open in another app (2026-11-20)

A BBC iPlayer episode ([ADR 184](../adr/0184-bbc-programmes-are-followable-sources-that-open-in-iplayer.md)) is a `PlayHandle.External`.
`playNow`, `peek` and `playAll` hand its link to `openExternally` when you asked, and start nothing; an automatic play never opens
another app. Every add path (`enqueue`, `playNext`, `enqueueAll`, `playNextAll`, `addToGroup`, `playAll`) leaves such items out and logs
the count, so they never sit in the queue; `route` and `QueueArming` still have a `PlayRoute.External` branch so the `when` is total.

## Tests owed (2026-11-06 consistency sweep)

The player's Up next ✕ offering Undo and its long-press opening the item menu (instrumented); the empty-queue related
fallback leaving out a Not for me item (a unit test around `playRelatedNext`'s filter); `PlaybackQueue.restoreAt` and
`removingAt` with an anchor when the removed entry was the first or the last.

## A shuffled album stays together, and a run keeps the queue's place (2026-11-28)

Dewi asked whether an album shuffle had ever played other albums. It had not: `playAll` puts the shuffled run in as one
block after the place, and the advance, gapless arming and the Next line walk the queue entry by entry (Explore, off by
default, is the one thing that steps outside it). When the album ends the queue carries on with the next music in queue
order, whatever group it is in; **Dewi decided to keep that (2026-11-28), no setting and no album-only mode**
([ADR 26](../adr/0026-albums-artists-and-the-youtube-music-library.md)).

One real fault came out of it: a run that re-added the entry the place was anchored on (a restored place or a peek, with
the album already queued) lost the place in `QueueSnapshot.removing` and landed at the head of the queue
(report 20261106T084701). `removing` now moves the place to the entry before the removed one, as `removingAll` does
([ADR 56](../adr/0056-player-tabs-and-explore-mode.md)). Logged: `dewidebug play-all(N): "<group>" lands at #i of size
[place before: current= anchor= place=; place after: ]`, `dewidebug removing the place's own entry …`, and an advance
that changes group says `— leaves "A" for "B"`. Tests: `RemovingKeepsThePlaceTest` (`:core:data`),
`ShufflingAnAlbumKeepsItsRunTogetherTest` (`:app`). At Dewi's scale (6,164 queued, 38 runs) the change is one `place`
read per removal.

## The place survives every play, and every play says where it went (2026-11-28)

Report 20261128T071845 (v0.1.986): seven videos Dewi shared from the YouTube app landed at positions 1 to 7 of a 6,123-item
queue whose place was about #78, so the debate he had queued next ended ~84 entries behind "now". The likeliest cause is
the v0.1.984 bug in `QueueSnapshot.removing` (the place was dropped when the playing item's own entry was removed): playing
the video that is already playing, as a share sent twice while the first resolves does, moved it to the head and made the
head the place. 91b8d2bc fixed that in v0.1.986. It is likely, not proven: the log between 06:57 and 07:12 is in neither
report ([ADR 56](../adr/0056-player-tabs-and-explore-mode.md), second 2026-11-28 amendment).

- **A refused advance from a peek keeps the place.** `playAt` now puts the remembered place back with the cursor when an
  automatic advance is refused and rolled back (it used to restore only the cursor, so offline after a peek lost the place).
- **One line per play**: `dewidebug placed play-now <id>: N item(s) [ids] at #i of size, straight after <how> [place=#
  cursor=#]`, from `inserted(run, action)` (Play now, a Pi target's Play now); Play next's line (`dewidebug play-next: …`)
  carries `via <how>` too, and `playAll`'s `lands at` line carries it. `<how>` is `QueueSnapshot.placeHow`: "the playing
  item at #n", "the remembered place X at #n", "the remembered place X is no longer queued, so the head of the queue" or
  "no item is playing and no place is remembered, so the head of the queue". A play that went to the head now says why.
- `restorePlace` logs when the remembered place is not in the queue any more, or was not restored because the cursor already
  held the place; the pre-load discard hazard noted here on 28 Nov was fixed on 29 Nov (below).
- **The carried-over log** (`[before restart]` lines) is the last 300 ordinary lines **plus every line of the long-kept lane**
  (the `queue` tag among them: up to 1,000 lines, 12 hours), the new ones added every 10 s; update progress is logged every 10 percent
  instead of every one (it had filled the 300). Lines the old process wrote in its last 10 s before an update killed it are
  still lost.
- Tests: `PlayNowKeepsThePlaceTest` (`:app`, 8: seven plays at #78 with a restored chain, across a restart, after a restored
  place, the playing video played again, the refused advance, and the three log lines), `PlaceHowTest` (`:core:data`),
  `EventTailTest`, `UpdateNoticesLoggingTest`, `DiagTest`. At Dewi's scale (6,123 queued) nothing here does more than one
  `place` read and one log line per play.

## Cold-start queue-load guard (2026-11-29)

A change arriving before the saved queue has finished loading (~1.5 s at Dewi's ~6,123 items, e.g. a shared link,
notification or home-screen shortcut cold-starting the app) waits for the load instead of discarding it and overwriting
Room ([ADR 56](../adr/0056-player-tabs-and-explore-mode.md), 2026-11-29 amendment):

- **Every mutation path waits** (`QueueLoadGuard`): suspending paths (`playNow`, `peek`, `playInsteadOfCurrent`, `step`,
  `jumpTo`, `adoptCrossover`, `playAt`) suspend on `awaitLoad`, and non-suspending paths (`enqueue`, `playNext`,
  `enqueueAll`, `playNextAll`, `playAll`, `moveUp`, `addToGroup`, `remove`, `removeAt`, `restoreAt`, `removeGroup`,
  `reorder`, `move`, `clear`, `shuffleUpNext`, `adoptFacts`, `restorePlace`, `restoreNextStack`, and `mutate` itself)
  queue in FIFO arrival order and drain onto the loaded snapshot.
- **Visible while waiting:** plays immediately publish `⏳ Starting…` through `PlaybackQueue.starting`, and the wait is
  tracked under `Operations` (`⏳ Loading your queue`) on the progress strip.
- **Bounded at 10 s, fail-closed persistence:** if `store.load()` throws or times out after 10 s, changes apply in memory
  only, `QueueNotice.SavePaused` shows a `⚠️` notice explaining why, and saving to `QueueStore` stays disabled (even if
  the slow load finishes late).
- **Store-side guard:** `RoomQueueStore.save` refuses `dao.replaceAll` until a `load()` has succeeded on that instance
  and logs with `dewidebug`; `BackupService` uses explicit `QueueStore.replace` for backup imports.
- **Logged:** `dewidebug waited Nms for the queue to load before applying <action> […]`,
  `dewidebug refused to save queue after <action>: size=… current=… [reason=…]`, and
  `dewidebug refused to save queue to Room: size=… cursor=… [loaded=false]`.
- **Tests:** `ColdStartQueueLoadGuardTest` (`:app`, 8) and `RoomQueueStoreTest` (`:core:database`, 4). At Dewi's scale
  (~6,123 items), hydration no longer triggers a redundant save-on-load, and a cold-start share waits ~1.5 s behind `⏳`
  and lands right after the loaded place with every stored entry intact.

## A save writes only what changed (2026-12-08, ADR 226)

- `RoomQueueStore` keeps a mirror of `queue_items` (row ids included) from `load()` and from each write. A `save` diffs
  the snapshot against the mirror by item id and writes only the rows that differ, in one transaction: deletes, then
  position-only updates, then full updates, then inserts. The table is identical to what the old delete-and-reinsert
  wrote (dense positions `0..n-1`), so there is no schema change.
- After a failed write, or with no mirror yet, the next save writes the whole queue once and rebuilds the mirror.
- **Rows written for a 6,000-row queue:** cursor advance 2 (was 12,000), append 1 (was 12,001), no-change save 0
  (was 12,000), one text edit 1, remove the last row 1. A removal or insert in the middle shifts every later position,
  so it writes one delete plus one position-only update per later row (at worst the whole queue, still one column per
  row). Superseded 12 Dec 2026: positions are gapped now, see the next bullet and ADR 239.
- **Positions are gapped (12 Dec 2026, ADR 239).** The paragraph above is how it was first built; the "identical to the old
  write (dense positions)" and "shifts every later position" statements no longer hold. `queue_items.position` is an order, not
  an index: `QueueRowDiff.plan` keeps the stored position of every row that is in the longest run still in the wanted order
  (the anchors), gives a row that is new or out of place a position between its neighbours, and spaces the whole table out again
  (steps of 2^40, `QueuePositions.STRIDE`) only when a gap has no room, which it says in the log with the reason. A whole-queue
  write (`replaceAll`, an empty mirror) writes `index * STRIDE`. Rows written for a 6,000-row queue: Play next near the cursor
  1 (was 3,000), a removal from the middle 1 (was 4,000), dragging one item a long way 1 (was 4,901), swapping neighbours 1
  (was 2), a put-first and a put-last 1 each (was 6,001), a run of 50 put next 50 (was 6,039). A queue stored before this build
  has dense positions with no room, so the first insert after the update respaces it once (one write of every row, as a cold
  save always was) and every later insert writes one row. No schema change; every reader orders by `position` and none uses it
  as an index (audit in ADR 239).
- **Logged:** `dewidebug queue written as a diff: ... inserted= updated= moved= deleted= unchanged= written= [positions: N kept,
  M given a new one, queue respaced=<reason|no>; was=.. took=..ms]`, and a warning when a write did not finish (the next save
  then writes the whole queue).
- **Tests:** `QueueSavesOnlyWhatChangedTest` (`:core:database`): row counts above, and 40 seeds of 60 random edits
  (insert, remove, move, replace, shuffle, duplicate, clear, append) each compared with the table a whole-queue write
  produces (since ADR 239 compared by order, with positions asserted strictly increasing, not equal), plus a failed-write
  recovery test. `GappedQueuePositionsTest` (`:core:database`, 10): the row counts for gapped positions at 6,000 rows, a dense
  legacy table respaced once, 100 inserts at the same spot respacing at most 3 times, and the plan's reason for a respace.
- **`load()` reads the table under the write lock (ADR 226 section 8, 11 Dec 2026).** `BackupService` calls `load()` at runtime,
  and a save landing between its read and the mirror's assignment left the mirror stale, so the next diff lost or duplicated rows.
  Logged: `queue read under the write lock: N rows, now the copy this store diffs against`. Test: `RoomQueueStoreTest` (a save
  that lands between the read and the assignment).

## Up next says what will be passed over (2026-11-27)

Report 20261121T061753: "86 queued" in the player's Up next, with most of them finished. `skipWhy` (`queue/QueuePlace.kt`)
is the one predicate for "the advance would pass over this": `nextAfterThePlace` (so `peekNext`, gapless arming, the
advance and the notification's Next line) and `upNextSkips` (the rows) both ask it. A skipped row is dimmed at half
strength and says "✅ Finished · skipped", "🎵 Music · skipped while you listen to talk" or "🎙️ Talk · skipped while you
listen to music"; the header reads "📋 86 queued · 7 will be skipped" (the plain count when none are). A tap still plays
the row; the filter and "➕ N more" behave as before. Recomputed whenever the queue, the playing item or any play state
changes, and logged under `[advance]` with the counts. Tests: `UpNextViewTest` (4, including that the first unskipped row
is what the advance and `NextLine` start). At Dewi's scale (5,857 queued) the pass is one map lookup per row.

**2026-12-09 (Wave E, builder F):** gapless arming counts only fresh choices (a recovery replay of the playing item is not a
newer choice, so its crossover is still adopted), and an arm is not put in line when a choice was made while the next item's
route was being decided; each is a `dewidebug [gapless]` line. A play-all starts the item chosen by identity, not by the
index it had before the queue shifted. Tests: `GaplessQueueTest`, `PlayAllStartsTheChosenItemTest`. The outgoing item's place is saved when
another item replaces it before its periodic save (`OutgoingPlace`, `OutgoingPlaceTest`).

**2026-12-11 (Wave E, pack H):** that save is an ORDINARY save (`Chosen.NO`, carried by `OutgoingPlace.Verdict.Save.chosen` and
read by `Media3PlaybackController.saveOutgoingPlace`), not a seek. It was `Chosen.BY_SEEKING`, which skips the 5 s floor,
clears completion and so reopened a Played item as in progress at 3 s whenever it was restarted and skipped; now the floor
and the completed-item rule apply (a rewind of an item that has a place still moves the place back). The log line says
`[chosen=NO]`. Test: `OutgoingPlaceSavesThroughTheStoreTest` (`:core:database`, the verdict fed to the real
`RoomPlaybackProgressStore` over a fake DAO).

## Saving and restoring (2026-12-25, [ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md))

- A save that fails is tried again after 1, 5, 15 and then every 60 seconds, with the queue as it is by then. The first failure in a
  row is shown, every one is logged. One failed write used to end all saving until the next start. Test:
  `AFailedQueueSaveIsTriedAgainTest`.
- Restoring a backup file puts its queue into the running one, with Undo, and the message says how many items the queue has now. What
  is playing goes on; the restore starts no playback, download or send. The queue's groups come back with it
  (a backup from before 25 December 2026 has none). Test: `ARestoredQueueIsTheRunningQueueTest`.
