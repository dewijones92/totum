---
title: Play history
kind: feature
status: shipped
area: library
updated: 2026-12-08
---

# Play history

A "Recently played" list across both pillars, in Library → History. Most-recent
first, tap to replay, Clear all.

**Clear all offers ↩️ Undo, not a confirm** (2026-11-06, the coordinator's call; Dewi delegated it, ADR 128). The old hold
to confirm is gone. `PlayHistoryStore.clear()` returns the entries it removed (most recent first) and `restore(items)` puts
them back in their old order **behind** anything played since, skipping items already present and never past the cap
(Room gives each restored entry a timestamp just older than the oldest entry still there). The snackbar's window is long;
Undo runs on the application scope, so it works after leaving the page. The snapshot is held in memory (`HeldRemoval`),
so a process death inside the window loses the undo. Code: `ui/history/HistoryClearing.kt`.

## Seam

`PlayHistoryStore` (port, `:core:data` `data/history/`) — one store for both
pillars. It reuses `PlaylistItem` (a `MediaItem` + a `PlaylistPlayback` handle),
the same shape the local-playlist store persists, so a history entry survives
stream-URL expiry: a video keeps its stable watch URL, a podcast its enclosure.

- Fake: `InMemoryPlayHistoryStore` (dedup-by-item, move-to-front, capped at 50).
- Impl: `RoomPlayHistoryStore` over `PlayHistoryDao` / `PlayHistoryEntity`
  (`play_history`, DB v9). Rows denormalize the display fields + play handle.
- Wired in `AppContainer.playHistoryStore`.

## Recording (one entry per pillar, no double-count)

- **Videos** are recorded in `VideoPlaybackLauncher.play()`, against the stable
  watch URL — so a replay re-resolves through the launcher (streaming URLs expire).
- **Podcasts** are recorded via a `Media3PlaybackController.onPlay(item, kind)`
  callback, guarded to `kind == PODCAST`. All podcast plays go through the
  controller and their enclosure URL is stable. Videos reach the controller as
  `kind == VIDEO` (quality switches, Listen mode) and are skipped there — the
  launcher owns them — so nothing is recorded twice.

## Which device (2026-12-08, ADR 220)

Each entry can say where it was played. `record(item, on: PlayedOn?)` stores the device id and label
(`play_history.playedOnId` / `playedOnLabel`, nullable, Room 31) and `observePlayedOn()` gives the item id to device map.
The phone's plays are recorded as `📱 This phone` when a home server is set up (`TargetsRepository.available`); a Pi
target's plays (TV, speaker, browser, Jellyfin) are kept by the Pi itself (ADR 224): `PlayJournalKeeper` applies
`TargetPlayLog.seen` to its own 2-second look at the decks and to every queue and control answer, once per item that begins
playing on a device, and keeps 500 plays or 30 days in `home/.totum/targets/plays.jsonl`. The phone's `PiPlayCollector`
reads `GET /targets/plays?after=<seq>` after each whole read, each command answer and once when the app opens, and records
each play with its device through `record`, so a play that began while the app was closed appears with the TV's name the
next time the app reads. The cursor (epoch and seq per home server) survives a restart; on first contact it adopts the log's
head and records nothing already in it; a new epoch (the Pi lost its file) is read from the start. While the Pi offers the
log the phone's own `TargetPlayRecorder` records nothing; on a 404 (an older Pi) or while unknown it is the fallback, which
is the ADR 220 behaviour (it records what the phone reads; the first read after launch only learns what is already
playing). A collected play is stamped at the time the Pi saw it begin (`record(item, on, atMs)`, no schema change: it
fills the existing `lastPlayedAtEpochMs`), so it sits where it belongs in the list; an entry for the same item that is
already newer keeps its time and its device, and a time ahead of now is clamped to now (`PlayTimes.stamp`, logged). A row with no
device (everything recorded before 2026-12-08, or with no home server) shows nothing. Undo of Clear all keeps each
entry's device (`HistoryEntry`). The badge on every row and the item page's Device fact read the same `DeviceMark`
(`▶️ Playing on LG TV`, `⏸️ Paused at 41:10 on Soundbar`, `📺 Played on LG TV`); see
[pi-plays-everywhere.md](pi-plays-everywhere.md). Backup and restore do not carry the device.

Batch-end (2026-12-08, ADR 220): the badge is also on the Library's Carry on card and the Up next rows, and the mini player
puts it on its own line under the title so a long mark cannot squeeze the title. The words come from one function,
`deviceStateWords`, which the remote queue heading, the operations strip and the Kid TV tile also use (so a paused TV reads
`⏸️ Paused at 2:05 on LG TV` everywhere and a starting one `⏳ Starting on LG TV`, no ellipsis). Rows that still carry no
badge: pinned rows, the download card header, torrent hit rows, book sections and music collection rows (an ADR 108
follow-up, not built). The remote queue heading also says `⏳ Starting on LG TV` while a deck is starting (it said "Paused"
until 2026-12-08; `remoteHeadingWords`).

## A play on a target keeps what the phone knows (2026-12-08, ADR 224)

The Pi's copy of an item is often poorer than the phone's (a placeholder title, no thumbnail, author or length). Both ways a
target play reaches History (`PiPlayCollector` and `TargetPlayRecorder`) go through the one `recordPlay` in
`TargetsRepository`, which asks the `KnownItems` seam (`:core:data` `history/KnownItems.kt`) what the phone already knows
about the id: the queue, then the downloads, then History itself, each filling what the earlier ones lack. A known item is
recorded with the phone's facts and only gaps are filled from the Pi's copy (`PlayableItem.fillingSilenceFrom`, the rule the
queue's "queued again" copy already used); an item the phone does not know is recorded as the Pi sent it. The log says which
(`dewidebug history: <id> from <device>: the phone knows this item; recorded with the phone's facts […]` or `… does not know
this item; recorded as the target sent it`). Not consulted: feed caches and subscription listings (the item is not looked up
there, so an item known only from a feed stays as the Pi sent it).

## Persistence detail (DRY)

`PlaylistItemColumns` (interface, `:core:database`) is the shared denormalized
column contract; both `LocalPlaylistItemEntity` and `PlayHistoryEntity` implement
it, and `playlistItemFrom(columns)` is the single mapper back to a `PlaylistItem`.

## Files

- `core/data/.../data/history/PlayHistoryStore.kt`, `fake/InMemoryPlayHistoryStore.kt`
- `core/database/.../PlayHistoryEntity.kt`, `RoomPlayHistoryStore.kt`, `PlaylistItemColumns.kt`
- `app/.../ui/history/PlayHistoryViewModel.kt`, `PlayHistoryScreen.kt`
- `app/.../ui/library/LibraryScreen.kt` (History nav entry)
- `app/.../video/VideoPlaybackLauncher.kt`, `core/playback/.../Media3PlaybackController.kt` (recording hooks)

## Tests

`PlayHistoryStoreTest` (order / move-to-front dedup / cap / clear, and clear-then-restore: order, newer plays stay on
top, no duplicates, the cap; a play remembers its device, a replay replaces it, undo keeps it, an old record has none),
`HistoryClearingTest` (the Undo path through the held snapshot), `RoomUndoTest`
(`:core:database` instrumented: the Room side of restore; written, not yet run on a device). Verified
on-device: play a video and a podcast → both appear under Library → History,
most-recent first; tap replays; Clear all empties it.

The history also feeds the Library's ▶️ Carry on row (2026-11-06): the half-watched items in it, newest first, joined to
the play-state map ([carry-on-row.md](carry-on-row.md), ADR 137).
