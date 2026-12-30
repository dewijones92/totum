---
title: The heading of the queue group you are in stays at the top
kind: adr
status: accepted
updated: 2026-12-28
---

# 325. The heading of the queue group you are in stays at the top

- Status: Accepted
- Date: 2026-12-28
- Builds on: [ADR 198](0198-a-header-slides-away-on-scrolling-down-and-comes-back-on-scrolling-up.md) (the page's own header),
  [ADR 312](0312-extras-fold-to-one-line-and-a-title-row-keeps-few-actions-beside-one-more-menu.md), ADR 260 (one queue page),
  ADR 268 (a group is one panel)

## Context

A phone report of 28 December, from a queue with thousands of items in dozens of groups: to remove a very big group, or to move it
to the top, you have to scroll all the way back to its heading, because only the heading has the menu.

Two more faults sat behind it. The list follows its first row on screen. If that row was in a group that moved to the top, the list
went to the top with it. If the group was folded or removed, the list kept only its row number, which was then somewhere else.

## Decision

- **The heading stays while its rows go by under it**, and the next heading pushes it away. It is the list's own `stickyHeader` and
  the very same `GroupHeader`, not a copy laid over the list. So it is there once, for the eye, the finger and a screen reader.
  "Added by you" stays too. The page's header slides away above it as before.
- **It has no drag handle while it is held at the top.** Picking a group up folds it. Deep in a group that takes away every row on
  screen, and the list would lose the heading under the finger. The handle is back once the heading is in its own place, and the
  menu moves a group from anywhere.
- **What the list shows after a change is chosen before the change** (`QueuePlace`), and taken in the frame that first draws it:
  - folded or opened from the held heading, or by Collapse all: that heading is at the top;
  - moved or removed while the top of the list is inside the group: **what came after the group takes its place**, with its heading.
    If nothing came after it, the end of the queue shows. The list never goes to the start of the queue with the group;
  - the same change made while the top of the list is in another group: the list does not move.
  - The place is forgotten if the change changed nothing, if you scroll first, or if the change takes more than five seconds.
- **At most about a quarter of the list.** A taller heading is held in a short form of the same component: its whole name, the fold
  and the menu, without the lines of facts and the shuffle button. The name still wraps and is never cut, so a very long one can
  take more.
- **A row's own menu has "Group: <name>"**, which opens the same `GroupMenu`. It is also there in a filtered list, which has no
  headings.
- **Jump to what is playing ends below the held heading**, and a playing row hidden by it counts as not on screen.
- A held heading lies on the page's own colour and lets no touch through to the row under it.

Rejected: a second heading drawn over the list (two to keep alike, read twice, and a drag that starts in one and lives in the other),
and a button that jumps back to the heading (it still loses your place).

## Consequences

- Removing a group is asked about and held to confirm, as before. It still has no undo.
- The whole queue page, on the phone and on every device, has this from one place, because there is one `QueuePage`.
- Which heading is held is `QueueLayout.pinnedHeading`, a search over places that are worked out once per change of the queue. Nothing
  is built while scrolling, and nothing is done per playback tick (ADR 61).
- `WatchForOverlappingRows` leaves out the held heading, which lies over a row on purpose, and still reports rows over rows.
- The log says `the list goes to row N for …` after such a change, and `the menu of group … asked for from row #N`.
- Other lists had a milder form of this fault. [ADR 326](0326-the-actions-of-a-whole-list-come-back-with-a-small-scroll-up.md) cures it, with
  this heading as a shared piece (`HeldAtTheTop`, `ListPlace`), and gives Up next in the player the same "Group: <name>".

Tests: `PinnedHeadingTest`, `QueueHeadingStaysTest`.
