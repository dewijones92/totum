---
title: Shuffle all walks every page of a source into one queue group
kind: adr
status: accepted
updated: 2026-12-03
---

# 30. Shuffle all walks every page of a source into one queue group

- Status: Accepted
- Date: 2026-10-12

## Context

Dewi, 2026-10-12: *"I want the ability to shuffle ALL videos of a channel"*. Asked, he chose: ask about
Shorts each time; do not skip watched items; no cap however large the channel; the result as its own
thing in the queue; and the same on groups. A channel page only ever loaded one InnerTube page at a
time as you scrolled, and nothing could fetch the lot.

## Decision

- One seam for both pillars: `WholeSource` (`:core:data`) walks a list of sources to the end through a
  `SourcePages` port, concurrently per source but at most four requests at once, three attempts per
  page one and two seconds apart, stopping on a repeated continuation or a runaway 2,000 pages, and
  says which parts it could not finish. A walk ending on an empty page is logged as such, not as
  complete, because an unparsed reply looks the same.
- `AppSourcePages` is the only place that knows pillars: a channel pages InnerTube's uploads (and
  Shorts when asked); a channel known only by its handle is resolved to its id once through yt-dlp
  and then paged the same way (yt-dlp alone stops at 20); a podcast gives its stored episodes, or a
  preview of its feed, which is whatever the RSS feed still lists.
- `ShuffleAll` shuffles everything gathered and inserts it as one `QueueGroup` (`shuffle:<source>`), like
  album shuffle, so it can be collapsed, skipped or removed in one go. Where it lands (now, after this
  one or at the end) is the person's pick since ADR 203; the original behaviour, still the "now" choice,
  was to insert it after what is playing and start the first shuffled item at once (`playAll`).
  Members-only videos are left out (they cannot play) and counted in the log.
- 🔀 in the header of the channel page and the podcast page; a **Shuffle all** row under the feed
  chips when a group is selected. The Shorts question is asked whenever a channel is involved (since
  2026-12-02 as a 🎬 Include Shorts tick inside the one Where dialog, see the amendment below); a
  podcast-only shuffle has no Shorts question. The load runs in the app scope, so leaving the page does
  not cancel it, and the button shows the running count.

## Consequences

- Playback starts once every page has loaded (a large channel can take tens of seconds; the count
  shows progress), not at the first page. A uniform shuffle needs the whole list.
- A huge channel goes into the queue in full, as Dewi asked; the queue's own group collapse is what
  keeps it manageable. Reports list a window of 250 titles around the playing item, with the counts
  still exact, so a 3,000-item queue does not make a report megabytes long.
- Queue auto-download treats a shuffle like any other queued item and downloads all of it (on
  Wi-Fi only, if that setting is on). Dewi chose this on 2026-10-13 over keeping only the next ~20
  or never downloading shuffle groups.
- Logged under `[shuffle]`: sources, pages, items, unfinished parts, members-only left out, time taken.

## Amended 2026-10-14: an artist's songs

Dewi, 2026-10-14: *"the shuffle button on the artist page … shuffle all songs of the artist or?"*. It was
YouTube Music's Shuffle station (an endless radio: 9 of 49 songs by Erik Satie, because the button's `params`
were dropped). The artist page now has both: **Shuffle all songs** walks every page of the artist's All songs
listing (`walkAllSongs` in `music/ArtistShuffle.kt`: every song once, ending at the last page, a failed page,
or a page that adds nothing new) into one shuffled `artist-all:` group, recorded in Recently as
`Pin.ArtistSongs`; the All songs page's Shuffle uses the same walk (it had shuffled only the pages on
screen). **Shuffle radio** sends the button's `params` (`RadioSeed.params`). Live on the emulator: Erik Satie,
149 songs over 2 pages in 1.0 s; the station request carried `params=wAEB8gECGAE%3D`.

## Amended 2026-10-14: a 🔀 on every group

Dewi, 2026-10-14: *"I want a shuffle icon on each group please - that shuffles and plays"*, for both kinds of
group. Every group chip on the Videos tab now has its own 🔀 beside it, the same `ShuffleAllAction` (compact)
as a channel page, so a group no longer has to be selected first; the wide **Shuffle all** under a selected
group stays. Queue groups get theirs in ADR 40.


## Amended 2026-10-22: the item playing joins the group it was asked for with

When a "play all" with a group (shuffle all, an album, an artist's songs, a playlist) includes the item already
playing, that item moves into the new group instead of staying in its old one and appearing twice. Found as
"Shuffle all on an artist duplicates the song playing" (93ac61c6, `QueueGroupPlaybackTest` seen red first). It
applies to every grouped play-all, deliberately: the playing item is part of what was just asked for.

### Amendment (2026-10-22): an artist's "All songs" is more than YouTube Music's top songs

Report 0.1.677: shuffling all of Chopin queued 150, and Lud Zeppole, Roussell and Kasimira stopped at 149, 145 and 129.
The walk was right: the artist's "See all" songs list is YouTube Music's **"Top songs"** playlist, which YouTube
ends at 150 (page 1: 100 songs and a continuation; page 2: 50 and none; header "Top songs · 150 songs"; probed
2026-10-22). So "All songs" now also walks the artist's discography: every album and single from the artist page's
see-all lists (or the page's own rows when there is no see-all), each album's tracks, one song once by video id
(`walkDiscography`, `WalkDiscographyTest`). The log gives each stage: top songs, songs from N releases, failures, the
total. The artist's id travels with the target and the pin (`Pin.ArtistSongs.artistId`); a pin saved before this has
none, so it says "top songs only" and plays them. Every request goes through the polite YouTube gate.

### Amendment (2026-12-03): the Shorts question is a tick in the Where dialog, and it is remembered

The separate "Include Shorts?" dialog described above is gone. Since [ADR 203](0203-every-bulk-play-asks-where-it-goes-now-after-this-one-or-the-end.md)
a shuffle of a source with a channel in it is one dialog: ▶️ Now, ⏭️ After this one or ➕ End of queue, with a
🎬 Include Shorts tick inside it (shown only when the source has Shorts). The tick is remembered from 2026-12-03
(`AppPreferences.shuffleIncludeShorts`, in the settings backup), where the old dialog and the first version of the
tick always started unticked.

### Amendment (2026-10-23): an artist's shuffle plays at once and is kept

The discography walk made Chopin take 116 s before anything played (report 0.1.694). The top songs now play as soon
as they arrive and the albums are shuffled in behind them; the full list is kept for a week; progress shows in the
strip on every tab. See [ADR 82](0082-every-async-operation-shows-itself.md).
