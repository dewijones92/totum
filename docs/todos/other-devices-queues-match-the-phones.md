---
title: 📋 Other devices' queues match the phone's
kind: todo
area: queue/casting
priority: medium
status: open 2026-12-03 (Dewi's request, 3 Dec 2026; for refining, not built; the 🎯 jump to what's playing is the one gap already closed)
updated: 2026-12-11
---

# 📋 Other devices' queues match the phone's

Dewi's request (3 Dec 2026): the queue of a Pi target (a TV, a speaker, a browser, a Jellyfin app) should do what the phone's
own queue does, in the same way, so that the Queue tab is one habit whichever device is selected. This is
[ADR 108](../adr/0108-consistent-everywhere-with-its-exceptions-recorded.md)'s rule ("the same kind of thing looks and behaves the same
wherever it appears") applied to the remote queue, which ADR 108 has so far left to the targets work.

**Done already:** 🎯 jump to what's playing is on the remote page too, through the phone's own helper and button
([ADR 180](../adr/0180-the-selected-device-owns-the-dock-bar-and-the-remote-page-is-a-card-over-its-list.md), amended 2026-12-02;
`RemoteQueue.kt:100-102` mounts `RemoteQueueHeader(jump)` from `rememberJumpToPlayingOnTarget`). Since 2026-12-09 the page also wears the
shared "Queue" title row (`ActionsHeader`) in every state with Jump as its only tool, and its "Up next" number counts what is still to
come, as the player does ([ADR 229](../adr/0229-one-player-for-every-destination-the-device-is-a-colour-and-a-line.md)); each tool below joins that header when its `TargetAction` exists.
Since 2026-12-11 the page's header also has a **Put in order** icon (`TargetAction.PLACE_IN_ORDER` and its undo `RESTORE_ORDER`,
[ADR 233](../adr/0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md)): the first order-changing
action on a device's list, sharing `OrderPicks`, the bar and `QueueSnapshot.placingInOrder` with the phone. The table below still
lists drag, move to top or bottom, shuffle, clear, sort, filter and select as gaps; none of them is covered by it.

## What the phone's queue does and a Pi target's does not

The phone's queue is `PhoneQueue` in `app/src/main/java/com/dewijones92/totum/ui/queue/QueueScreen.kt`, over `PlaybackQueue`. A Pi target's
is `RemoteQueue` in `ui/queue/RemoteQueue.kt`, over the polled `TargetState`, and everything it can ask the Pi to do is a `TargetAction`
(`core/data/.../targets/Targets.kt:213`): `PLAY PAUSE NEXT PREVIOUS JUMP SEEK VOLUME STOP REMOVE SOUND REPEAT WAKE SLEEP SWITCH_OFF CAPTIONS`.
The Pi's deck applies them in `cli/.../serve/targets/TargetDeck.kt:386-411`. There is no action that changes the order, empties the list or
rewrites it, so each gap below needs a new `TargetAction` case (or a whole-queue replace), a deck implementation, and the row or header
control on the page.

