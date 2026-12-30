---
title: One sort and filter menu everywhere; a queue sort changes the play order
in_short: What sorts and filters every list, and why sorting a queue changes the play order
kind: adr
status: accepted
updated: 2026-12-28
---

# 66. One sort and filter menu everywhere; a queue sort changes the play order

> Amended by [ADR 312](0312-extras-fold-to-one-line-and-a-title-row-keeps-few-actions-beside-one-more-menu.md): where it is shown, not what it does.

- Status: Accepted
- Date: 2026-10-16
- Amended 2026-11-28 by [ADR 198](0198-a-header-slides-away-on-scrolling-down-and-comes-back-on-scrolling-up.md): `CollapsingTitle` is now
  `ActionsHeader` with no 104 dp minimum; the wrapping rule is unchanged

## Context

Dewi wanted to sort lists "by different metrics e.g. a group in the queue sort by date desc ? date added desc ??? any
possible filter". His choices: one menu everywhere (queue groups, the whole Up next, channel and podcast pages, feeds,
playlists, Library); orders published ↑↓, date added ↑↓, length ↑↓, title and channel A–Z; filters downloaded or not,
length bands, music / talk / video, published within; a queue sort changes the play order with an undo; the whole Up next
sorts within each group; queue filters are view only.

## Decision

- **One control**: `SortControl` opens `SortAndFilterSheet` (sort radio list, then "Show only" chip rows and Clear
  filters), with a badge counting active filters. Every list header that sorted before uses it (`SectionHeaderWithSort`,
  `ShapeControl`).
- **One sort**: `MediaSort` (as listed, newest, oldest, added newest, added oldest, title, channel, longest, shortest);
  "added" is offered only where the list knows when each item was added (`MediaSort.offered(addedKnown)`).
- **One filter**: `ItemFilters` in `:core:domain`, pure; an unknown length or date does not pass a length or date filter.
  Screens apply it with `filteredByItems`, which reads download states and the clock through the existing locals.
- **Date added**: queue rows remember when they were queued (`QueueEntry.addedAt`, Room v28 `queue_items.addedAtEpochMs`,
  `MIGRATION_27_28`); a moved item keeps its date (`QueueSnapshot.stampedSince`); a row queued before v28 has none rather
  than an invented one. Downloads use `downloadedAt`. Playlists have no reorder, so their order is the add order and
  they need no column.
- **Queue sort is permanent, with undo**: `PlaybackQueue.sortAfterCurrent` permutes each group's slots after the playing
  item (the playing item never moves); the group ⋮ menu sorts one group, the header sorts every group within itself. A
  long snackbar offers Undo, which is refused unless the queue is exactly as the sort left it (`SortUndo`: a drag,
  another sort or a row learning its title in the meantime all refuse it). During a peek or Explore the sort starts
  after the place the queue left (`QueueSnapshot.place`), never above it; so do Play next, the Up next shuffle and the
  group shuffles (second review, 2026-10-16), and a refused Undo says so on the snackbar.
- **Queue filters are view only**: they hide rows; playback still plays everything.
- **Headers never squeeze the title**: the buttons that do not fit beside a title move to a line under it
  (`TitleAndActions`, used by `ScreenHeader` and `CollapsingTitle`); a wrapped collapsing title keeps the old 104 dp by
  sitting its title on the collapsed line. The Queue's title had been squeezed to one letter; "Subscriptions" broke
  mid-word.

## Consequences

- Paging lists (feeds, channel pages) sort and filter what has loaded so far, and page by the rows they show, so a
  filter hiding everything that arrives stops paging after one ask instead of walking the whole channel.
- An item with no date, length or channel sorts after those that have one, in every order.
- Corrected the same day after the batch review: rows from before v28 were being stamped with the moment of the first
  change after the upgrade; only rows new to the queue are stamped now.
- Tests: `ItemFiltersTest`, `SortingTheQueueTest`, `SortingTheQueueCanBeUndoneTest`,
  `AQueueEntryRemembersWhenItWasAddedTest`, `DownloadsMigrationTest.aRowQueuedBeforeV28HasNoAddedDateRatherThanAnInventedOne`,
  `TheQueueTitleIsNeverSqueezedTest`, `AScreenTitleNeverBreaksAWordTest` (both seen failing on the old headers).
