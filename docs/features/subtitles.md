---
title: Subtitles and captions
kind: feature
status: shipped
area: playback
updated: 2026-12-30
---

# Subtitles

**Ask (Dewi):** "later lets also do subtitles/captions things".

Caption tracks are extracted with the video, offered in a menu on the video overlay, and
rendered over the picture. On in English by default; switching them off sticks across items and restarts until
turned on ([ADR 123](../adr/0123-subtitles-off-stays-off.md)); auto-generated tracks are labelled as such.

## What it's built on — and what it deliberately doesn't do

**Media3 decodes the text track; we don't.** Cues are read straight off the player via
`Player.Listener.onCues`. Parsing WebVTT ourselves would be a second implementation of
something the player already does, free to disagree with it.

The data was already there: the Python bridge returns yt-dlp's whole `info` dict, so
`subtitles` and `automatic_captions` were crossing into Kotlin and being ignored. This
feature is mostly *reading what was already arriving*.

## The seam

`SubtitleTrack` and `SubtitleFormat` live in **`:lib:common`**, beside `HttpUrl` and
`Page` — both the extraction engine and the playback layer need them, and podcasts have
`podcast:transcript` in RSS, so the same seam will serve both pillars rather than needing a
twin later.

| Piece | Where |
|---|---|
| `SubtitleTrack`, `SubtitleFormat` | `:lib:common` |
| Parsing + all the filtering judgement | `:lib:ytdlp-chaquopy` / `SubtitleJson.kt` |
| `MediaMetadata.subtitles` → `VideoResolver.Resolved.subtitles` | `:lib:ytdlp`, `:app` |
| `play(…, subtitles)`, `setSubtitleLanguage(…)` | `:core:playback` |
| Menu + cue rendering | `:app` / `VideoSettings.kt`, `SubtitleCues.kt` |

## Three filtering decisions

All in `SubtitleJson.kt`, all with tests:

1. **Only formats the player can decode.** YouTube offers `srv1`/`srv2`/`srv3`/`json3`
   alongside `vtt`; `SubtitleFormat.fromExtension` returns null for those and the track is
   dropped at the boundary. A track we can't render is *worse* than no track — it appears
   in the menu and then silently shows nothing.
2. **Auto-captions are limited to a small language set.** YouTube advertises its machine
   transcription translated into ~100 languages. A hundred-item menu is not a feature.
   Author-provided tracks are never filtered by language, because someone chose to write
   those.
3. **Collapse auto-captions by *base* language, and never where an author wrote it.**

That third rule came from real data, not from thinking about it. The first build listed
both "English" *and* "English (Original) (auto)" for a Verisophium video, because YouTube
keys the original-language ASR as **`en-orig`** — which an exact-code comparison sees as a
different language. Same for "Portuguese" and "Portuguese (Portugal)" machine versions of
one thing. Hence `SubtitleTrack.baseLanguage`, and three tests using those exact shapes.

