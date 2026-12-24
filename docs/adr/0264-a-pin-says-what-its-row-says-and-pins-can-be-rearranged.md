---
title: A pin says what its row says, and pins can be rearranged
kind: adr
status: accepted
updated: 2026-12-24
---

# 264. A pin says what its row says, and pins can be rearranged

- Status: Accepted
- Date: 2026-12-24
- Amended: 2026-12-24 by [ADR 278](0278-everything-you-can-play-says-where-it-is-kept.md): every kind of pin says how much of it is kept, or that it cannot tell. Below, an
  album with no songs here and an account playlist said nothing.
- Builds on: [ADR 28](0028-pins-and-home-screen-shortcuts.md) (pins, their store and their backup),
  [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (no work per tick),
  [ADR 257](0257-a-collection-is-downloaded-whole-through-one-seam-and-adding-to-a-playlist-says-what-it-did.md) (`offlineCountOf`)
- Source: Dewi, 24 Dec 2026: pins should show more, such as whether they are offline, and should be possible to rearrange. The
  details below are Claude's call.

## Context

A pin's card showed its picture, length, title and kind. A row for the same item also says who made it, whether it is on the
phone or the Pi and in what form, how far in you are and whether it is played. So the tiles you use most said the least. Pins were
also stuck in the order they were pinned: the only way to bring one to the front was to unpin it and pin it again.

## Decision

**A card says what a row says, through the row's own pieces.**

- `ArtworkWithProgress` (it was private to `MediaItemRow`) draws the picture, length, unplayed dot, blur and progress sliver for
  rows and cards. `ItemCardFacts` puts the maker's line (`makerFact`), `MediaItemStatus` and `DeviceMarkBadge` under a title. Neither has
  words of its own.
- Pinned and Recently stay one card. Carry on in Library and the video choices on the Kid TV page use the same pieces.
- Space for the sliver is kept under every picture, so titles in a row start at the same height. A card grows with the letter size,
  up to 1.6 times, so words are not chopped up at large sizes.

**A pinned show or album says what is in it, only if the phone already knows.**

- `PinHoldings` reads stored episodes, downloads and play states. A show gives "📱 3 of 20 on this phone" (`offlineText`) and
  "🆕 12 unplayed" (`MediaFilter.UNPLAYED`, so the number matches the filter). An album gives "📱 5 songs on this phone": its songs carry
  their album, but how many it has is not stored.
- An account playlist's songs are not stored, so it says nothing. Finding out would cost YouTube calls to draw a tile.
- It counts off the main thread and only when an answer can change. A download getting further changes nothing. It stops 5 s after
  the last card goes.

**Rearranging is a list with the queue's handles.**

- ↕️ Rearrange is in the Pinned row's header and in a pinned thing's long-press menu, once there are two pins. A long press on a card already
  opens its menu, so cards are not dragged in place.
- The sheet lists the pins front first. The handle is `DragGrip`, lifted out of the queue, and so is the wait for the list to show a
  move (`shownInTime`). Each row has Move up and Move down for a screen reader.
- Each move is kept as it is made. There is no Save.
- `PinStore.move(key, toPlaceOf)` names both pins and works on the list as it is at that moment. A pin added or removed during a drag is
  never lost or brought back; a move over a pin that has gone does nothing.
- A new pin still goes to the front. Adding a pinned thing to the home screen no longer moves it there.

**A restored backup brings its order.** The backup's pins come in the backup's order; pins only this phone has are the newer ones and go in
front. Before, this phone's order won, so an arranged row was lost on any phone that already had pins.

## Consequences

- A new fact on `MediaItemStatus` reaches every card with no more work.
- The app icon's one shortcut still follows `appIconShortcuts`: the newest Recently tile first, then the front pin. So the front pin shows there
  only while Recently is empty.
- Other places that show an item without its status, not changed here: the Up next rows under the player and the Treat picker's chips.
- Not yet seen on a phone. Pictures come from CI (`pin-cards-*`, `pin-rearrange-*`).