- Logs: `sort` (chosen, with the previous order; filters changed), `queue` (sorted which group by what, undone, kept).

## Recorded 2026-10-31

- The queue's sort sheet ticks "As listed" after a sort, by design: a queue sort is an action that reorders the
  queue (with Undo), not a view, so afterwards the queue *is* as listed. Raised by the consistency audit; kept.

## Tried and reverted 2026-11-07: a smaller Queue header

At 1080x1920@480 (360x640 dp) with a long-title mini player the Queue tab showed a third of one row (the chips 46 dp,
a three-line header 157 dp, the offline banner 60 dp and the 242 dp mini player were all pinned). Four rows are not
reachable on that screen with these rows anyway: a row with a five-line title is about 200 dp and even a short one
about 92 dp, against 365 dp between the status bar and the mini player. The coordinator's call (Dewi delegated it) was a
⋮ overflow for collapse all, music/talk, Explore and Clear all (header down to two lines) and the chips and offline
line as the list's first item. It shipped as v0.1.891 and CI's instrumented job went red, so it was taken back out.
What was learned, so it is not tried again blind:

- **Two controls may not share a label.** The header's ⋮ was "More options", the label of every row's ⋮, so tests (and
  TalkBack) that take the Nth "More options" got the header's. Anything new on the Queue needs its own.
- **Anything of height before the first row stalls the reorder library's edge auto-scroll** (the 2026-10-16 note on the
  1dp spacer, ADR 40, is the same fault). Measured with `QueueRowDragTest.holdingADragAtTheBottomScrollsPastTheScreen`
  at 1080x1920@480: the chips and banner as a list item, as a second item after the zero-height one, and as
  `contentPadding` with the block translated by the scroll all stalled; only the block pinned outside the list passes.
  A block hidden once the list scrolls never settled (`QueueTitleSettlesAtAnyHeightTest`).
- **Pinned, with the shorter header, `MultiSelectTest` "in the queue several rows move to the top together…" never reached
  idle at exactly 1080x1920@480** (the main thread was in `waitForIdle`, frame after frame; it passed at 1080x1880 and with
  the old header). The header's height is constant across its collapse (measured), so the cause is not
  `CollapsingTitle`; it was not found. Whoever shrinks the header again must run that test at 1920 first.

## Recorded 2026-11-14: the header stops spending a line on search and a row on a second picker

Dewi's real phone (report 20261114T050301, 5,857 items, Pixel 7) showed half a row of list under a header of: the shell's
Play on row, the target chips, the title and its buttons, a second line of buttons, the 🔍 on a line of its own and the
offline banner. Nothing above was moved into the list, so every hard constraint of the section above still holds (the
header stays pinned outside the list, the reorder library's edge scroll is untouched).

- **The shell's Play on row is not drawn on the Queue tab** (the chips are the same choice; see
  [ADR 169](0169-play-on-is-a-choice-that-remembers-the-last-device.md), "one picker per screen"): 40 dp.
- **The shell's actions travel together.** `TitleAndActions` puts casting, ✨ Ask and 🔍 Search in one `Row` inside the
  `FlowRow`, so wrapping can never leave Search alone on a line, on any screen. This is the structural guarantee; the Queue
  also needed it to fit.
- **Clear all has compact padding** (6 dp each side, was 12): at 411 dp the second line was 387 dp of 383 dp with Search on
  it, so the line broke by 4 dp. A narrower or larger-font screen still wraps, with Ask and Search together.
- **No new control, no overflow, no label shared**: nothing was moved into a ⋮ (the 2026-11-07 attempt), so the
  "More options" clash cannot recur.
- Measured on `totum-api35` with the fake container, a 14-row queue with a group, music and talk, and three devices:

| Geometry | Header above the list before | After | List top (dp) | Gain |
|---|---|---|---|---|
| 1080x2400 @ 420 (411x914 dp) | picker row, chips, 3 button lines | chips, 2 button lines | 351 -> 251 | 100 dp |
| 1080x1920 @ 480 (360x640 dp) | picker row, chips, 4 lines (Search alone on the last) | chips, 3 lines (Ask and Search together) | 336 -> 284 | 52 dp |