| Gap | The phone does it at | The remote page today | What it would take |
|---|---|---|---|
| **Drag to reorder** | `QueueScreen.kt:169` `rememberQueueReorder` (`QueueDrag.kt:74`), a grip per row at `QueueScreen.kt:583-589` | rows at `RemoteQueue.kt:385-428` have no grip and no `ReorderableItem` | `TargetAction.MOVE` with `index` and a target index; `TargetDeck` re-orders its list and keeps `place` on the playing item; the page's list adopts `sh.calvin.reorderable` the way `itemsWithGroupHeaders` does |
| **Move to top / bottom** | `QueueScreen.kt:578-580` (`onMoveToTop`, `onMoveToBottom` into `MediaItemSheet.kt:164-165`) | `RemoteRow` (`RemoteQueue.kt:385-428`) passes only Play next (`:420`) and Remove (`:423`), so both stay unset; ADR 108's 2026-11-07 exception says "move up and down are not offered either" | the same `MOVE` action |
| **Shuffle the up-next list (and shuffle groups)** | `QueueScreen.kt:144-145` `shuffleUpNextOrNull` (`QueueShuffles.kt:27`), `QueueHeader` button at `QueueScreen.kt:639`; asks placement and random starts through `ShuffleAsk` | no header button; the page's header is only the jump button | `TargetAction.SHUFFLE` (with an optional group id); the deck shuffles after the playing item |
| **Clear all** | `QueueScreen.kt:129` `rememberClearQueue` (`QueueClear.kt:10`), `QueueScreen.kt:641` "Clear all" with a confirm | none; `TargetAction.STOP` ends the item but keeps the list | `TargetAction.CLEAR`; the confirm is the phone's own `rememberClearQueue` words |
| **Sort** (with Undo) | `QueueScreen.kt:130, 149` `rememberSortWithUndo` (`QueueUndo.kt:43`), `SortAndFilterSheet` | none | `TargetAction.SORT` with a `MediaSort`, or the phone computes the order and sends a whole-queue replace |
| **Filter** | `QueueScreen.kt:150, 455-459` (`ListFilter`, `ItemFilters`, `FilterField`) | none; a view-only filter is local to the page and needs no Pi change | page-only: wrap the remote rows in the same `FilterableQueue` pieces (ADR 66's `SortAndFilterSheet` + `TitleAndActions`) |
| **Select several** (bulk actions) | `QueueScreen.kt:215, 466-473` `rememberSelection` + `SelectableMediaList`, `queueBulkActions` at `QueueScreen.kt:516` | none; `TargetsRepository.kt:516` already removes a list of ids (`REMOVE` with `itemIds`), the only bulk action that exists | page-only selection, then `REMOVE` with `itemIds`, `MOVE` for several, `SHUFFLE` of the chosen |
| **Undo on remove** | `QueueScreen.kt:211` `rememberQueueRemoveWithUndo` (`QueueUndo.kt:28`), a snackbar | `RemoteQueue.kt:423-425` removes at once with no Undo | the phone keeps the removed `TargetEntry` and re-adds it at its old index; needs `TargetAction.INSERT_AT`, or `MOVE` after a `playNextOn`-style add |
| **Group header actions** (shuffle group, collapse, start again, sort group) | `QueueScreen.kt:180-189, 224-253` `QueueActions.forGroup`, `GroupHeadingRow` at `QueueScreen.kt:398` | `RemoteQueue.kt:131-147` draws a plain heading with a dot | follows from `SHUFFLE` and `SORT` taking a group id |
| **Collapsed groups, the page opening on the playing item** | `QueueScreen.kt:136` (`rememberJumpToPlaying`, collapsed state) | opens on its card (ADR 108, "awaiting Dewi's word") | page-only; a decision for Dewi |

## ADR 108 exceptions to revisit

Each of these was recorded as a deliberate difference and would be revisited, or reworded, when the matching gap above is built:

- 2026-11-07, "A remote queue's row menu has Play next and Remove, and no Add to queue or Peek. Move up and down are not offered either; the Pi's
  operations are insert, remove and jump." Becomes untrue once `MOVE` exists; "Add to queue" and "Peek" keep their reasons.
- 2026-12-02, "The Pi target's remote queue is not covered here", with its one open difference (the phone's queue jumps to the playing item by
  itself when the tab opens, the remote page opens on its card).
- ADR 180's list of what the card does not offer (speed, Listen/Watch, Explore and history, the gapless arm) is about the transport card, not the
  queue, and is not on this list.

## For refining (questions for Dewi, not decisions)

- Is the phone allowed to compute an order (sort, shuffle) and push the whole list to the Pi in one replace, or must the Pi own each operation?
  A replace is one new action; per-operation actions make the Pi the single brain for ordering but multiply `TargetAction`.
- At the 5,857-item scale of the phone's own queue, does a Pi target ever hold that many? The page is a keyed `LazyColumn` (ADR 180), so the list
  is cheap, but a whole-queue replace at that size is a large POST.
- Does a jump-on-open for the remote page (the open ADR 108 difference) belong with this item or stay a separate word from Dewi?
- A browser target, a Jellyfin app target (ADR 187, films and episodes only) and a Chromecast all use the one deck; should every target kind
  get every action, or does a Jellyfin app, which is driven by item id, refuse some (ADR 108 would record that)?

## Tests the build would need

A deck test per new action (red first), a `TargetsRepository` test per request, a `RemoteQueue` instrumented test per control, and a log line per
action saying what was asked and what the deck did, so a report settles whether it worked on the Pi (the repo's "provable from logs" rule).
