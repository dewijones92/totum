---
title: A download keeps its captions, and a second caption language is a line under the first
kind: adr
status: accepted
updated: 2026-12-30
---

# 232. A download keeps its captions, and a second caption language is a line under the first

- Status: Accepted
- Date: 2026-12-11
- Extends: [ADR 78](0078-captions-are-on-in-english-and-off-is-for-one-item.md) (captions side-loaded, one preference), [ADR 123](0123-subtitles-off-stays-off.md) (off stays off), [ADR 75](0075-a-locked-download-is-kept-until-unlocked.md) (a locked download is kept; deletes go through `LockingDownloadManager`), [ADR 226](0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md) (download files are named from a digest)
- Obeys: [ADR 51](0051-a-polite-youtube-client.md) (every YouTube call goes through the one gate), [ADR 43](0043-every-state-string-starts-with-an-emoji.md)

Dewi asked for both items in wave E pack I2 ("build everything the Fables say"). Where he gave no default, the choice
below is **Claude's call** and is marked so; none of them is Dewi's decision.

## Context

- A downloaded video or episode played offline with no captions: the tracks were only ever side-loaded from the
  resolver's answer (video) or the feed (podcast), both of which need the network.
- Captions are one language at a time. Media3 renders one text track, so a second language cannot be a second track.

## Decision

### Downloads keep captions (one seam for both pillars)

- **A NEW download saves its caption file(s) beside the media.** `DefaultDownloadManager` calls a `CaptionKeeper`
  after a download is recorded as downloaded (`reportOutcome` and `adopt`), in the background and never failing the
  download. `DownloadedCaptions` is the one keeper; what it keeps is decided by the pure `CaptionKeepPlan`.
  Existing downloads are **not** back-filled (Dewi's brief).
- **Where the offers come from is one port, `CaptionOffers`, routed by pillar** (`RoutedCaptionOffers`, an exhaustive
  `when`, the same shape as `RoutedDownloadStrategy`): `VideoCaptionOffers` (`:core:video`) reads the resolver's
  tracks, `PodcastCaptionOffers` (`:core:data`) reads the feed's `podcast:transcript` entries through the existing
  `TranscriptLoader`. Nothing downstream knows the pillar.
- **Which track, in this order, and the log says which and why:** the caption language setting (`CaptionChoice`),
  then the item's original language (YouTube's `-orig` track, else the first human track; a podcast's first
  transcript), then English, then nothing (`none of fr, the original language or English is offered (ja, ko)`).
  A human track beats an auto-generated one within a language. Claude's call: the fallback order is Dewi's brief, the
  "original language" heuristic is mine.
- **Saved regardless of whether captions are switched on.** Claude's call: the file is a few KB, and an offline play
  after turning captions on later is the case the feature exists for.
- **The polite gate.** Every caption fetch goes through `AppContainer`'s `textFetcher`, which is built on the
  polite `httpClient` (`PoliteInterceptor`), and the keeper runs inside `PoliteGate.background()`. No new client, no
  new fan-out.
- **A sound-only copy of a video does not trigger an extraction for its captions.** Claude's call, and a narrowing
  worth knowing: an auto-download of audio-only copies could otherwise resolve every item a second time just for a
  text file. `VideoCaptionOffers` uses only a lookup the resolver already holds (`VideoResolver.heldLookup`) for
  audio-only copies and says so in the log (`no lookup held`); a video copy may resolve. Result: an audio-only copy of a
  video that was never looked up keeps no captions, and the log says why.
- **A podcast's JSON transcript is saved as WebVTT** (`TranscriptParser.toWebVtt`), because Media3 cannot read it and
  the transcript tab reads either. VTT and SRT are saved as received. A body that is not what its address promised is
  not kept, and logged.
- **Layout:** `<digest>.captions/<language>.<human|auto>.<ext>` plus an `index.txt` (file, language, kind, label,
  original address) in the download directory, named by `DownloadFileNames.currentCaptions` (ADR 226), so a restore
  or a rename of the media cannot orphan it.
