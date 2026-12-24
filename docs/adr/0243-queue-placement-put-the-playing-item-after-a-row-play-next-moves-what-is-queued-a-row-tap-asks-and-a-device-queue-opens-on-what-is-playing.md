---
title: Queue placement: put the playing item after a row, Play next moves what is queued, a row tap that plays a run asks, and a device's queue opens on what is playing
kind: adr
status: accepted
updated: 2026-12-12
---

# 243. Queue placement: put the playing item after a row, Play next moves what is queued, a row tap that plays a run asks, and a device's queue opens on what is playing

- Status: Accepted
- Date: 2026-12-12
- Extends: [ADR 195](0195-play-next-stacks-in-the-order-you-chose.md) (the Play next chain), [ADR 203](0203-every-bulk-play-asks-where-it-goes-now-after-this-one-or-the-end.md) (bulk plays ask), [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md) (consistent everywhere, exceptions recorded), [ADR 233](0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md) (one undo for a reorder, phone and device), [ADR 229](0229-one-player-for-every-destination-the-device-is-a-colour-and-a-line.md) (one player, the device is a colour)
- Reverses in part: ADR 195's "a single Play next on an item already queued offers Move up" and ADR 203's "a row tap that plays the rest of a list never asks" (both below).

## Context

Dewi, 2026-12-12, four requests that are one morning's workflow:

- (a) *"I am playing item B. I want to select A and say hey, put current item after this item ... reposition the current
  playing item to just after the one I select."*
- (b) *"If we press shuffle on an artist I want an option to ... do that after the current item ... apply that across the
  board ... maybe ask me play now or after this."* (ADR 203 did this for the buttons that play a run; a row tap that plays
  the rest of a list was left out.)
- (c) *"Every morning I download a few ... I want to set my play order ... I do Play next on one item, then the third, the
  fourth, the 5th. So Play next, but an option to play next after the one I just put Play next on."* ADR 195 made the
  chain, but a Play next on an item that was already in the queue (the usual case after downloads land in the queue) only
  showed "already queued" and offered Move up, which does not join the chain.
- (d) *"We play different items on different devices. I want the user experience to be exactly the same ... different play
  controls ... I just want the colour to be different, not the control layout ... the target icon that skips to the current
  playing item within the queue, that's not within other queues and it should be."*

## Decision

### 1. "Put what's playing after this one" (a)

- **One rule in `:core:data`: `QueueSnapshot.placingCurrentAfter(anchor, queueName)`** (`CurrentPlacement.kt`). It removes
  the playing entry and re-inserts it directly behind the anchor row, whether the anchor is below it or above it, keeps it
  the playing entry (`currentIndex` follows it, so playback and the position are not touched: nothing is reloaded) and logs
  the before and after indices and the reason. It refuses, with the reason logged, when nothing is playing, the anchor is
  gone, the anchor is the playing item, or the playing item is already straight behind the anchor.
- **A group the move splits keeps its entries and its group label.** The playing entry carries its own group, so a run is
  drawn as before from the entries (ADR 63): the run is split around the moved entry, it is not rewritten. (Follow drag,
  ADR 40, which does the same.)
- **The Play next chain is left as it was.** The move is not a Play next, so it neither extends nor ends the chain.
- **The phone and a device go through the one rule.** The phone: `PlaybackQueue.placeCurrentAfter` (one `reorder`, so the
  diff save of ADR 226 writes only the rows between the two places). A device: `TargetAction.PLACE_CURRENT_AFTER` with the
  anchor in `itemId` and the playing item the phone saw in the new `playingId` field; the Pi's `TargetDeck` calls the same
  `placingCurrentAfter`, so the two cannot drift. A deck whose playing item is no longer `playingId` answers `StaleEdit`
  (a 409) and moves nothing, as every other edit made on an out-of-date list does. `playingId` is omitted from the wire
  while null (`@EncodeDefault(NEVER)`), so the recorded wire shapes the adapters pin do not change. An older Pi treats the
  new action as unknown and does nothing. The device's snackbar is optimistic, like every `TargetsRepository.act`: a 409
  refreshes the list and raises the trouble banner.
- **Where it is offered:** the row menu of every queue row that is not the playing one, in the phone's Queue tab and a
  device's Queue page, and the player's Up next rows (the phone's player and a device's player). One action, one label
  ("Put what's playing after this one"), one `SheetAction`, passed down as `onPlayingAfterThis` through `MediaItemRow`,
  `ActionSheet`, `QueuedRowActions` and `QueueControls`.
