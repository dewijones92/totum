---
title: 🎶 Local playlists, with phone files
kind: feature
area: library
status: playlists shipped; phone files in a playlist, Add files on a playlist page and Copy to the Pi built 2026-12-12 (wave F pack F10, ADR 244; JVM tests only, none seen on a device)
updated: 2026-12-12
---

# 🎶 Local playlists, with phone files

A local playlist is a named, ordered list of `PlayableItem`s kept in Room (`LocalPlaylistStore`), able to mix a podcast episode, a
video, a downloaded song and a file on the phone. Decisions: [ADR 244](../adr/0244-a-search-says-where-it-searches-from-a-picked-file-is-a-phone-file-and-a-phone-file-can-be-copied-to-the-pi.md);
the request that began it is [the todo](../todos/playlists-from-phone-files-and-totum-items.md).

## What it does

- **Any item goes in**: the item menu's *Add to playlist* (`rememberPlaylistPicker`, which maps a `MediaItem` through `toPlayableOrNull`,
  so a phone file is accepted), the multi-select bulk action, and **➕ Add files** on the playlist page, which opens the system picker for
  audio and video and puts the files straight into that playlist (the sheet then says where they went and lists any it refused).
- **It plays as a group**: *Play all* asks Now, After this one or End and queues the list through `PlaybackQueue.placeAll` as one removable
  run labelled with the playlist's name (`QueueGroup(id, name)`); tapping a row plays from it to the end as the same group.
- **A phone file in a playlist** plays from its file on this phone like any phone item (ADR 176). It is not playable on the Pi's targets
  unless it was copied there (**📤 Copy to 🏠 Pi** in the item menu, ADR 244 section 4), and a batch containing one still stays on the phone
  for them (ADR 215).

## Files

| Piece | Where |
|---|---|
| Store, items, order | `core/data/…/playlist/` (`LocalPlaylistStore`), `app/…/ui/playlist/` |
| Add files on a page, the sheet, the one picker launcher | `app/…/ui/library/AddedFilesAsk.kt` (`rememberAddFilesLauncher`), `app/…/phonemedia/AddedFiles.kt` (`PlaylistLanding`), `LocalPlaylistDetailScreen` |
| The group | `LocalPlaylistDetailViewModel.playAll` / `playFrom` (`QueueGroup(id, name)`) |

## Tests

`LocalPlaylistWithPhoneFilesTest` (a phone song, a phone film and a web video play as one group; a phone item is accepted as playable),
`AddedFilesTest` (into a playlist), `LocalPlaylistDetailUndoTest`.

## Owed

- Looking at the playlist page and the sheet on a device (the system picker cannot be driven from a JVM test).
- A playlist's phone members do not show that the Pi has a copy, and a mixed playlist cannot yet play on a Pi target.
