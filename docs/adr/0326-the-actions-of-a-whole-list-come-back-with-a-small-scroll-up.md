---
title: The actions of a whole list come back with a small scroll up
in_short: What brings the actions of a whole list back when you are deep in it
kind: adr
status: accepted
updated: 2026-12-28
---

# 326. The actions of a whole list come back with a small scroll up

- Status: Accepted. Run on GitHub's emulator on 2026-12-28 (see "What the runs showed"), not yet on a phone
- Date: 2026-12-28
- Builds on: [ADR 198](0198-a-header-slides-away-on-scrolling-down-and-comes-back-on-scrolling-up.md) (the page's own header),
  [ADR 325](0325-the-heading-of-the-queue-group-you-are-in-stays-at-the-top.md) (a heading that stays), ADR 66 (one sort and filter)

## Context

The title row of a page slides away and comes back with any small scroll up (ADR 198). What acts on the whole list often stood below
it, as a row of the list: play and shuffle an album, the filter chips of a podcast, Dismiss all. That row was only at the top, so in a
list of hundreds you had to scroll all the way back for it. Reading every list in the code after ADR 325 found ten of them.

## Decision

**1. One piece, `listActions(reach) { … }`** (`ui/common/ActionsInReach.kt`), for everything that acts on the whole list.

- At rest nothing has changed: the actions are one item of the list, in the place they always had, and they scroll away like one.
- Deep in the list a small scroll up slides them back over the rows at the top, together with the page's header, and scrolling down takes
  them away. Only they come back, not what stood above them (an album's cover, an introduction).
- They take no height from the list, so scrolling down costs nothing. That was the condition for Videos and Podcasts, so the strip of
  channels or shows and the feed choice are in it too.
- No tap goes through them to the row underneath.
- Actions taller than three quarters of the list are not held: hardly a row would show. They scroll away as before.
- With TalkBack on, or animations off, headers stay fixed (ADR 198), nothing may slide, and the actions are only the item.
- The filter field is part of the piece where the filter button is, so opening the filter deep in a list opens it where you are.

It is on: a playlist of the account, an album, all songs of an artist, New from phones, a podcast (and a book's own buttons), Podcasts,
Videos, videos, music and photos on this phone, the torrent results in search, and the episode picker. The channel, podcast and playlist
pages that open over a tab now have a `HeaderScrollHost`, so their title row slides as well, as it did on the tabs.

**2. Downloads puts them in the page's header.** The section chips, sort, filter, Try all again and Clear stand above the list with
`scrollsAway()`, as the queue's do. Its groups stay at the top of the list (3), and a list holds only one thing there. Where headers
stay fixed they are the first item of the list, as before. Choosing a section starts at its top. "Cancel all" stays beside "Downloading
now": the progress strip, which never hides, has a Cancel too.

**3. The card of an open group of files stays at the top while its files go by**, as a queue heading does, through the same piece. What was
`OverTheRows` in the queue is now `HeldAtTheTop`, and the place kept after a change is `ListPlace`; `QueuePlace` only says which row that is.
The held card is short: its name, how many files, and the fold. Closing it keeps the place and brings the whole card back, with its
progress and its Cancel or Try again. The first file that is in no group ends the hold.

**4. A row of Up next in the full player has "Group: <name>"** in its menu, for the phone's queue and a device's. It is the same `GroupMenu`,
without Select, because the player has no list to select in.

Rejected: a page of its own kind for each list; moving all actions above the list, which changes how an album looks at rest and brings its
cover back too; a button that jumps to the top, which loses your place.

## Consequences

- A heading held in its short form keeps the height of its whole form reserved, so the rows no longer shift by a few pixels when it is whole
  again. This changes ADR 325's queue as well. The next heading therefore pushes a short one away a little early.
- A list may have either a held heading or `listActions`, not both. `CLAUDE.md` names the two pieces.
- Sliding is read in the layout pass, as in ADR 198: nothing recomposes while you scroll, and nothing is done per playback tick (ADR 61).
- At large letters (1.5 times and up) the torrent filters fold to one line that says which one is on (`FoldAway`, ADR 312), because they
  were over the three quarters. Left open there, they scroll away with the list.
- The log says `<host> header slid away` and `back in full` as before, `the list goes to item N for closing …`, and
  `the menu of group … asked for from Up next in the player`.

## What the runs showed (2026-12-28, emulator with a 320 x 640 dp screen)

- Every page above passes the contract at ordinary letters, and at the largest on a 360 x 640 dp screen; the episode picker, which has a
  window of its own, was run at ordinary letters only. The whole instrumented suite of `:app` ran once: 1,352 tests, five red, all five
  faults of the tests (a missing home server in a fixture, twice; two taps or checks outside a small screen; a row the list had only made
  ready), which passed in the next runs.
- The tightest are the album, 349 of 568 px, and the torrent results, 146 of 320 px. Before their filters folded those took 285 px.
- The pictures at the largest letters showed "Clear all" of the failed downloads squeezed into a column; it now moves to the next line.
- With the pieces broken on purpose (`listActions` a plain item, no heading held) the tests that guard them turn red: 21 of the 23 page
  runs. The other two are Downloads, whose actions are in the page's header and not in this piece.
- Not shown: how the sliding feels on a phone.

Tests: `ActionsStayInReachTest` takes every page above through one contract, also at the largest letters on a small screen; `ListActionsTest`,
`OpenGroupKeepsItsCardTest`, `GroupMenuInUpNextTest`, `TorrentControlsTest` (the fold); JVM `ActionsInReachTest`, `ListPlaceTest`, `HeaderScrollTest`.