- **Undo:** the phone restores the snapshot it took (`SortUndo` / `undoSort`, refused if the queue changed since, as ADR 233
  does); a device restores its order with `RESTORE_ORDER` (the same action ADR 233's undo sends).

### 2. Play next moves what is already queued (c)

- **`PlaybackQueue.playNext` on an item that is already queued, and is not the playing one, moves it into the chain** with the
  same `placingNext` the row's Move up, the bulk Play next and a device's `NEXT` already used, and says so with a new
  `QueueNotice.MovedNext(from, to)` ("moved up to play next, was #5, now #2"). On the playing item it still moves nothing and
  says it is playing. This is **every Play next entry point**, because they all end in `playNext`: the row sheet, the item
  page, the notification action and a pin tile. Add to queue (the end) is unchanged and still offers Move up for what is
  already queued.
- **Dewi's morning, as a test:** P playing, q1..q6 queued; Play next on q4, then q2, then q6 gives P, q4, q2, q6, q1, q3,
  q5, on the phone, on a Pi deck and through the notification action.
- **This changes shipped behaviour at Dewi's request** (ADR 195 had left the single Play next on a queued item as an offer,
  noting the split with the bulk and queue-row paths as "older than this change"). The split is closed: a Play next moves,
  whichever way it is reached.
- **Chain resets.** ADR 195 resets the chain deliberately when playback moves to another item, when something is played
  now, when a sort or Put in order rewrites the order, and on a clear. Dewi's flow (Play next, Play next, Play next with the
  same item playing) hits none of them. Nothing was changed there.

### 3. A row tap that plays the rest of a list asks too (b)

- **One helper, `PlaybackQueue.playFromHere` over a `RunFromRow`** (`PlayFromHere.kt`, `RunFromRow.kt`): asks Now / After this
  one / End through `PlacementChooser` and lands through `placeAll`. **Now** is exactly what the tap did before (the list
  with the tapped row playing); **After this one** and **End** queue the list from the tapped row to the end as one
  group, in order, because the rows above a tapped row are not what the person chose. If the screen has no chooser mounted, the
  chooser itself sends the tap as last chosen with a warning (ADR 203); a caller handed no chooser at all (a test, a view
  model built without one) plays Now, as the tap always did. A torrent search hit and an audiobook ask before anything is
  fetched (`PlacementChooser.pick`), so Cancel starts nothing and a person who picks End does not wait for the first file.
- **Routed:** the phone's Videos / Audio list row tap (`PhoneMediaList`), a Jellyfin list's row tap, a local playlist's
  "play from here", an Ask card's rows, the library's torrent group (play from home), a torrent search hit (its files, from
  where you were) and an audiobook (Play, or a chapter) through the same helper.
- **Left on purpose** (recorded in ADR 108's exceptions): the Shorts reel's own binding (an automatic, full-screen,
  phone-only run that never asks: `byYou = false`); a single-item Play (one item, so nothing to place: Play next and Add to
  queue name their placements); a Jellyfin episode that plays its whole series (`playAsSeries`, the series is the run).
  **Single-item Play stays direct** is Claude's call.

### 4. A device's queue opens on what is playing, and what else differs (d)

- **The device's Queue page jumps to the playing row when it opens**, through the phone's own `rememberJumpToPlayingRow`
  (`jumpWhenOpened = true`; the button was already shared). The jump is keyed by the device, so choosing another device chip
  jumps again, and it waits for the list to know a playing entry. Only the scroll moves: nothing is sent to the device.
- **The playing row is labelled and drawn the same** on both (`NowPlayingLabel`, one composable for the phone's Queue and a
  device's Queue page, with the progress bar).
- The remaining differences between a device and the phone, and the reason for each, are the table in
  [other-devices-queues-match-the-phones](../todos/other-devices-queues-match-the-phones.md); those that are layout and not a
  missing device capability were closed here; those that need a new `TargetAction` (move, drag, sort, filter, shuffle, clear,
  group actions) stay listed there.

## Real-world scale

Dewi's state dump holds about 1,500 queue rows. Put the playing item after a row is one list rebuild, O(n) with n of 1,500 (a
few microseconds' work), and the save diff (ADR 226) writes the rows between the two places only; a device gets one POST of one
item id. Play next on a queued item is one remove plus one insert and the same diff. Neither runs per frame.

## Logged

`dewidebug current placed after <id> (#to) on <queue>: <id> #from -> #at [size= cursor= itemsBetween= group= ...]` and a
refusal line with its reason; `dewidebug put the playing item after <id> on <device>: sending it [playing= at= entries=]`;
`dewidebug play-next of <id>: already queued, moved from #a to #b`; `dewidebug place-all ...` and
`dewidebug play-from-here <entry point> ...` for the row-tap questions; on the device page `jumped to the playing item on
target <id> (the queue opened)`.

## Consequences

- ADR 195's single-Play-next offer and ADR 203's row-tap exemption are reversed; ADR 108's exceptions list says which paths
  still do not ask.
- A Pi must be deployed for `PLACE_CURRENT_AFTER` to do anything on a device; until then the phone's menu item sends a POST an
  older Pi ignores. (A phone older than the Pi is unaffected: `playingId` is only sent with this action.)
- Tests: `PlacingCurrentAfterTest` (`:core:data`), `PlaceCurrentAfterOnThePhoneTest`, `PlayNextMovesWhatIsQueuedTest`,
  `PlayFromHereTest`, `ItemNotificationActionsTest` (`:app`), `TargetDeckPlaceCurrentAfterTest`, `TargetDeckPlayNextStackTest`
  (`:cli`); instrumented `RemoteQueueTest`. Since [ADR 260](0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md) the device part is `QueueEdit.CurrentAfter`.
