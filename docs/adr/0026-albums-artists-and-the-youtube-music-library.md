---
title: Albums, artists and your library come from YouTube Music; Play inserts after what is playing
kind: adr
status: accepted
updated: 2026-12-24
---

# 26. Albums, artists and your library come from YouTube Music; Play inserts after what is playing

- Status: Accepted
- Date: 2026-10-09

## Context

Probed live on 2026-10-09 before building:

- The anonymous `WEB_REMIX` client answers album and artist search (pinned filters beside the songs one),
  album pages (`MPREb_…` browse ids, which also name the album's `OLAK5uy_…` playlist), artist pages
  (top songs, albums, singles, similar artists, Mix and Shuffle seeds) and radio (`next` with
  `RDAMVM<id>` / `RDAMPL<playlist>` seeds and a continuation).
- `WEB_REMIX` with a bearer token answers **HTTP 400**, as `InnerTubeClient` already recorded. But the
  TV client, signed in, answers the YouTube Music library tabs: `FEmusic_last_played`,
  `FEmusic_liked_playlists` (with Liked Music as `VLLM`), `FEmusic_liked_albums` and
  `FEmusic_library_corpus_artists`, as the same TV tiles the app already parses.
- Library artist tiles carry **no channel id**, only a radio seed.

Asked what Play on an album should do to the queue, Dewi chose **insert after current**.

## Decision

- `:lib:innertube/music`: `YouTubeMusicCatalogue` (anonymous) and `YouTubeMusicLibrary` (TV client,
  signed in), parsed by shape against real trimmed fixtures; the library fixtures have the account's
  titles swapped for public catalogue ones, because the repository is public.
- Play and Shuffle use the queue's `playAll` with a `QueueGroup` titled after the album, which inserts
  after the current item and starts; Add to end is a grouped `enqueueAll`; Download fetches every track
  as audio, and the page counts how many are on the phone (`offlineCount`).
- A library artist's page is found by an exact-name artist search; if none matches, its mix plays.
- A shared link naming an album playlist opens the album page; a song shared from inside an album also
  plays, as before.
- The Music tab's home is the YouTube Music library (recent, albums, playlists, artists) and songs played
  here (play history, kind MUSIC). No recommendation feed, matching the Videos tab's dopamine fast
  ([ADR 19](0019-videos-hidden-until-asked.md)).

## Consequences

- The renderers change without notice; `LiveMusicCatalogueTest` (`RUN_LIVE_MUSIC=1`) is the canary and
  cannot run in CI.
- Premium-only tracks will not play, as before.

## Amended 2026-11-28: when a shuffled album ends, the queue carries on in queue order

Dewi asked whether an album shuffle had ever played other albums. Checked end to end (`MusicAlbumViewModel.shuffle`,
`PlaybackQueue.playAll`, `AutoAdvancer`, `step`/`peekNext`, gapless arming, Explore, radio and Discover top-ups):

- **While the album has songs left, only its own songs play.** `playAll` puts the whole shuffled run in as one contiguous
  block after the place, and the advance, gapless arming and the notification's Next line all walk the queue entry by
  entry. The only thing that can step outside the run is Explore, which is off by default and was off in Dewi's state
  dump. Pinned by `ShufflingAnAlbumKeepsItsRunTogetherTest`.
- **When the album ends, the queue continues with the next music in queue order** (talk is passed over, [ADR 64](0064-auto-play-stays-in-music-or-talk.md)),
  whichever group it belongs to: an older radio block, an artist's "All songs" shuffle, another album. It never starts
  Explore, Discover or a radio of its own; a radio tops up only its own group, and only while it is the playing group.
  **Decision (Dewi, 2026-11-28): carry on as today.** No stop at the album's end, no album-only shuffle mode, no new
  setting. The same rule applies to every run, so a run started while another is playing sits inside it and the rest of
  the earlier run waits behind it (Dewi's queue had a Rodrigo album split around a 3,618-song Chopin shuffle this way).
- **An album already queued and shuffled again** is moved, not duplicated: its copies are taken out of their old slots
  and the whole album goes in as one new run after the place. The "already queued" log line says "kept as the queue's
  own rule has it", which means moved.
- A run that re-adds the entry the place is anchored on used to lose the place and land at the head of the queue; fixed
  in [ADR 56](0056-player-tabs-and-explore-mode.md)'s 2026-11-28 amendment. The same fault sent a video played twice in a
  row to the head (report 20261128T071845), and a refused advance from a peek lost the place; both are covered by the
  second amendment there, and every play now logs where it landed and why.

## Amended 2026-12-24: an account list is read to its end

The saved albums, followed artists and playlists of the account were whatever fitted on YouTube's first page, so an album
further down looked unsaved. `EveryPage` (`:lib:innertube`, `browse`) is now the one page walk for an account list: the
subscriptions reader moved onto it, and the music library's albums, artists and playlists and the account's own playlists use
it too. One page at a time, through the one YouTube gate.

- **At most 20 pages** (40 for subscriptions, as before). Being cut short is a warning in the log with how many it holds.
- A later page that fails keeps the ones that worked, with a warning.
- **A partly read list proves only what is in it.** `complete` travels with the list (`LibraryResult.Success`,
  `PlaylistsResult.Success`). An album or artist missing from a partial one is "unknown", so a removal is read again and ends
  as not confirmed (ADR 32), never as done. A partial read also never shrinks a shelf that held more, except for the item
  just removed.
- **A later page that gives nothing at all counts as partial**, with a warning, because it may be a shape the parser cannot
  read. Not for subscriptions, where an empty last page stays a normal end as before: their second page is known to parse,
  and a list wrongly called partial would make the subscriptions export fail.
- **Only a "next page" token is followed** for these lists, never a "reload" one: a TV page carries reload tokens for the tabs
  beside it, and following one would bring another tab's items in.
- **Recently played stays one page**, on purpose: it is a "lately" row, and reading years of it on each visit buys nothing.
- Not checked against a real account with more than a page: the continuation's shape is the one the subscriptions list
  answers with, and the `music` and `playlists` log lines (`FEmusic_liked_albums page 2 gave …`) will show it.
