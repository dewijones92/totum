---
title: 🎶 Local playlists, with phone files and whole-playlist downloads
kind: feature
area: library
status: playlists shipped; the same on every device built 2026-12-26 (ADR 296; seen on an emulator, not on two real devices); phone files in a playlist, Add files on a playlist page and Copy to the Pi built 2026-12-12 (wave F pack F10, ADR 244; JVM tests only, none seen on a device); whole-playlist download and what an add did built 2026-12-24 (ADR 257)
updated: 2026-12-26
---

# 🎶 Local playlists, with phone files and whole-playlist downloads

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

## The same on every device (2026-12-26, [ADR 296](../adr/0296-the-same-playlists-on-every-device-through-the-pi.md))

- **Every device signed in to the Pi has the same playlists**, ⭐ Starred too. Adding, removing, renaming, deleting and Undo go to the others by
  themselves. "🤖 For you" and the queue stay on their device.
- **The first time**, a playlist joins the one of the same name, and nothing is removed. The page says once "🔄 3 playlists joined with the ones on
  your other devices".
- **One line under the title** says "🔄 Same on all your devices · just now", or why not: the Pi does not answer (and how many changes wait), not
  signed in, the Pi has to update, no copy of the playlists could be saved in Downloads before the first join, or off. Without a home server there is no line.
- **An Undo about a song goes away** when another device deletes its playlist: there is nothing left to put the song back in.
- **🗑️ Recently deleted (n)** at the end of the page: what was deleted on any device in the last 30 days, on which one, and **Bring back**.
- **A file of another device** is grey and says "📱 Only on the phone". Tapping it does nothing and *Play all* passes it over. With a copy on the Pi
  it plays like anything else.
- **The switch** "🔄 Same playlists on all your devices" is in Settings under the home server, on by default. Off stops every call and leaves the
  playlists as they are.
- **The playlists as they were** before the first join are in `Download/Totum` for 30 days; ADR 296 says how to go back to them.

## Making one and taking it offline (2026-12-24, [ADR 257](../adr/0257-a-collection-is-downloaded-whole-through-one-seam-and-adding-to-a-playlist-says-what-it-did.md))

- **Make one from a few songs**: press and hold a song in any list, tick the others, *Add to playlist*, type a name. The message
  says what happened ("✅ Added 5 to “Road trip” · 2 already there") and **Open** goes to the playlist.
- **⬇️ on the playlist page** fetches what is missing, after one question for the whole batch. It is the same button and the same
  rules on ⭐ Starred, an account playlist and an album. ⭐ Starred and an account playlist are read to their last page first; if a
  page fails, the question says the rest could not be read and offers what was found.
- **The line under it** says "📱 12 of 30 on this phone", what is on its way and what can't be downloaded. A phone file counts as
  on the phone. In Library > Playlists every row has the same line.
- **Several at once**: press and hold playlists in the list, then ⬇️ Download all. An item in two of them is fetched once.
- **Removing never deletes**: a downloaded file stays when its item leaves the playlist or the playlist is deleted.
- **An empty playlist** says how to fill it and has a Search button.

## Files

| Piece | Where |
|---|---|
| Download a whole collection, the question, the line | `app/…/downloads/CollectionDownloads.kt`, `app/…/ui/common/DownloadAll.kt`, `core/domain/…/OfflineCount.kt` |
| Reading a list to its last page | `lib/common/…/PageWalk.kt` (`walkPages`) |
| What an add did, and Open | `core/data/…/playlist/PlaylistAddition.kt` (`addAll`), `app/…/ui/playlist/PlaylistAdded.kt`, `PlaylistRequests.kt` |
| Counts for every row, without work per percent | `app/…/downloads/DownloadStandings.kt`, `LocalPlaylistStore.observeMembers` |
| Store, items, order | `core/data/…/playlist/` (`LocalPlaylistStore`), `app/…/ui/playlist/` |
| The same on every device: the rule, the changes, the call | `core/data/…/playlist/shared/` (`SharedPlaylistBook` on the Pi, `PlaylistSharing`, `SharingPlaylistStore`, `PlaylistTaker` in the app) |
| The Pi's file and route | `cli/…/serve/PlaylistRoutes.kt` |
| When it is asked, files elsewhere, the copy before the first join | `app/…/playlists/` (`SharedPlaylists`, `PlaylistsBeforeSharing`) |
| The line, Recently deleted | `app/…/ui/playlist/SharedPlaylistsUi.kt` |
| Add files on a page, the sheet, the one picker launcher | `app/…/ui/library/AddedFilesAsk.kt` (`rememberAddFilesLauncher`), `app/…/phonemedia/AddedFiles.kt` (`PlaylistLanding`), `LocalPlaylistDetailScreen` |
| The group | `LocalPlaylistDetailViewModel.playAll` / `playFrom` (`QueueGroup(id, name)`) |

## Tests

`LocalPlaylistWithPhoneFilesTest` (a phone song, a phone film and a web video play as one group; a phone item is accepted as playable),
`AddedFilesTest` (into a playlist), `LocalPlaylistDetailUndoTest`. Whole-playlist downloads and adding: `OfflineCountTest`, `PageWalkTest`,
`CollectionDownloadsTest`, `WholePlaylistDownloadTest`, `DownloadAllLabelTest`, `PlaylistRequestsTest`, `LocalPlaylistStoreTest`; instrumented
`PickSongsAndDownloadPlaylistsTest`, which also takes the pictures.

## Diagnostics

`[download] dewidebug download all of "<title>" from <where>: N in all, N on the phone, N in progress, N to ask for [listed twice=…,
cannot be fetched=…, whole list=…, how=…]` · `[playlist] dewidebug added N to "<name>" …` ·
`[playlists] dewidebug synced (<why>): said N, heard N list(s) with N item(s); … number a -> b` on the phone and `[playlists] dewidebug heard …` on
the Pi, numbers only · `playlists.shared`, `playlists.filesElsewhere` and `playlists.onlyANewerAppCanRead`
in the state block · `[nav] open the playlist <id> (from …)`.

**Undo of a deleted playlist (2026-12-25, [ADR 280](../adr/0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md)).** A playlist deleted from its page and brought back with Undo opens again. Test:
  `PickSongsAndDownloadPlaylistsTest`.

## Owed

- Looking at the playlist page and the sheet on a device (the system picker cannot be driven from a JVM test).
- Items added later are not downloaded by themselves, and a playlist cannot be reordered.
- Two real devices with one Pi: seen only with made-up ones.
- A playlist's phone members do not show that the Pi has a copy, and a mixed playlist cannot yet play on a Pi target.