- Tests: `TheQueueTabSpendsItsHeightOnTheListTest` (the row is on the other tabs and not the Queue and the choice survives the
  move between them; Search never alone on a line and two lines at 411 dp; both red on the old header: row count 1 and "search is
  alone on its line"). `TheQueueTitleIsNeverSqueezedTest`, `AScreenTitleNeverBreaksAWordTest` and `QueueTitleSettlesAtAnyHeightTest`
  unchanged and green.

## Amended 2026-12-03: the Downloads lists open on newest added, and no list offers an added order that does nothing

Dewi's phone report 20261203T070300-21ee3421 (v0.1.1021, dictated): in Library, Downloads, 🏠 On the Pi, "newest" did not put
a film downloaded today near the top. Three causes, all found in the code:

1. `MediaSort.NEWEST` orders by `publishedAt`, and a Pi job's item for a torrent or file has none (`HomeJob.mediaItem()`), so
   nulls sank to the bottom.
2. The Pi section passed no `added` key, so "Newest added" and "Oldest added" were offered and silently returned the list
   unchanged. The in-progress, failed and clean-up lists did the same: offered, did nothing.
3. `HomeJob` carried no time at all, so the phone could not know when a Pi download was queued or finished.

**Decisions**

- **Dewi's decision, 3 December 2026 ("Yes", asked whether the Downloads lists should open on newest downloaded rather than
  newest published):** the phone section and the 🏠 section of Library, Downloads open on **newest added**
  (`DownloadSort.DEFAULT` is `ByItem(ADDED_NEWEST)`). Only the downloads lists: `MediaSort.DEFAULT` stays `NEWEST` for every
  other list.
- **An added order is offered only where an added time is known** (`DownloadSort.offered(addedKnown)`, over the existing
  `MediaSort.offered`). The phone section knows it from `downloadedAt`, the clean-up review likewise, the 🏠 section from the
  jobs it was sent, and the in-progress and failed lists never (`failedSorts()`).
- **A list that cannot say when anything was added falls back to today's default (newest published) and keeps no added
  order picked earlier** (`DownloadSort.effective(chosen, addedKnown)`), so it can never offer or hold an order that does
  nothing. This is what an old Pi sending no times gets.
- **A choice is only a choice once made.** The remembered sort in `DownloadsTools` is now nullable (`null` = never picked),
  so a person who never touched it gets the new default, and one who picked the old default on purpose keeps it. The saver
  still stores an index into `DownloadSort.ALL` (-1 or out of range restores as "never picked"); `ALL`'s order is unchanged, so an
  index saved by an earlier build restores to the order it named. It only survives a configuration change or process death
  (`rememberSaveable`), never an app update, so no migration is needed.
- **The Pi records the times** (see [ADR 110](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md)):
  `JsonDownloadStore` stamps `queuedAtMs` when a row is first created (a row from before this change keeps none rather than an
  invented one) and already stamped `downloadedAtMs` when a download finishes; `DownloadRecord` carries both and
  `HomeJob.queuedAtEpochMs` / `finishedAtEpochMs` send them as optional epoch-millisecond fields (default `null`, `AskJson`
  ignores unknown keys), so a new phone reads an old Pi and an old phone a new Pi: **deploy order: any**. For a finished job
  with no recorded finish time the Pi falls back to the downloaded file's modification time when it can see the file, and
  sends none otherwise. The 🏠 section orders by `finishedAtEpochMs ?: queuedAtEpochMs` (`HomeJob.addedAtEpochMs`), jobs
  with no time last.
- **No date is added to a finished Pi row.** A phone download row shows its published date and size, not when it was
  downloaded, so the 🏠 row stays as it was; the order is visible in the sheet only.

**Logs.** The Pi logs `dewidebug` queued and finished times when it records them (`download` tag) and which job fell back to
its file's modification time (`home` tag); the phone logs which order the 🏠 section used and how many jobs had no time
(`downloads` tag, on change).

**Tests (red first):** `HomeJobTimesTest` (`:core:data`: the JSON both ways; `:cli`: the Pi's job carries the times and the
file fallback), `JsonDownloadStoreTest` (times recorded and kept across a restart), `DownloadSortTest` (the new default, the
fallback, no added order offered without a time, the saver), `HomeJobsSortTest` (a film with no publish date that finished
today comes first under newest added), `DownloadManagementTest` (the phone list opens on newest downloaded).

