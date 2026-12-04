---
title: Every shown or queued video gets a length from one back-fill that reuses the Long ones look-up
kind: adr
status: accepted
updated: 2026-12-04
---

# 211. Every shown or queued video gets a length from one back-fill that reuses the Long ones look-up

- Status: Accepted
- Date: 2026-12-04

## Context

Dewi, report 20261203T105346 (0.1.1026): *"why no video length?? fix inconsistencies throughout the app please"*, with a
screenshot of New uploads in which a subscribed channel's upload from 13 hours earlier had no length badge while the two rows
beside it said 26:30 and 14:57.

Checked against the code and his 3 Dec state dump (read for shape only, never committed):

- **The screenshot's list is the InnerTube subscriptions feed, not RSS.** `VideoTileParser.durationSeconds()` returned at the
  first overlay that carried any text, so a tile whose first overlay was a badge ("NEW", "Live") instead of a clock gave no
  length, although a later overlay carried it.
- **RSS rows never have a length.** A channel's RSS has no duration (ADR 185): `ChannelFeedParser` and
  `ChannelLatestEntities` build every row with `duration = null`. 295 of his channel-source queue rows lacked one.
- **Of his queue rows, 196 STANDARD videos and 241 Shorts lacked a length**, and a Short's tile never carries one
  (`LockupParser.toShort`).
- **The player learns the length of whatever plays and nothing stored it.** `MediaItem.withStreamFrom` carried a resolved
  length into the item being played, but the queue row, the library copy and the download record kept `null`.
- ADR 185 already built the cheap source: `VideoLengths` (a file of lengths kept for good), `VideoResolver.knownLength` (the
  lookup store, free) and `VideoResolver.lengthCheck` (the anonymous `player` call, 93 to 195 KB, no `n` solving). It was only
  used by 🧘 Long ones.

His scale: about 6,100 queue rows, 1,628 subscriptions, 509 downloads. A back-fill that walks everything is wrong; one that
fills what is on screen, what plays next and what is downloading is right.

## Decision

**One rule, one back-fill, one repairer, one row.**

- **The rule** (`LengthWanted.kt`, `:core:domain`, pure): `MediaItem.wantsALength` is true for an item with no length, not a
  live stream, whose own link is its own YouTube watch URL (`lengthWatchUrl`). A podcast episode, a torrent, a Jellyfin file
  and a phone file never ask YouTube. `withLength` fills a silence and never overwrites a length the item already had.
