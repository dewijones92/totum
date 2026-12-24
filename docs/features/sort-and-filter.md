---
title: Sort and filter
kind: feature
area: ui
status: shipped
updated: 2026-12-24
---

# Sort and filter

> ✅ **The Videos tab sorts "As listed" by default, 2026-10-30**, so a new page never re-sorts the rows already loaded. [ADR 98](../adr/0098-a-feed-never-moves-rows-already-loaded.md).

One control on every list header (the sort icon, with a badge counting active filters) opens one sheet: **Sort by**
(as listed, newest, oldest, added newest, added oldest, title A–Z, channel or show A–Z, longest, shortest) and **Show
only** (downloaded or not, or plays offline (✈️, [ADR 136](../adr/0136-offline-playable-is-whatever-routenow-plays-from-the-device.md); the same as downloaded outside the queue), length band, music / talk / videos, published today / this week / this month). Decision:
[ADR 66](../adr/0066-one-sort-and-filter-menu-everywhere.md). The text filter (the funnel, [list-filter.md](list-filter.md))
is separate and combines with these.

## Where

| List | Sort | Filters | Added date from |
|---|---|---|---|
| Videos feed, podcast episodes | ✅ | ✅ | — (not offered) |
| Channel page (videos, shorts), podcast page | ✅ | ✅ | — |
| Account playlists | ✅ | ✅ | — |
| Library downloads, on the phone | ✅ (plus its size orders); **opens on newest added** | ✅ | `downloadedAt` |
| Library downloads, 🏠 On the Pi | ✅ (plus its size orders); **opens on newest added** | text filter | the job's finished time, else its queued time (`HomeJob.addedAtEpochMs`) |
| Library downloads, in progress and failed | item orders and (in progress) size orders only; opens on newest published | text filter | — (no added order is offered) |
| Library downloads, clean-up review | ✅ (plus its size orders); opens on newest added | text filter | `downloadedAt` |
| Queue header (whole Up next, within each group) | ✅ changes the play order, Undo | ✅ view only | `queue_items.addedAtEpochMs` (v28) |
| Queue group ⋮ → Sort this group… | ✅ changes the play order, Undo | — | as above |

## Rules worth knowing

- A queue sort never moves the playing item, and only rearranges each group's items after it; other groups stay where
  they are. Undo is offered for ten seconds and refused once the queue has changed.
- An item whose length or date is unknown does not pass a length or date filter, so a filter never claims something it
  cannot know.
- Paging lists sort what has loaded so far; loading more re-sorts.
- Rows queued before v28 have no added date and sort last under either "added" order.
- Podcasts, Videos and playlist pages sort a list when it or its order changes, never for a download's progress, and above 200
  rows off the main thread (`SortedOnce`, [ADR 271](../adr/0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md), `SortedOnceTest`).

## Diagnostics

`sort` lines: the order chosen and the one it replaced, the filters set. `queue` lines: which group was sorted by what
with the queue's size and playing item, "sort undone", or "kept: its undo was not taken".

## 2026-12-03: the Downloads lists open on newest added, and nothing offers an order that does nothing

Report 20261203T070300-21ee3421: sorting the Pi's downloads by newest did not put a film downloaded today near the top (a
torrent has no publish date; the Pi sent no time; "Newest added" was offered and did nothing). Dewi's "Yes" of 3 Dec 2026: the
phone and 🏠 sections of Downloads open on **Newest added** (every other list keeps newest published). A list that cannot say
when anything was added (an old Pi, in progress, failed) opens on newest published as before, does not offer the two added
orders, and does not keep one picked earlier. A person who never picked an order gets the new default; one who picked newest
published keeps it. [ADR 66](../adr/0066-one-sort-and-filter-menu-everywhere.md), "Amended 2026-12-03". Log: `downloads`
`dewidebug the Pi section is ordered by …`.

## 2026-11-13: more lists

Group page, an artist's songs, an album's tracks, the episode picker: `MediaSort` and the filters. Downloads In progress,
Failed and On the Pi: the downloads orders (Failed: item orders only). Jellyfin, an artist's releases, the Not for me list
and the Inbox sources: `NameSort` (as listed, title, newest, oldest). Up next and the back and forward list: filter only.
