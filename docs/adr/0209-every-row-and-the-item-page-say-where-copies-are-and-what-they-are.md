---
title: Every row and the item page say where copies are, what they are and where the sound plays from
kind: adr
status: accepted
updated: 2026-12-28
---

# 209. Every row and the item page say where copies are, what they are and where the sound plays from

- Status: Accepted
- Date: 2026-12-04
- Amended: 2026-12-24 by [ADR 278](0278-everything-you-can-play-says-where-it-is-kept.md): `itemCopies` became `keptWhere`, which also answers when there is no copy;
  `CopyLines` became `KeptLines`. The words for a copy are unchanged.
- Amended: 2026-12-26 by [ADR 292](0292-the-copy-in-your-hand-comes-first-and-says-so.md): the copy on this device says "On this phone", comes first and stands
  out; the Pi's says "Also" or "Only".

## Context

Report #278, design approved 2026-12-04. A row said "downloaded" without saying where (phone or Pi) or what (sound or
video, and at what quality), the Pi's finished copy hid behind a bare "✅ On Phone and Pi", and the player never said
whether it was playing the phone's file, the Pi's file or a stream. Removing or re-fetching a copy was reachable only
from a long-press menu.

## Decision

- **One facts seam.** `itemCopies` (`ui/player/ItemFact.kt`) turns the phone's `DownloadState` and the Pi's `HomeJob` into
  `ItemFact.Copy` values (place, sound or video, height, bytes), and `rowText` / `what` / `placeLabel` are the only
  places the words are made: `📱 Video · 720p · 412 MB`, `🏠 On the Pi · Video · 1.8 GB`. The row status
  (`MediaItemStatus`, through `CopyLines`) and the About card (`itemFacts`) both read it, so every list shows the same
  facts (ADRs 65, 108). A fact that is not known (a copy made before this change has no height, a Pi job reports no size)
  is left out, never guessed. A sound copy never carries a height.
- **The height is measured once, where a copy lands.** `DefaultDownloadManager` runs one shared `VideoHeightProbe`
  (`:core:cast`, ffprobe on the first video stream) when it records `Downloaded` for a video copy, for every route (yt-dlp,
  signed-in, HTTP, torrent, a Pi copy fetched to the phone). It is stored in `DownloadState.Downloaded.height`: on the
  phone in a new nullable `downloads.videoHeight` column (Room 29 to 30, `ALTER TABLE … ADD COLUMN`, `RollBack.kt`
  updated), on the Pi in its JSON store, and sent as the optional `HomeJob.height`. A probe that fails or finds nothing
  leaves the height null and the download lands anyway (logged `dewidebug … height probe failed`). Since 2026-12-28 it is the
  shorter side, so an upright 1080 × 1920 video says 1080p ([ADR 313](0313-what-stays-on-this-device-is-capped-at-what-it-decodes-and-the-pi-keeps-the-best.md)).
  `DownloadNotes` was rejected: it holds only the height ceiling that was asked for, not the one the file has, and it is
  internal to the manager, so the Pi's job could not be built from it.
- **Deploy order: any.** `HomeJob.height` is `Int? = null`; `AskJson` ignores unknown keys and omits nulls, so a new Pi's
  field is ignored by an old phone and an old Pi's job reads as no height on a new phone, which then says nothing about
  quality (`HomeJobHeightTest` pins both directions). The Room column is the phone's own.
- **A Pi transfer stays visible beside a phone copy.** `MediaItemStatus` used to return early when the phone had a copy and
  the Pi's job was not DONE, hiding a running or failed Pi job. `homeTransferShown` replaces that rule: the job's own
  state shows unless it is DONE (then the copy line says it) or the phone is itself downloading (one progress at a time).
- **Where the sound plays from.** `routeNow` stays the one place a route is decided. `PlayRoute.playedFrom()` maps it to
  `PlayedFrom` (PHONE for any file, PI for the stream of a finished Pi copy, STREAM for the rest, none for External and
  Refused); `PlayRoute.AudioStream` gained `fromHome`, set only where `routeNow` takes the Pi's copy. `PlaybackQueue.route`
  publishes the result for the item it just started (`playedFrom`) and logs it; the player's title block shows
  `📱 Playing from this phone's copy`, `🏠 Playing from the Pi` or `🌐 Streaming`.