- **Offline play side-loads it through the same path streaming uses.** `LocalCopy.captions` carries the saved tracks;
  `SubtitleTrack.savedPath` (additive; `url` stays the original address) makes `playUri` a `file:` URI, which
  `CaptionConfigs` hands to Media3 exactly as it does an online track. The transcript tab and the next-item
  preloader read the same saved file (`TranscriptLoader.forSaved`), falling back to the network with a warning when the
  file is unreadable.
- **Delete removes them.** `DefaultDownloadManager.deleteStopped` and `markUnreadable` call `CaptionKeeper.forget`;
  `LockingDownloadManager` already stands in front of `delete`, so a locked download keeps its captions and an
  unlocked delete removes them (ADR 75). A download deleted while its captions were being fetched forgets them as the
  fetch ends.

### A second caption language

- **A setting, off by default:** `Settings.secondCaptionLanguage` (`null` = off), one chip row under "Captions" in
  Settings (the languages yt-dlp is asked for, `AUTO_CAPTION_LANGUAGES`; the first language is not offered), in the
  backup. It is stored beside `CaptionChoice`, not inside it, because `CaptionPreference.choose` rebuilds a
  `CaptionChoice` and would drop it.
- **Shown as a second line under the first, in the one caption renderer.** `SubtitleCues` (the single overlay) takes
  an optional second line; there is no second renderer. Media3 shows the first track; we parse the second track's
  cues with the existing `TranscriptParser` and look the current one up by position from `LocalLivePosition` in a
  `derivedStateOf` (ADR 61: no per-tick recomposition of the screen). `SecondCaptionPick` decides, purely: the exact
  base language, a human track over an auto one, never TTML, never the first language, and no line while captions are
  off or the first language is not among the item's tracks. Every "no line" says why in the log.
- **Saved too.** The keep plan also saves the second language when it is offered and differs from the first, so the
  line works offline.
- State strings are emoji-led (`💬 Deutsch`, `⚪ Off`).

## Consequences

- A download costs one to two small text fetches and a few KB. `captions.filesKept`, `captions.noneKept`,
  `captions.keepFailed`, `captions.fetchFailed`, `captions.keepThrew`, `captions.secondLineLoaded` and
  `captions.secondLineUnavailable` count what happened; every keep logs the offered tracks, the wish, the choice and
  the reason under tag `captions`.
- Not proven on a device: this was built and tested on the JVM only (no emulator, per the pack). Offline playback of a
  `file:` caption through Media3 and the look of the second line need a look on the phone.
- A per-item caption choice made in the player is not stored per download; the saved language is the setting's at
  download time. Changing the setting later does not re-fetch (the same "not back-filled" rule).

## Update 2026-12-30: a copy at home has them too

A video that the home server keeps played without captions, and without their button, though the same video from YouTube or
from the phone has both. Its file has none in it, and only a torrent brought its own.

- **This phone keeps them**, as it does for a download of its own: `CaptionsOfHomeCopies` is a second `DownloadedCaptions` in
  the cache folder, asked through `CaptionsBeside` for a play from home and for one that waits in line. In the cache, because
  the copy is at home and can go without this phone being told; Android tidies up there.
- **The first play waits for them, three seconds at most**, as a torrent waits for its list of files. A copy at home has to play
  when YouTube does not answer, so the look-up goes on by itself and the next play has the captions. Once they are kept, no
  play asks YouTube.
- **An item without them is looked up once an hour at most**, whether it has none or the look-up failed, and is not waited for
  again. Putting an item in line several times asks no more than that. The hour is not remembered when the app is started again.
- **Sound only asks for none.** Nobody reads them without a picture.
- *Not done:* captions that come too late for this play are not added to it. To add them the item has to start again at its place. The same
  for one that waited in line: a change without a gap goes on with what it was put in line with, and the captions button says so.
