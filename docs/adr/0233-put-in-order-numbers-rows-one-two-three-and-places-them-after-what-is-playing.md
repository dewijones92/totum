---
title: Put in order numbers rows one, two, three and places them straight after what is playing, on the phone and on a device
kind: adr
status: accepted
updated: 2026-12-29
---

# 233. Put in order numbers rows one, two, three and places them straight after what is playing, on the phone and on a device

> Amended by [ADR 312](0312-extras-fold-to-one-line-and-a-title-row-keeps-few-actions-beside-one-more-menu.md): where it is shown, not what it does.

- Status: Accepted; amended 2026-12-18 (choose a number, Dewi's option A) and 2026-12-29 (Refine, and the numbers outlive the tab)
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
  the deck puts them back (since [ADR 260](0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md), `QueueEdit.SetOrder`; entries named go back in that order, entries added since follow, ids that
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

## Dewi 18 Dec: choose a number

Dewi, a diagnostics note on 18 Dec 2026: *"in this mode I'd love to be able to specify… okay this is number one. this is
number two. this is number three oh actually no this this other item is number two"*. Tapping could only add a row at the end
or take its number away, so making a row number 2 meant untapping everything from 2 on and tapping again. Two shapes were put
to him; he chose A (*"A sounds good"*).

- **A (chosen): the row takes k and the rows at k and after move down one.** While numbering, a long-press on any row, numbered
  or not, opens a small chooser, "🔢 Make this number…", with a button for every number in use plus the next one: a numbered
  row, with N numbered, gets 1 to N (its own number shown as the current one), an unnumbered row 1 to N+1. Picking k puts the
  row at k; a numbered row moving from j to k shifts the rows between, as a list move does. X1 Y2 Z3, long-press W, pick 2:
  X1 W2 Y3 Z4; then long-press Z (4), pick 1: Z1 X2 W3 Y4. A plain tap, the bar's count, the badges, Done, Clear, Cancel and
  Undo are unchanged. The chooser's numbers are drawn as the rows' badge (one composable, `OrderNumberCircle`, which the
  row's `OrderBadge` also uses): filled for the row's current number, outlined in the same colour for the others, each in a
  48 dp tap target. The first build used plain Material buttons, which read as bare digits beside the rows' circles (seen on
  the emulator, 18 Dec 2026).
- **B (rejected): the row takes k and the row that had k loses its number.** Nothing already numbered should silently drop out:
  a row Dewi numbered on purpose would lose its place because another took it, and he would have to notice and number it again.
- **One path, `OrderPicks.place(id, number)`**, with `OrderPicks.choices(id)` as the one rule for which numbers are offered;
  both the phone's list and a device's list reach it through `numberChoiceFor` (`ui/queue/OrderNumberChoice.kt`), so a device
  has it the moment the phone does, with nothing new on the Pi (Done still sends `PLACE_IN_ORDER` with the ids in order). A
  number outside the range offered is clamped and the clamp logged; picking the row's own number changes nothing and says so;
  a pick while the mode is off is ignored and logged.
- **Long-press while numbering only.** Before this, a long-press on the phone's list started a bulk selection outside the mode
  and, while numbering (the mode hides the selection, `LocalRowSelection` is null), opened the row's ⋮ sheet; on a device's list
  it opened the row's sheet in and out of the mode. Now, while numbering, it opens the chooser on both lists; outside the mode
  it does what it did. The row's sheet is still on its ⋮ button while numbering. The long-press carries the accessibility label
  "Choose its number" (`MediaItemRow.onLongPressLabel`, passed to `combinedClickable` through `selectableClicks`), so TalkBack
  offers it as an action; each number button is described "Make it number k", and the current one has the state "Its number
  now".
- **The chooser is the app's small-chooser dialog** (an `AlertDialog` of buttons and a Cancel, as `PlacementChoiceDialog`
  asks Now / After this one / End), with the numbers in a wrapping, scrollable `FlowRow`. It does not show the row's title,
  so it does not have to go through the spoiler shield (ADR 141); the row held is the one the hand is on. The bar's hint now
  says "or hold a row to give it a number".
- **Logged:** a hold, `dewidebug put in order on <queue>: <id> (row #i) held, offering numbers 1..N [its number= numbered=]`;
  a pick, `<id> chose number k (had number j | no number), m other row(s) moved [numbered=]`; and `is already number k,
  nothing moved`, `asked for number k, outside 1..N, so it takes …`, `chose no number, nothing changed`.
- Tests: `PutInOrderChooseANumberTest` (`:app`, 12: insert at k, move up and down, the next number, clamping both ends, its
  own number, the numbers offered, Dewi's example, a tap after a pick, outside the mode), `PutInOrderTest` (instrumented, +4:
  hold and pick on the phone with the badges, the count and Done's order; the chooser's range and its Cancel; a hold outside
  the mode offers no number; on a device the labelled long-press action, a pick and the order Done sends). Written with the
  change; none was run by the builder.

## 29 Dec 2026: Refine, and the numbers outlive the tab

Asked by Dewi in a report from the phone on 29 Dec 2026: a page over the whole screen with only the chosen rows, small, so that
more of them fit, to put them in order by dragging. A look at another tab also threw every number away, and that is put right
with it. The details below are Claude's.

**Refine**

- The bar has a fourth button, "↕️ Refine", from two numbers on. Its buttons wrap on a narrow screen. With large letters the
  hint is short, and it goes once a row has its number, so that the rows keep some room.
- Where the Queue page is low (under 240 dp, more with larger letters: a phone on its side, or a small one with the largest
  letters), the count stands beside the buttons, and the page's header and the line about downloads make way until the
  numbering ends. Before, the bar's buttons did not fit there at all, or no row did. A filter that is open keeps the header.
- It opens a page over the whole shell (`RefineOrderOverlay`, beside the other pages of `ShellOverlays`) with only the numbered
  rows, in their order. A row has its number, a small picture, the title, the maker, a ✕ that takes its number away, and the
  grip. Titles wrap. With the large letters (`lettersAreLarge`) the picture is left out, because the title needs its width.
- The grip drags at once, and a row that is held is dragged too. The list goes on scrolling at its edges. A touch on a number
  opens "Make this number…", so a long way is one touch.
- **Done** is the bar's Done: the same `QueueChanges.putInOrder`, with the same Undo. **Back** and the arrow go back to the
  numbering with the new order. No way out of the page loses a number.
- The page has no order of its own. It shows `OrderPicks.ids`, and every change goes back through `place` or `toggle`, so it works
  on the phone's queue and on a device's, and a row that leaves the queue leaves the page. With fewer than two rows it says so.
- **One list for two pages.** The small rows with a grip were the Rearrange page of the pins ([ADR 264](0264-a-pin-says-what-its-row-says-and-pins-can-be-rearranged.md)). They are now
  `ui/common/RearrangeList.kt`, which both pages use: the grip, the move up and move down of a screen reader, and the spacer that
  keeps the first row from taking the list with it. The owner of the order gives it a `Rearrangement`, and the list keeps no copy.
- A screen reader hears the number of each row and can move it up, down, to the top and to the end, or take its number away.
- Logged: `Refine opened with N numbered: [ids]`, `Refine closed (<why>), the order is kept: [ids]`, and one line for a whole
  drag, `<id> dragged from number j to k`. The steps on the way are not logged.

**A tap numbers every row**

- While numbering, a tap did nothing on a row that cannot play here, such as a file that is on another device, because the row
  asked first whether it can play. Holding it did number it. A tap that does something else than play now goes past that
  question (`MediaItemRow.onTapInstead`). Outside the mode such a row still does nothing.

**The numbers outlive the tab**

- **This reverses how the mode was built:** the queue's page held the numbers and cancelled them when it left the screen. The
  reason for that was never written down here. It cost more than it gave: numbering is work, and a look at another tab in the
  middle of it is ordinary.
- The app holds the numbers now, one `OrderPicks` for each queue (`OrderPicksOfQueues` in the container). Another tab, another
  queue, the player, or the app in the background leaves them as they were. The numbering ends with Done, Cancel, Back while the
  queue is in front, or when the queue has nothing left. A device that has not answered yet is not an empty queue
  (`QueueSurface.known`).
- **If the process ends, the numbers are lost.** Keeping them would need a second, saved copy beside the one in the app, and
  numbers that come back days later over another queue are of little use.
- Back over the numbering could reach the numbering even when search, Ask or a music page lay over the tab. Those are now keyed,
  so the page that opened last hears Back first (`TabOverlays`).
- After picture-in-picture the whole shell is composed again with the full player already open. The numbering is then composed
  last, and would hear Back first. So it listens for Back only while nothing lies over the shell (`LocalAnimationsHidden`).
- A shared album and the Ask shortcut open under the player and under Refine. Both now close what lies over them first, as a shared
  channel, a shared playlist and a search from outside did. Refine keeps its order. The album goes through `SharedPages` for
  that ([ADR 274](0274-a-found-thing-is-said-in-full-and-text-is-read-as-the-characters-it-was-sent-as.md)).
- Logged: `the queue left the screen, its numbers are kept [numbered=N]` and `the queue is on the screen again [numbered=N]`.

Tests: `RefineTheOrderRulesTest` (`:app`, 8), `PutInOrderTest` (instrumented, +1) and `RefineTheOrderTest` (instrumented, 15, with pictures on small screens, on a
side and with the largest letters). `PinRearrangeTest` is as it was and guards the shared list. `ARowHeldAtTheEdgeTest`
(instrumented, 1) holds a row at the edge with a real touch.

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
