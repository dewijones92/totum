---
title: Shortcuts — pin anything; a pin plays at once
kind: feature
status: shipped
area: library
updated: 2026-12-29
---

# Shortcuts

Long-press anything and choose **📌 Pin** or **🏠 Add to home screen**. Pins appear in a **📌 Pinned**
row at the top of the Music tab's home and of Library, and as icons on the phone's home screen. A tap plays
the pin straight away; a video opens the full player. Every pinned and recent tile says what it is under its
title (📻 Radio, 💿 Album, 🎵 Every song, 🔀 Shuffle all, 🎤 Artist, 🎵 Song …), because one artist's radio, album and
songs all carry the artist's name (report 0.1.824: *"isn't the lists a bit ambiguous what is what?"*). Decisions: [ADR 28](../adr/0028-pins-and-home-screen-shortcuts.md).
The parts of Totum itself (the clock, Stats …) get their icons from the same `HomeScreenShortcuts`: [parts](parts.md).
Un-pinning and "Remove from Recently" offer Undo on the shell's snackbar and put the tile back in its slot
(2026-11-06, [ADR 128](../adr/0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md)).

A card also says what the item's row says: who made it, whether it is on the phone or the Pi, how far in you are and whether
it is played. A show says how much of it is on the phone and unplayed, an album or an artist how many of its songs are here, an account
playlist how many were saved from it (or that it can't tell, because its songs are not stored), and a radio that it streams. An item that is not saved says so
([ADR 278](../adr/0278-everything-you-can-play-says-where-it-is-kept.md)). **↕️ Rearrange**, in the Pinned row's header and in a pinned thing's
long-press menu, opens the pins as a list to drag by the handle (or Move up / Move down with a screen reader). The order is
kept, travels in the backup and comes back with a restore
(2026-12-24, [ADR 264](../adr/0264-a-pin-says-what-its-row-says-and-pins-can-be-rearranged.md)).

| What | Where |
|---|---|
| The pin model and its codec | `app/…/pins/Pin.kt` |
| Storage, backup | `pins/PinStore.kt`, `pins/PinBackup.kt` |
| An icon that opens a page instead of playing (a [timer](clock.md)) | `pins/HomeScreenDoor.kt`, asked for and kept up to date by the same `HomeScreenShortcuts.requestPin` and `refresh` |
| Playing a pin | `pins/PinPlayer.kt` (the tile menu's Shuffle and song-seed go through `PinTileActions`, which also records the pin reason) |
| Home-screen and app-icon shortcuts (one dynamic Recently shortcut; the static ones, see [the recorder doc](totum-recorder.md), keep the other launcher slots) | `pins/HomeScreenShortcuts.kt`, `xml/shortcuts.xml` |
| The closed door behind every icon, and what a link for a pin from another app gets instead ([ADR 338](../adr/0338-other-apps-can-work-with-totum.md)) | `parts/HomeIconActivity.kt`, `pins/PinIcons.kt`; `HomeScreenShortcuts.moveOldIcons` moves the icons made before, at every start |
| What a card says, where it is kept, and how much of a collection is | `ui/common/ItemCard.kt`, `ui/common/KeptLines.kt`, `pins/PinHoldings.kt` |
| Rearranging | `ui/common/PinRearrange.kt`, `PinStore.move`; the list is `ui/common/RearrangeList.kt`, shared with the queue's Refine page, and `ui/common/DragGrip.kt` is shared with the queue too |
| Menu entries, the row, the page toggles | `ui/common/Pins.kt`, `ui/common/PinnedRow.kt`, `MediaItemSheet.kt` |

## Tests

| Level | Where | What |
|---|---|---|
| unit | `app/…/pins/PinsTest` | every kind round-trips; one pin per key; album as a music group; a video flags the player; an artist with no id plays its mix; a show plays its newest unplayed episode |
| unit | `app/…/ui/common/PinKindTest` | a radio, an album and every song by one artist each say what they are; a shuffled album says so |
| unit | `app/…/pins/PinBackupTest` | pins travel in a backup and merge on restore, in the backup's order |
| unit | `app/…/pins/AShieldedPinShowsNoPictureTest` | a home-screen icon for a video the spoiler shield hides asks for no picture |
| unit | `app/…/pins/PinMoveTest`, `PinHoldingsTest` | moving a pin, also while others come and go; what a show or album holds |
| instrumented | `app/…/ui/PinCardsTest`, `PinRearrangeTest` | what a card says, titles in line, large letters; the ways into Rearrange, dragging, Move up / Move down |
| instrumented | `app/…/pins/OnlyTotumsOwnIconsStartSomethingTest` | a pin's icon plays; the same link from another app starts and locks nothing and says why; an icon of the version before is moved, keeps its name, and plays (and locks, when it was made to) when tapped; the old action of the Treat asks for none; the Treat of the app's icon goes through the closed door |

## Tests owed (2026-11-06 consistency sweep)

`PinStore.unpin` / `RecentActions.forget` returning the slot and `restore` putting the tile back there (and clamped when
the list has shrunk); the pinned tile menu's Shuffle and song-seed recording `Chosen(PIN)`; un-pin and Remove from Recently
showing Undo (instrumented).
