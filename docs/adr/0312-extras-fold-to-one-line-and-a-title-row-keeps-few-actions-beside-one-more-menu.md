---
title: Extras fold to one line, and a title row keeps few actions beside one More menu
in_short: What goes in a title row, in its More menu, and in an extra that folds to one line
kind: adr
status: accepted
updated: 2026-12-28
---

# 312. Extras fold to one line, and a title row keeps few actions beside one More menu

- Status: Accepted
- Date: 2026-12-28
- Amends: [ADR 66](0066-one-sort-and-filter-menu-everywhere.md) (where the sort icon is), [ADR 233](0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md) (where Put in order is),
  [ADR 125](0125-active-modes-are-one-flow.md) (how the modes are shown), [ADR 136](0136-offline-playable-is-whatever-routenow-plays-from-the-device.md) (where its chip is)
- Builds on: [ADR 198](0198-a-header-slides-away-on-scrolling-down-and-comes-back-on-scrolling-up.md), ADR 303 (the sending card)

## Context

A phone report of 28 December: "too much on the screen, it is hard to see the queue". On the Queue tab the update banner, its
progress a second time, the device chips, a title with eleven icons on two lines, the download summary with its chip, and a mini
player with a row of chips and a volume slider were all open at once. One queue row was whole.

Each of them is wanted by somebody. None is wanted all the time.

## Decision

One rule for every tab: **an extra is one short line; a tap opens it, and it stays as it was left.**

- **`FoldAway` is the one way to fold.** `Fold` lists what folds: the sending card, the update banner, the queue's download summary,
  the mini player's modes, its cast volume, and at large letters the torrent filters (ADR 326). `Folds`
  remembers, on this device, which are open. Each starts closed.
- **What is acted on, or hides something, stays in sight while folded**: the update banner keeps its first button, and a filter that
  is on keeps its chip.
- **A title row keeps its most used actions; the rest are in one menu that says "More"** (`MoreAction`, given a list of `MoreItem`s).
  On the Queue tab the row keeps filter, jump to playing and search. Sort, both shuffles, Put in order, Collapse all, Send to…,
  music ⇄ talk, Explore, Clear all and Ask are in More, each with its name. On Videos and Podcasts it holds Sort and Ask. One lone
  action keeps its own icon: a menu of one saves nothing. A badge on an item shows on the closed menu too.
- **Progress is said in one place.** An update coming in is an operation in the progress strip, with its Cancel and the reason an
  older one is fetched. Its banner is away until that ends.
- **The strip of running work does not fold.** It is short-lived, and its Cancel has to be in reach.
- **The number that is kept: three whole queue rows** at rest on a 411 × 914 dp phone with the mini player up and no banner.

## Consequences

- Clear all, the shuffles and Explore on the Queue tab are now two taps instead of one.
- A new extra on any page folds with `FoldAway`; a new title-row action is a `MoreItem` unless it is used on most visits.
- Whatever an item in More opens (a sheet, a question) must live outside the menu, which is gone once it is tapped.
- Text still wraps. A screen reader hears each line as something to expand or collapse.
- The log says `the fold <name> was opened` or `closed`, and `picked in More: <what>`.

Tests: `ThreeQueueRowsShowAtRestTest`, `FoldsAndMoreTest`, `OfflineSummaryTest`, `ActiveModesRowTest`, `OutOfDateBannerTest`,
`UpdateBannerSaysTest`, `UpdateFetcherTest`.
