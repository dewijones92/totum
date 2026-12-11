---
title: Put in order numbers rows one, two, three and places them straight after what is playing, on the phone and on a device
kind: adr
status: accepted
updated: 2026-12-11
---

# 233. Put in order numbers rows one, two, three and places them straight after what is playing, on the phone and on a device

- Status: Accepted
- Date: 2026-12-11
- Extends: [ADR 40](0040-the-queue-drags-by-real-positions.md) (the queue moves by real positions), [ADR 63](0063-the-queue-says-whose-each-run-is.md) (runs are drawn from the entries), [ADR 66](0066-one-sort-and-filter-menu-everywhere.md) (a queue sort changes the play order, with an undo), [ADR 116](0116-speaker-queues-play-on-the-pi.md) and [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (a device's queue is the shared queue model), [ADR 128](0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md) (one snackbar for undo), [ADR 226](0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md) (the queue saves only what changed)

## Context

Dewi, 11 Dec 2026, top priority: *"each morning I download a load of episodes from YouTube into my queue but they're not in
the right order. I want to specify: that item is position number one, that is position number two, that is three … easily
assign first, second, third, fourth without dragging … use sensible decisions"*. Dragging a row through a queue of about
5,800 is the only way to order today, and a drag moves one row at a time. The choices below are Claude's calls, made from the
orchestrator's design with Dewi's "sensible decisions" as the brief; none of them was put to Dewi.

## Decision

- **One queue operation, `QueueSnapshot.placingInOrder(ids, queueName)` in `:core:data`.** It puts the numbered ids, in the
  order given, straight after the queue's place and leaves every other entry in its relative order behind them. The place is
  the playing item, or the remembered place after a peek or a removal (`QueueSnapshot.place`, the rule Play next already
  uses), or the very top when there is neither. **The place entry is never moved**, so what is playing keeps playing where it
  is; numbering it is allowed (tapping the playing row as "1" is a natural thing to do) and leaves it where it is, with the
  rest following in their order. Entries are moved by their index, so a queue can never lose or double an entry. Ids no
  longer queued, ids numbered twice and the place's own id are left out and named in the log. Groups and `addedAt` travel with
  the entry; a numbered item taken out of a group splits the run (the queue draws runs from the flat entries, ADR 40/63). The
  play-next chain (`nextStack`, ADR 195) is cleared, so a Play next afterwards goes straight after the playing item, before
  the numbered run, which is what "next" means.
- **The phone and a device use this one operation.** The phone applies it through `PlaybackQueue.placeInOrder` (one `reorder`,
  so one diff save under ADR 226). A device gets a new `TargetAction.PLACE_IN_ORDER` carrying `itemIds`, which the Pi's
  `TargetDeck` applies with the same function, then saves like any queue change. A device that is playing is not interrupted:
  only the order after the playing item changes.
- **Undo restores the exact previous order, through the one undo snackbar (`SnackbarOffers`, ADR 128).** On the phone the
  undo is `undoSort` over a `SortUndo` that now carries a name (`what`), and is refused, with a message, once the queue has
  changed since (as the sort's is). On a device the phone sends `TargetAction.RESTORE_ORDER` with the ids it held before, and
  the deck applies `QueueSnapshot.restoringOrder` (entries named go back in that order, entries added since follow, ids that
  have gone are skipped, the playing entry is followed by identity). That second operation exists only because the phone
  cannot hand a device a snapshot.
- **The mode, on the Queue tab only.** The header (`TitleAndActions`) gains a "Put in order" icon button when the list has two or
  more items. It starts `OrderPicks` (`ui/queue/OrderPicks.kt`): tapping a row gives it the next number as a badge over its artwork
  (`MediaItemRow.thumbnailOverlay`); tapping a numbered row takes its number away and the later numbers move down. A bar under
  the header (`PutInOrderBar`) says "🔢 3 in order" and that tapping to play is paused, with **Done**, **Clear** and **Cancel**;
  Back is Cancel. Done is disabled with nothing numbered. A row's ⋮ menu offers "🔢 Put in order from here", which starts the
  mode with that row as 1. While numbering, a row's tap numbers it instead of playing, long-press does not start a bulk
  selection (a bulk selection in progress is cleared when the mode starts), the drag grip is hidden and the row menu does not
  offer "from here" again. Numbered ids that leave the queue meanwhile lose their number and the rest close up.
- **The same mode on every queue view.** The phone's list (including with a filter, an offline filter or collapsed groups:
  the numbering is by item, whatever rows are shown) and a device's list (`RemoteQueue`) share `OrderPicks`, the bar, the badge
  and the header button; they differ only in what Done does (`doneOnPhone`, `doneOnTarget`). The player's Up next does not
  offer it (it has no numbering surface and a long-press there is the item sheet).
- **There is no sort mode to leave.** ADR 66's sort is a one-off reorder with an undo (the header's sort sheet always reads
  "as listed"), not a standing state, so Done has nothing to switch to the manual order: it is another one-off reorder, and its
  undo is as the sort's.
- **Logged** (CLAUDE.md "provable in the wild"): on Done one line from the operation itself,
  `dewidebug put in order on <queue>: placed N of M numbered, after the playing item <id> | after the remembered place <id> |
  at the top [newFirst=… oldPositions=id=#n … left=K <id (why)> size= cursor= the play-next chain is cleared]`; on Cancel
  `dewidebug put in order on <queue>: cancelled (<why>) with N numbered, the queue is unchanged`; every tap
  (`numbered n` / `lost number n, k later number(s) moved down`), the start (`numbering started (<how>) with N numbered`), Clear,
  Done with nothing numbered, the send to a device, an undo and a number lost to a removal each say so. The deck logs the same
  operation line with the target id as the queue name.

## Consequences

- **The Pi must be updated before a device can be put in order.** An older Pi reads `PLACE_IN_ORDER` as an unknown action; the
  phone shows the control's failure like any other and nothing changes on the device.
- A device's undo restores by ids and does not check that the device is exactly as Done left it (the phone's list of a device
  is a poll, so it cannot know); what was added since follows at the end and nothing is removed.
- The header's entry is an icon button (a numbered list, described to a screen reader as "Put in order"), not a labelled one.
  It started as a text button "🔢 Put in order"; on the emulator the phone's Queue header then ran to three lines at 411 dp
  (`TheQueueTabSpendsItsHeightOnTheListTest`: `[76, 124, 172]`), where the header is held to two, so it became an icon like
  the jump and collapse buttons beside it.
- Tests: `PlacingInOrderTest` (`:core:data`, 13, 10 red against a no-op), `PutInOrderOnThePhoneTest` (`:app`, 9),
  `TargetDeckPutInOrderTest` (`:cli`, 5, 3 red against a no-op), `PutInOrderTest` (instrumented, 4: not run by the author).
