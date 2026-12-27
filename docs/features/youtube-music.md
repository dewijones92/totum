---
title: YouTube Music
kind: feature
status: shipped
area: music
updated: 2026-12-26
---

# YouTube Music: a Music tab, albums, artists, radio and your library

**Stages 2 and 3, 2026-10-09** (Dewi: *"i want a nice way in the app to play/search music/albums"*).
The decisions are ADRs [24](../adr/0024-music-tab-and-search-in-every-header.md),
[25](../adr/0025-music-plays-as-sound.md), [26](../adr/0026-albums-artists-and-the-youtube-music-library.md)
and [27](../adr/0027-radio-repeat-and-shuffle-are-queue-features.md); this page is the map.

| What | Where | Notes |
|---|---|---|
| Music tab | `ui/music/MusicScreen.kt` | `SearchViewModel` in `SearchScope.MUSIC`: Songs, Albums, Artists. Idle: songs played here, then your YouTube Music recent albums, albums, playlists and artists (signed in) |
| Search everywhere | `ui/common/ShellNavigation.kt`, `ui/TabNavigation.kt` | 🔍 in every tab header; opens over the tab with the dock visible |
| Album page | `ui/music/MusicAlbumScreen.kt` | Play / Shuffle insert after what is playing as a group (and switch Repeat one off, saying so: [ADR 27](../adr/0027-radio-repeat-and-shuffle-are-queue-features.md)); Add to end; Download (sound, only what is missing, [ADR 257](../adr/0257-a-collection-is-downloaded-whole-through-one-seam-and-adding-to-a-playlist-says-what-it-did.md)); Radio; "📱 N of M on this phone"; press and hold to choose songs. Every track carries its artist (the album's when its own row has none), and `SharedMetadataRepair` fills it in on stored queue and download rows |
| Artist page | `ui/music/MusicArtistScreen.kt` | Top songs, albums, singles, fans also like; **Shuffle all songs** walks every page of the artist's song list into one shuffled group (`music/ArtistShuffle.kt`, also the All songs page's Shuffle, and a Recently entry); **Shuffle radio** and **Mix** are YouTube Music's own stations, the Shuffle one now sent with its button's `params` |
| Radio | `music/MusicRadio.kt` (station and queue), `music/RadioBatches.kt` (requests), `:core:data` `data/radio/` (dial, picker, sources) | Tops itself up when ≤3 left. How varied it is follows a remembered dial, 🏠 Familiar, 🎚️ Balanced (default) or 🎲 Adventurous: order, songs per artist, how long a heard song rests, and how much comes from YouTube Music's Discover and Deep cuts. 🎛️ Tune on the live radio's queue header changes it and offers YouTube Music's moods; the songs ahead are swapped and the playing one carries on ([ADR 256](../adr/0256-a-radio-has-a-variety-dial-and-moods-and-rests-what-was-just-heard.md)). Above Familiar, only a song's own radio opens with that song (an artist's opens with a fresh one of theirs), a station plays one version of a song, and users' uploads are left out while enough other songs remain. One `dewidebug radio` line per batch says every decision |
| Plays as sound | `queue/PictureChoices.kt` | `MediaContentKind.MUSIC`; Watch asks for the picture |
| Shared album links | `SharedLink.kt`, `MainActivity` | `list=OLAK5uy_…` opens the album; a song inside one also plays |
| Repeat, shuffle up next | `playback/AutoAdvancer.kt`, `QueueScreen` | For both pillars |
| Favourites | `music/MusicFavourites.kt`, `ui/music/FavouriteButtons.kt` | Like (song menu), Save (album page), Follow (artist page) write to the account and count only once it shows the change; "Your favourites" on the Music home: liked songs, saved albums, followed artists ([ADR 32](../adr/0032-music-favourites-live-on-the-account.md)) |
| Catalogue and library | `:lib:innertube/music` | `HttpYouTubeMusicCatalogue` (WEB_REMIX, anonymous), `HttpYouTubeMusicLibrary` (TV client, signed in) |

Limits that remain (corrected 2026-12-24: the radio has been saved over a restart since 14 October 2026): a library artist has no channel id, so its page is found by name; the follow mark (ADR 22) shows
on music rows too, where "subscribed" means the uploading channel; YouTube changes these renderers without
notice.

---

# Stage one (2026-08-11): Songs, in the search you already use

Dewi, 2026-08-11, pointing at [OuterTune](https://github.com/OuterTune/OuterTune): *"can we
implement something like outer tune in our app but using our app fundamentals — I wanna be able to
stream YouTube Music in my app"*.

**Stage one, shipped:** a Songs section in search, above the video results, playing through the
player that already exists. Album pages, artist pages, radio and a signed-in library are Stage 2
and 3 and are **not** built.

## Why it was a day and not a fortnight

YouTube Music **is** InnerTube. Same API, same `/player`, same streams — a different client context
and different browse renderers. So a song is **a YouTube video with music metadata**, and that one
sentence is the whole design:

| | Video search | Music search |
|---|---|---|
| Client | `WEB` on youtube.com | `WEB_REMIX` on music.youtube.com |
| Renderer | `videoRenderer` | `musicResponsiveListItemRenderer` |
| Knows | uploader, view count, upload date | **artist, album, exact duration** |
| Plays via | `PlayHandle.Video` | **the same** `PlayHandle.Video` |

Everything downstream is untouched: extraction, the language rules from 0.1.376, stream picking,
the queue, downloads, offline routing, speed, boost, the notification. Proven rather than assumed —
a real YouTube Music song id (`BNMKGYiJpvg`, *Feeling Gold*) resolved and streamed as **opus format
251** through the CLI with no music-specific code in the path at all.

`SearchHit.Song` is **not a fourth pillar**, for the reason the torrent case already documents: it
resolves to an ordinary video, so once playing nothing can tell. What earns it its own variant is
only what it *knows* — a row showing "Nora Simmons" where the album belongs is a worse row.

## The parsing, which is the actual work

The second column of a music row is a `•`-separated list, and **its shape depends on the request**.
Verified against the live API on 2026-08-11:

```
songs filter:  ["Nora Simmons", " • ", "I Put A Spoon On You", " • ", "2:54"]
no filter:     ["Video", " • ", "M M P F", " • ", "2.6M views", " • ", "2:58"]
```

So it is read by **shape, not position**: the duration is the segment that looks like a clock, a
leading type word is dropped, counts and years are dropped, and what remains is artist then album.
Reading `segments[0]` as the artist credited a quarter of the results to "Video".

**The songs filter earns its place.** Unfiltered, the music endpoint answers with a mixed bag —
measured: 4 videos, 3 albums, 3 artists, 3 playlists, 3 podcasts and **5 songs**. With the filter:
twenty songs, each with an artist, an album and an exact duration. The filter is opaque protobuf,
so it is pinned as a constant and verified live rather than trusted.

Rows with no `watchEndpoint` — albums, artists, playlists — are **dropped**. Returning them as
songs would put rows in the list that do nothing when tapped.

## Decisions

- **No fallback source.** yt-dlp has no music catalogue to fall back to, and a section saying it
  failed beats one quietly filled with ordinary video results.
- **Songs above videos.** A music query is answered better by YouTube Music than by video search;
  putting the better answer second makes the worse one look like the answer.
- **The artist becomes the item's author, not the whole subtitle.** The row shows "artist • album",
  but an author of "Nora Simmons • I Put A Spoon On You" would read badly in the queue, the
  notification and the lock screen.
- **Its own source id** (`search:ad-hoc-song`), so history and play state can tell a song apart
  from a video of the same thing. The item id still matches, because it is the same YouTube id.

## Honest limits

- **It is not royalty-free.** YouTube Music's catalogue is overwhelmingly licensed commercial music.
  This is the same posture the app already has for YouTube video — ToS-violating, no Play Store —
  not a new one, and worth saying plainly rather than leaving implied.
- **Premium-only tracks will not stream.** No token this app can hold opens them.
- **OuterTune was read for API shapes only.** It is GPL-3.0 and archived; Totum has no licence file.
  No code was copied and none should be.
- ~~**No sign-in, so no library or playlists**, and no album/artist pages or radio. Stage 2 and 3.~~
  Built on 2026-10-09; see the top of this page. The library turned out to need no new sign-in: the TV
  client answers it with the existing token.
- **The renderers change without notice.** That is what `LiveMusicSearchTest` is for, and it cannot
  run in CI.

## Tests

| Level | Where | What |
|---|---|---|
| unit | `lib/innertube/…/MusicSearchParserTest` | 14 cases against a **real captured response**, plus the shapes it does not contain |
| unit | `core/data/…/InnerTubeMusicSearchSourceTest` | the mapping, the subtitle, and a failure staying a failure |
| unit | `app/…/SearchStreamsPerSectionTest` | the songs section settling independently of the others |
| instrumented | `app/…/SongSearchSectionTest` | the section on screen, above videos, and tapping the right song |
| live | `lib/innertube/…/LiveMusicSearchTest` | real YouTube Music — `RUN_LIVE_MUSIC=1`, run and passing on 2026-08-11 |
| unit | `lib/innertube/…/MusicPageParserTest` | album, artist, radio and library pages against real trimmed fixtures (2026-10-09); a radio song's label (24 Dec 2026) |
| unit | `lib/innertube/…/HttpYouTubeMusicTest` | the requests: filters, the two-call album link, the radio continuation, TV-client library with the token |
| unit | `lib/innertube/…/WholeAccountListsTest` | saved albums, followed artists and playlists are read past the first page, up to 20 pages; a failed or unreadable later page keeps the others and leaves the list partial; recently played stays one page (24 Dec 2026) |
| live | `lib/innertube/…/LiveMusicCatalogueTest` | albums, an album link, an artist, a radio's second batch — 4/4 on 2026-10-09 |
| unit | `app/…/MusicRadioTest`, `MusicPlaysAsSoundTest`, `OneSongOneIdTest` | top-up, stop, no repeats offered; music routed and armed as sound; one id per song; the per-artist cap in a start, a top-up and a mix (11 Dec 2026) |
| unit | `core/data/…/radio/RadioPickerTest`, `RadioSourcesTest`, `RecentlyHeardTest` | the dial: order kept at Familiar, moved more the higher it goes, rests, never starving, caps, no artist twice in a row, the seed song first or a fresh one by the seed's artist, one version of a song, users' uploads out and back; whose turn it is and what is saved (24 Dec 2026) |
| unit | `core/data/…/radio/SongVersionsTest` | which titles are versions of one song, and which only look like it (24 Dec 2026) |
| unit | `app/…/MusicRadioVarietyTest` | two starts of one radio share few songs; three starts of an artist's radio open differently; no second version in a top-up or a re-tune; sources in turn, a failing one, no chips; re-tune, moods, restart, an old file (24 Dec 2026) |
| instrumented | `app/…/TuneTheRadioTest`, `PlacementChoiceTest` | the 🎛️ Tune sheet and the dial in the start question, with pictures |
| unit | `core/data/…/radio/RadioMixTest` | the cap helper: three kept in order, the seed artist exempt, case and spaces ignored, no artist never capped, the seed artist found |
| unit | `app/…/SearchViewModelTest` | the Music scope asks only music; global search never asks for albums or artists |
| unit | `app/…/MusicFavouritesTest` | each write read back until the account shows it (a lagging read still counts), refusals, signed out, no playlist; a partly read list confirms no removal and never shrinks the shelf (24 Dec 2026) |
| unit | `lib/innertube/…/HttpYouTubeActionsTest`, `HttpYouTubeMusicTest` | album save/remove requests; the liked count from the header, not a song titled "12 songs" |
| unit | `lib/innertube/…/VideoTileParserTest` | a song tile whose title comes in `runs` is kept: Liked songs (`VLLM`) sends them that way, and the page showed none (report `20261014T175145`) |
| instrumented | `app/…/MusicFavouritesScreensTest` | Save, Remove asking first, a refused save never showing Saved, Follow, the favourites section, Like from a song's menu |
| unit | `app/…/AutoAdvancerTest`, `ShuffleUpNextTest`, `core/domain/…/OfflineCountTest` | repeat one / queue, shuffle, offline counts |
| unit | `app/…/music/WalkAllSongsTest`, `SeeAllTest`, `innertube/…/MusicNextFieldsTest`, `MusicPageParserTest` | every song once across pages, a failed or repeating page ends the walk, the All songs Shuffle takes every page, station `params` parsed and sent |

`songs-search.json` is a real response trimmed to four rows with every field the parser reads left
exactly as YouTube sent it. A hand-written fixture would only prove the parser agrees with my idea
of the shape, which is the very thing that is wrong when this breaks.

## Recently and track hearts (2026-10-14)

A **Recently** row (Music home and Library) holds the last 8 actions: shuffle all, album played or shuffled,
radio; tapping replays it, and the newest two lead the app icon's shortcuts ([ADR 36](../adr/0036-recent-actions-come-back.md)).
Album pages show a heart on every track row (`TrackLikeHeart`), reading each song's like as it scrolls in.

## Richer song rows and Details (2026-10-14)

Dewi: *"songs to have their date and artist, date published … general metadata"*, both rows and a details view.
Every row now goes through `rowFacts`; a song shows 🎤 artist, 💿 album · year, 👁️ plays and 📅 date when known.
The year comes from the album, looked up once by `AlbumYears` (two at a time, saved in `files/album-years.txt`).
Every item's menu has an ℹ️ **Details** section listing everything known (`itemDetails`). Tests:
`SongFactsAndDetailsTest`.

## Several artists (2026-10-28)

Report 20261025T071549 (0.1.725): *"go to artist doesn't work well when there's multiple artists it should like give
me a choice"*. The parsers keep every artist link a song or album credits (`ArtistLink`, from each run's own `UC…`
page), not just the first. Go to artist on an album tile, the album page's artist line, or a song whose credit names
several (", ", " & ", " and ", " x ", "feat.") opens **Which artist?**, a page listing each one; one artist opens its
page as before. A queued or playing song stores one artist, so its credits are asked of YouTube Music when tapped
(the song's radio, whose first entry is the song with its full byline), shown on the strip as "Finding the artists
of …" and logged `nav artists of <id> …`. Only a song of YouTube is asked about; any other goes to the page of its
artist as it is written. Tests: `MusicPageParserTest` (two-artist byline, derived from the real radio fixture),
`ArtistCreditsTest`.

## 🔭 Discover (2026-11-13)

Dewi: Radio and Mix play the same sort of thing, so make "another mode that is a bit more varied and daring" and
put it beside them. [ADR 167](../adr/0167-discover-a-bolder-radio-that-walks-the-related-artist-graph.md).

- **Where**: "🔭 Discover from this" in the song menu (and so the player's), 🔭 Discover on the album page and
  beside Mix on the artist page, in the tile menus of album, artist, all-songs and radio pins (a Discover tile
  restarts it), and "🔭 Discover from these" in the multi-select bar.
- **What it does**: a station inside `MusicRadio` ("🔭 Discover from <seed>" queue group, endless, songs marked
  "🔭 Discover"). Each song comes from an artist one hop, then one or two, from the seed on YouTube Music's
  similar-artists lists; a random one of that artist's top five. It skips artists played or liked recently (play
  history, music listens in 14 days, stars, Recently), never plays an artist twice in a row, prefers artists you do
  not follow, and re-centres on the last artist when the range runs dry.
- **Gentle on YouTube**: two artist pages a top-up, one seed page, none twice, cached, in the gate's background lane.
- **Seen**: the progress strip ("🧭 Finding music near …") and "📭 Couldn't find anything new near …".
- **Code**: `DiscoverWalk`, `DiscoverTaste` (`:core:data` `data/discover`), `Discover`, `ArtistPages`,
  `DiscoverTasteSource`, and `MusicRadio.startDiscover` (`:app` `music/`); `Pin.Discover`.
- **Tests**: `DiscoverWalkTest` (15, the walk on a fake related-artist graph), `MusicDiscoverTest`,
  `DiscoverTasteSourceTest`, `PinMenuTest`, `PinsTest`; `DiscoverButtonTest` (instrumented: the button beside
  Radio on the song menu, the artist page and the album page).

### Discover, 2026-11-27 ([ADR 167](../adr/0167-discover-a-bolder-radio-that-walks-the-related-artist-graph.md), amended)

Heard neighbours are read as a way through to hop two (three pages at most, no song offered from them); a seed that lists
nobody tries the other artists credited on the song, then the song's own radio; a dry step says why in the 📭 toast.
Tests: `DiscoverWalkTest`, `MusicDiscoverTest`.

## Only the live radio is called endless (2026-11-27)

Report 20261124T202834: a leftover Christmas radio block played "♾️ Endless radio · Mitchell Boublé" after Discover
ended, though `MusicRadio` has one live station and pauses top-ups otherwise. The group header and the player/notification
artist line say "♾️ Endless radio" only for `MusicRadio.liveGroupId`; any other radio block reads "📻 Radio · not topping
up" (a Discover block "🔭 Discover · not topping up"). The state block has `radio.live = <group> topping up=… ahead=N`.
Tests: `EndlessLabelTest`. What to do with an old block's remainder is Dewi's call ([todo](../todos/batch-c-playback-and-queue-fixes.md)).
