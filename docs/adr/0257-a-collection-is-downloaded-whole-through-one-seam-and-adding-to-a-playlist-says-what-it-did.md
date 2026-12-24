---
title: A collection is downloaded whole through one seam, and adding to a playlist says what it did
kind: adr
status: accepted
updated: 2026-12-24
---

# 257. A collection is downloaded whole through one seam, and adding to a playlist says what it did

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 45](0045-a-group-asks-before-it-downloads.md) (hold to confirm), [ADR 77](0077-a-download-asks-sound-or-video-and-quality.md)
  (sound or video, asked once), [ADR 80](0080-choose-episodes-to-download-and-resume-interrupted-ones.md) (the episode sheet),
  [ADR 82](0082-every-async-operation-shows-itself.md) (the progress strip), [ADR 128](0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md)
  (Undo), [ADR 26](0026-albums-artists-and-the-youtube-music-library.md) (the album page)
- Source: Dewi, 24 Dec 2026: *"What I want is a way to create playlists in the app, and bulk download playlists offline. For
  example, use case: I want to select a few songs for playlists, etc."* The details below are Claude's call.

## Context

Playlists existed, and so did adding one item at a time. Three things were missing. The Music pages had no press-and-hold, so
several songs could not be picked at once. No playlist page had a download button, so an offline playlist meant one tap per
item; only an album page could fetch everything, with a rule of its own. Adding to a playlist said nothing, so an add that did
nothing (already there) looked the same as one that worked.

## Decision

1. **Every list of songs in Music selects the way every other list does**, through `SelectableMediaList` (wrapped once as
   `SelectableSongs`): an album's tracks, an artist's top songs, all songs, and the songs played here. A selection of only songs
   offers "🎧 Download the songs", which fetches sound.
2. **One seam downloads a collection: `CollectionDownloads.ask(title, from, …)`.** An album, a local playlist, ⭐ Starred, an
   account playlist and several playlists at once all use it. In order it reads the whole list, drops repeats, counts what is on
   the phone, on its way, missing and not downloadable (`offlineCountOf`, `:core:domain`), and asks for the missing ones only.
   The fetch itself is `EpisodeDownloads`, unchanged: one strip entry with a count and Cancel, a few at a time, started by hand.
3. **It asks once for the whole batch.** Songs, and any batch whose choice is already remembered (`DownloadChooser.settledFor`),
   are confirmed with one hold (ADR 45). Anything else opens the episode sheet (ADR 80) with the missing items ticked. Where the
   remembered place is the Pi the question says so.
4. **"Whole" is honest.** `walkPages` (`:lib:common`) reads an account playlist or the account's likes page by page through the one
   YouTube gate, going on from the pages already loaded. If a page fails, what was found is still offered, and the question says
   the rest could not be read. A page that adds nothing new while promising more counts as not whole.
5. **Every collection says how much of it is offline**: "📱 12 of 30 on this phone", "⬇️ 3 downloading", "🚫 1 can't be
   downloaded", or "📱 All 30 on this phone". While an account list has pages still to read it says "of the first 30". When
   nothing is missing the button stays, disabled, saying why. The playlists list shows the same line on every row, from one read
   of every playlist's members, and recounts only when a download starts, finishes, fails or goes, never per percent.
6. **Adding says what it did**, in the same words from every way in: "✅ Added 5 to “Road trip” · 2 already there · 🚫 1 could not
   be added", or "👌 Already in …", with **Open**, which goes to the playlist in the Library over whatever was showing.
7. **An empty playlist says how to fill it** and offers Search.
8. **A download belongs to the item, not to the playlist.** Removing an item or deleting a playlist never deletes a file.

## Consequences

- The album page follows the shared rules: it now fetches only what is missing, honours a remembered "At home", shows its
  progress on the strip instead of a toast, and shows its line at 0 too.
- Songs sent to the Pi from the episode sheet used to be sent with the sheet's video choice; they now go as sound.
- A song held as sound is no longer offered again by a selection's Download.
- Asking for Downloads or a playlist closes an open search, Ask or music page, which used to stay on top of it.
- A copy held only on the Pi is not counted as on this phone.
- Not built: downloading what is added to a playlist later, reordering a playlist, and playing one on the Pi's targets.