Within a language a `-orig` track wins (2026-10-14, report `20261014T180612`, *"English subs not
working??"*). On a dubbed video YouTube lists one transcription per audio track, Arabic first, and
the bare `en` is that Arabic transcription machine-translated to English; the real English one comes
later as `en-orig`. Keeping the first per language offered the translation, which YouTube answered
with 429 while `en-orig` answered 200 from the same network. Test: `a transcription in the language
wins over a translation into it`.

## On a TV (30 Dec 2026, ADR 362)

The button shows what the TV was given, not what you pressed. On a TV that lists no tracks (DLNA, AirPlay, a browser, Kodi) the menu offers what can be
sent to it, also the captions inside a film that is on this phone (`Sending.captionOffer`). Captions with no language can be chosen too. A film that is
only streamed offers none of its own. Films often write a language in its older code (`fre`, `wel`); `CaptionPick.normal` knows both. The second caption line is only on this phone's own picture, and the setting says so.

## Downloads keep their captions, and a second language (ADR 232, 11 Dec 2026)

A NEW download (video or podcast episode with a transcript) saves its caption file(s) in
`<digest>.captions/` beside the media: the caption language setting, else the item's original language, else English,
else nothing, and the log says which and why. Existing downloads are not back-filled. Offline play side-loads the
saved file through the same `CaptionConfigs` path streaming uses (`SubtitleTrack.savedPath`, `playUri`); the transcript
tab reads it too; deleting the download deletes it (ADR 75's `LockingDownloadManager` in front). Fetches go through
the polite gate. A sound-only copy of a video keeps captions only when a lookup is already held (no extra extraction).

**A video that the home server keeps** has captions too (30 Dec 2026): this phone keeps them in its cache at the first play,
which waits for them for three seconds at most, and once they are kept no play asks YouTube. A video without them is looked up once
an hour at most, without waiting (`CaptionsOfHomeCopies`, ADR 232's update). What
follows without a gap brings its captions along, from home or from a file beside a film.

**The button says what is shown** (30 Dec 2026). The wish for a language goes along to every item, so tile, icon and menu ask
`VideoSettings.shownCaptions`: the track in that language, or else its cousin ("English (UK)" for English), picked by the same
`CaptionPick` as on a TV. An item with neither says Off.

**Second caption language** (Settings, Captions; off by default): a second line under the first, drawn in the one
`SubtitleCues` renderer from cues we parse (Media3 shows one track), picked by `SecondCaptionPick`. Also kept with a
new download.

| Piece | Where |
|---|---|
| `CaptionKeepPlan`, `SecondCaptionPick`, `CaptionOffers` routing | `:core:data` `captions/` |
| `DownloadedCaptions` (keep, `tracksFor`, `forget`) | `:core:data` `download/` |
| `VideoCaptionOffers` | `:core:video` |
| Second line, settings row | `:app` `SecondCaptionLine.kt`, `CaptionSettings.kt` |

Status: built and tested on the JVM; not yet looked at on a device (offline `file:` caption, the second line's look).

## Playback details worth knowing

- Tracks are **side-loaded** as `MediaItem.SubtitleConfiguration`. There was a trap here
  that turned out fine: the service wraps sources in a `MergingMediaSource` to pair
  video-only with audio-only for higher qualities, which could have dropped the text
  tracks — but it delegates to `DefaultMediaSourceFactory`, which attaches subtitle
  configurations itself, so captions survive the merge.
- **Off means off.** `setSubtitleLanguage(null)` disables the whole text track type rather
  than just clearing the preferred language, because leaving it enabled lets the player
  fall back to a default track — so "off" would quietly still show something.
- A **language**, not a track index: an index goes stale the moment the item changes, which
  is exactly when a "keep subtitles on" preference would need to survive.
- Cues sit above the picture and below the controls, and lift clear of the seek bar while
  the controls show.

## Tests

- `lib/common/.../SubtitleTrackTest.kt` — MIME types, extension recognition (incl. casing),
  refusal of YouTube's undecodable formats, blank-field rejection.
- `lib/ytdlp-chaquopy/.../SubtitleParsingTest.kt` — 13 tests over the filtering: formats,
  languages, one-per-language, author-beats-auto, the `en-orig` and `pt-PT` real-world
  cases, author variants kept, missing URL skipped.

## Verified on-device

On a real Verisophium video: the **Subtitles** button appears in the overlay, the menu lists
the true tracks ("English" author-provided, plus auto-generated Dutch/French/German/Italian/
Portuguese/Spanish), selecting English logged `[subtitles] language -> en`, and the cue
**"(light music)"** rendered over the video.

## The choice is stored (2026-11-06)

`CaptionChoice` (on or off, plus the language) lives in `AppPreferences.Settings.captions` through the `CaptionStore`
port, so off stays off across items, gapless hand-overs and app restarts until the person turns captions on in the CC
menu ([ADR 123](../adr/0123-subtitles-off-stays-off.md), superseding the "off is for one item" part of ADR 78). It
rides in the Drive backup, shows in a report as `settings.captions`, and the PC screen follows it
([ADR 81](../adr/0081-the-pc-screen-is-a-page-the-phone-serves.md)). Log lines: `[subtitles] off on <id>, and off for
every item and every launch until turned on`, `captions saved: on|off in <language>`.

## Not done yet

- **Podcast transcripts** (`podcast:transcript`). The seam is deliberately pillar-neutral
  so this is a parser plus a feed field, not a redesign.
- Styling options (size, background). One legible default for now.

## What the trail now says (2026-10-14)

Report `20261014T195413` (0.1.614, *"subtitles not working??"*): English (Original) was chosen and nothing more
was logged, because a load that worked and a caption that showed said nothing. `SubtitleTrail` now logs the text
track selected (and how many were offered), each caption file loaded (language, bytes, time) and the first caption
on screen. `AnOriginalLanguageTrackShowsCuesTest` (device) shows an `en-orig` track rendering cues exactly as `en`
does, and the real `en-orig` TTML for that video parses, so the phone's cause is not yet known.

## An empty torrent file list is not kept (24 December 2026)

The home server gives up waiting for a torrent's file list after about 30 s and answers with none. That empty answer was kept
until the app restarted, so the torrent's own subtitles never showed even once the list existed. `TorrentSidecarSubtitles` now
keeps only a list with files in it, and an empty one never replaces a full one. The next play asks again and waits the short
wait (1.5 s), not the 8 s one, which is for a list still on its way. In a report: `the home server gave an empty file list, so
it is not kept`. Tests: `TorrentSidecarSubtitlesWaitTest`.