- **Item-page actions reuse the existing seams.** The About card offers 🗑️ remove for each copy that exists and
  🔁 download again: a phone removal goes through `ItemActions.deleteDownload` (`LockingDownloadManager`, ADR 75), or
  `HomeDownloads.deleteOnPhoneOnly` when the Pi also holds one; a Pi removal is `HomeDownloads.cancel`; downloading is
  `ItemActions.chooseDownload(…, askAnyway = true)` (`DownloadChooser`, ADR 77). `copyOffers` decides which are offered
  and which words they use.

## Amended 2026-12-04: a copy's size is said once, inside its copy line

The Library's Downloads row added its own `💾 9.4 MB` line (from `LibraryViewModel.Entry.sizeBytes`) under the copy line
that already said `📱 Sound · 9.4 MB`, so the same size showed twice. Dewi approved dropping the separate fact: the copy
line is the one place a copy's size is written, because it also says what kind of copy it is. The `💾` line and
`FactEmoji.ON_DISK` are gone. Every other list already showed the size only through `CopyLines`, so every list now reads
the same.

- One copy: the size once, inside the copy line. Two copies (phone and Pi): each line keeps its own size; there was never
  a summed total (the old `💾` line was the phone file's size only), so nothing is lost.
- A size that is not known is left out of the copy line, as before (`📱 Sound`, no placeholder); the `💾` line used to
  say `0 B` for a file that could not be measured, which was noise. No copy: no copy line, unchanged.
- The Library's storage summary (`💾 Using 5 MB`) is a total for the whole list, not a row fact, and stays.
- Tests: `AFinishedDownloadSaysItsSizeOnceTest` (instrumented, the Library's Downloads list: the copy line says the size
  once and no `💾 <size>` line exists; seen red against the old row at the `💾 5 MB` assertion), and `ItemCopiesTest`
  (unknown size, each copy's own size, no copy).

## Amended 2026-12-04 (Batch C review): the Library row keeps the height, the item page shows a copy in flight

- **The Library's Downloads row dropped the height.** `RoomDownloadStore.toDownloaded` and `JsonDownloadStore` did not
  carry the stored `videoHeight` into the `DownloadedMedia` rows the Library lists, so a finished video said
  `📱 Video` with no `· 720p` there while every other list said it. `DownloadedMedia.height` now carries it and
  `LibraryScreen` passes it to `itemCopies`. Seen red at `AFinishedCopyListedForTheLibraryKnowsItsHeightTest`
  (`expected:<720> but was:<null>`).
- **The item page showed nothing for a download that had not finished.** `ItemFact.Downloading` is built from a running or
  paused `DownloadState.Downloading` and is described through the same `transferText` line the Downloads page and the
  shade use (one seam, ADR 212), so a paused row says why. A finished copy still shows the copy line, not this one.
- **Download again at another height replaces the held copy explicitly.** `DownloadChooser.Ask.replacing` goes through
  `DownloadManager.replace`, which `LockingDownloadManager` guards with the same lock refusal as a delete (ADR 75). The
  implicit `download` still dedupes against a copy already held, unchanged.
- Tests: `ItemFactsTest` (+2), `DownloadAgainAtAnotherHeightTest`, `AFinishedCopyListedForTheLibraryKnowsItsHeightTest`.

## Consequences

- At Dewi's scale (509 to 779 downloads) a row costs one `File.length()` on the IO dispatcher, only for rows that are
  composed, and ffprobe runs once per finished video download, never per row.
- Tests: `ItemCopiesTest`, `ItemFactsTest`, `CopyOffersTest`, `PlayedFromWordsTest` (`:app`); `PlayRouteTest`
  (`:core:domain`); `ADownloadedVideoRemembersItsHeightTest`, `HomeJobHeightTest`, `JsonDownloadStoreTest`
  (`:core:data`); `VideoHeightProbeTest` (`:core:cast`); `HomeJobCopyHeightTest` (`:cli`);
  `RoomDownloadStoreTest.aVideoCopyKeepsItsHeightAndASoundCopyNeverHasOne` (`:core:database`, instrumented; not run on the
  signed-in emulator, hard stop 1).
- Not covered: a cast or Pi-target play is routed by the phone but plays on the target; the title block says what the
  phone decided, not where the target pulls from.