- **The back-fill** (`LengthBackfill`, `app/.../durations/`): a row that wants a length reports itself when it is composed
  (`rowShown`) and withdraws when it leaves (`rowGone`). Reports are held 400 ms so a fling asks about where it lands, then
  taken newest first, **four at a time**, every ask inside `PoliteGate.background()` (the gate's background lane, at most half
  its slots, ADR 51, so the 4-in-flight rule and the back-off are the existing ones). **At most 60 asks per 10 minutes on
  Wi-Fi and 10 on mobile data**; the rest wait for the next window and one line says so. Order of sources, cheapest first:
  the kept lengths (`VideoLengths.cached`), the lookup store (`VideoResolver.knownLength`, free), then
  `VideoLengths.lookUp`, which is ADR 185's set-aside windows (live 60 min, no length 6 h, unknown 15 min) and its
  keep-for-good file. A length is therefore fetched once, ever. Two callers asking about one video at once (a row on screen
  and the repairer, which both cover the queue's near window) share one ask: `find` keeps one in-flight answer per id, and a
  second caller waits for it instead of asking again (seen red: `expected:<[vid00000001]> but was:<[vid00000001,
  vid00000001]>`).
- **Write-back goes through the existing path.** A learned length is written with `PlaybackQueue.adoptFacts` (fills only
  silence) and `DownloadManager.learnFacts`, the same pair the metadata repair uses, so the queue row, the library copy and the
  download record all carry it.
- **The player writes back too** (`LengthsFromPlayback`): when the player reports a length for a queued, non-live item with
  none, it is kept and written back through the same `learn`, with no ask to YouTube.
- **One repairer, not two** (the 2026-12-04 course correction). `SharedMetadataRepair` (ADR 171) gains a further need,
  `Need.LENGTH` (after ADR 192's VIEWS), for the rows it already watches: the queue's near window (five behind to thirty ahead of the playhead) and
  the records that are **downloading now**. It asks `LengthBackfill.lengthOf`, so it shares the kept file, the gate and the
  counters; its batching (20 rows, a second apart), retry gaps and one `pass:` summary line are unchanged. The repairer's asks
  are counted in the window but not capped by it: they are bounded by the near window (at most 36 rows) plus the downloads
  running, each asked once and then kept, so at most about 40 asks of 93 to 195 KB for a whole queue of 5,857. Rows on screen are
  the back-fill's, rows about to play or being fetched are the repairer's, and the two meet in `LengthBackfill`.
- **One row treatment.** `MediaItemRow` and Carry on draw the length through `rowFace()`, which is the item's own face plus the
  back-filled length unless a spoiler shield hides it (`durationLabel(face)` is unchanged). The item's Details section shows it
  too. A row with no length draws no badge (it never drew a placeholder); a **live** row keeps its 🔴 LIVE badge. The back-fill
  state is a single `StateFlow<Map>` read per row through `distinctUntilChanged`, so a fill recomposes only its own row (ADR 61).
- **The parser fix.** `VideoTileParser.durationSeconds()` takes the first overlay that reads as a clock and is above zero, not
  the first with any text.

### Compact thumbnails (amended 2026-12-04)

Dewi said yes to the chip on the compact thumbnails. There is still ONE chip (`DurationChip` inside `MediaThumbnail`) and ONE
length read:

- `MediaItem.lengthChipLabel(face)` (`KnownLengths.kt`) is the label every item thumbnail passes to `MediaThumbnail`
  (`MediaItemRow`, Carry on, the Downloads card header, Up next, pinned item cards): the face's length (so the spoiler shield
  hides it, ADR 141) from `rowFace()` (the per-row `distinctUntilChanged` read of the back-fill), none for a live item.
- `PlaybackState.lengthChipLabel()` is the same rule for the mini player and `TargetNowPlayingBar`'s device-reported length: the
  player's own length, else the back-fill's learned one (`learnedLength(id)`, the same read `shownLength` uses), none when
  shielded or live. It asks nothing of YouTube.
- `LengthChipStyle` on `MediaThumbnail`: `Regular` (rows, Carry on, pins, unchanged), `Compact` (9sp text, 2dp inset; Downloads
  card header 64x36, Up next 80x45) and `CompactAtTopStart` (mini player and target bar artwork, 48x48). The text never wraps
  onto a second line (a clock, preflight's declared `maxLines = 1`), so a smaller type is how it fits.
- Where the chip sits: bottom-end everywhere except the 48 dp now-playing artwork, whose bottom-end corner holds the
  pillar/equaliser badge, so its chip is at top-start (bottom-start was tried first on the emulator: the 38 dp chip ran under the
  equaliser bars and read "14:4 8"). That is a deliberate inconsistency of position, recorded here and put to Dewi as a question.
- Surfaces looked at and left without a chip: playlist rows and playlist headers (a list, not a video), podcast show hits,
  music artist and album headers, the full player's podcast artwork (the player has its own seek bar), channel and source
  artwork. Pinned cards for an album, artist, playlist, radio or discover are not videos either; a pinned item card gets the chip.
- Tests: `CompactThumbnailLengthTest` (instrumented): the chip text on the Downloads card header, Up next, the mini player, the
  target bar and a pinned card; a back-fill-learned length on the card and on Up next; shielded (and live, for the mini
  player) hide it.

### ADR 108 sweep: which `MediaItem` builders fill the length

| Builder | Fills the length? | Outcome |
|---|---|---|
| InnerTube tiles (`VideoTileParser`) and lockups (`LockupParser.toVideo`) via `FeedVideoMapping` | yes, from the clock overlay | parser fixed; a tile with no clock falls to the back-fill |
| Shorts tiles (`LockupParser.toShort`) | no, the tile carries none | back-fill (a Short in a list or the queue) |
| Search hits (`SearchResultsParser`, `HttpYouTubeSearch`) | yes, `lengthText` | unchanged |
| Music (`MusicMapping`, `MusicPageParser`, `MusicRows`) | yes | unchanged |
| Channel RSS (`ChannelFeedParser`), the latest-upload table (`ChannelLatestEntities`) | no, RSS has no duration | back-fill |
| Podcast episodes (`DefaultPodcastRepository`) | yes, `itunes:duration` | formats pinned by test (below) |
| `VideoResolver` (three builders) | yes, from the player or metadata | unchanged |
| Room feed cache, playlist rows, backup (`RoomFeedCache`, `PlaylistItemColumns`, `BackupItems`) | carry what they were given | unchanged |
| Phone media, Jellyfin, `FakeChannelRepository`, `FakePodcastRepository` | yes, runtime or file | unchanged |
| Shared-link placeholder (`SharedLink.placeholderFor`) | no, by design: it is an id and a URL | back-fill once the title is repaired (a placeholder title is skipped) |
| Radio seed (`PinTileActions.playSeed`) | no | the player writes it back when it plays |
| Torrents (`TorrentPlayables`), the APK check (`ApkCheck`) | no | not YouTube; out of scope, listed |

`itunes:duration` is read as seconds, `MM:SS`, `HH:MM:SS`, a decimal and a padded number, and `0`, empty and prose are none
(`RssParserTest`, which found no parsing gap, so the parser is unchanged).

### Logging

`dewidebug durations:` lines name the id, the second count and the source (the kept lengths, an earlier look-up, YouTube, the
player). One periodic summary per drain (also in `Vitals "durations.summary"`) says how many of the rows shown since launch are still
unknown (a filled row leaves the back-fill's care but still counts), how many were filled by each source, how many asks went to YouTube this run and in the window against its cap, how many rows
wait, and how many answers were held back (live, no length, or an earlier failure). Hitting the cap logs once per window.
A failure logs the id and the exception; a failed write-back logs that the length was learned but not stored.

## Consequences

- At Dewi's scale the cost is bounded: a screenful is at most a few asks (most rows are answered by the kept file), the
  window caps the rest, and nothing walks 6,100 rows. A row he scrolls past is withdrawn before it is asked. His 241 Shorts
  and 196 standard rows fill as he meets them, not at launch.
- Each look-up is the 93 to 195 KB `player` call: 60 asks in a window is 6 to 12 MB on Wi-Fi, 10 on mobile data is 1 to 2 MB.
- A video the look-up says is live or has no length is held back (an hour, six hours); its row keeps showing no badge, and the
  log says why.
- Compact thumbnails carry the chip too (amended 2026-12-04, Dewi: yes): see "Compact thumbnails" below.
- Tests: `LengthWantedTest` (`:core:domain`), `LengthBackfillTest`, `LengthsFromPlaybackTest`, `VideoLengthsTest` and
  `SharedMetadataRepairLengthTest` (`:app`), `VideoTileParserTest` (`:lib:innertube`), `RssParserTest` (`:core:data`).

## Evidence (emulator `totum-api35`, signed in, 4 Dec 2026)

Seven queue rows with no length were seeded into the Room database and the app was started. The near-window rows filled through
the repairer (`[metadata] pass: ... [length repaired 1 ...]`, `[durations] length of Y-rmzh0PI3c: 731s via the anonymous player
in 17179ms (kept for good)`); a row 100 places from the playhead filled through the back-fill, and its ask was shared with the
repairer (`[durations] kJQP7kiw5Fk is already being looked up; this caller waits for that answer`, then `282s ... (kept for
good)`, then the summary `filled 2 via {YouTube=2}; asked YouTube 1 this run, 1 in the window (cap 60)`). The database rows and
`video_lengths.json` carried the lengths afterwards, and the Queue drew them (14:48, 0:19, 10:54, 12:11, 12:14, 4:12, 4:42). One
look-up took 7 to 24 s on the emulator, which is why asks run four at a time in the background lane.
