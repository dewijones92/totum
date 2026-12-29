---
title: 🎤 Karaoke
kind: feature
area: library/playback
status: two parts built 2026-12-28 (ADRs 305, 320); tests with a made-up page and made-up words; not tried on a real TV, with the real page or with the real LRCLIB
updated: 2026-12-28
---

# 🎤 Karaoke

The songs of a karaoke page of your own, as films with the words in them. Decision:
[ADR 305](../adr/0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md).

## What a person sees

- **Settings → Karaoke page**: type the address, with or without `https://`. **Turn off** takes it away. The address stays on this phone: it is in no
  backup and in no report.
- **Library → 🎤 Karaoke** is there once a page is set. It lists the songs with picture, title in Chinese and English, who made them, and length.
  It can be searched and sorted by title. A tap plays from there on, like any list.
- **The film opens by itself**, also in Listen mode. On mobile data it is the sound, and **Show the picture** brings the film. **Listen** on a song counts
  for that song only.
- **🎤 Singer** in the player goes to the film without the singer and back, at the same place. It is there only when the song has both.
- On a TV the film plays; on a speaker the sound. Through the Pi it does not play yet, and Totum says so.
- In a report, a state dump and what Ask is given, every song is "🎤 a karaoke song". The queue and the history on the phone keep its name.
- A song is not kept on the phone, so Totum does not offer to download it, one by one or as a list.
- Radio, Discover and "Go to artist" are not in a song's menu: they would need a song of YouTube.
- When the page does not answer, is not there, is newer than Totum or cannot be read, the list says which, with **Try again**.

## The words of any song

Decision: [ADR 320](../adr/0320-the-words-of-a-song-come-with-their-times-from-lrclib.md). Not for the songs of the page: theirs are in the picture,
and nobody is asked about them.

- **Details → Show lyrics** in the player, for music of any kind. With times, the sung line is marked and the list goes along with it. A tap on a line
  goes there.
- When Totum is not sure which words belong to this recording, it asks. **🚫 None of these** brings the text, or says that there is none.
  **🔀 Wrong words?** offers others. **⏪ 0.1 s sooner** and **⏩ 0.1 s later** move them. Totum remembers what a person chose.
- Without timed words that fit there is YouTube Music's text, or the text alone. Timed words of a
  recording of quite another length are offered under it.
- LRCLIB is told the title, the first artist, and that Totum asks (its name, version and public page). Nothing about the phone.

## Where it lives

- `:core:karaoke`: `KaraokeAddress` (what was typed, and what a report must not hold), `KaraokeFormat` (the page's two kinds of file),
  `KaraokePage` (`songs()`, `lookUp()`), `choose` (which file plays).
- `:core:domain`: `KaraokeSongId`, `PlayHandle.Karaoke`, `PlayRoute.KaraokeStream`.
- `StateScrub` (`:core:data`) and `KaraokeIds.toldName` give the neutral name; `ReportRedactor` (`:lib:common`) takes `names` out of free text.
- `:core:data` `words/`: `LrcLib` (the question and the answer), `KeptAnswers` (politeness and the cache), `Lrc` (times), `pickFor` (which words fit),
  `SongWordsFinder` (the one place that decides). `ui/player/PlayerLyrics.kt` shows them with `LinesThatFollow`, which the transcript uses too.
- `app/…/karaoke/`: `Karaoke` (one for the app), `KaraokeChoices` (what is saved), `KaraokePictureFetcher`. Screens in `ui/karaoke/`.
- Logs: `dewidebug` lines with the tag `karaoke` say how many songs were read, which file was looked for and why there was none. They name a song by its id,
  and a report has the id taken out.
- Logs with the tag `words` say how many words were found, which were picked by how far apart the lengths are, and what a person changed: not the song,
  the words or LRCLIB's number for them.

## Tests

| What | Where |
|---|---|
| What may be typed, and what is taken out of a report | `:core:karaoke` `KaraokeAddressTest` |
| The list, a song's files, a new release, unknown words, each thing that can be wrong | `:core:karaoke` `KaraokePageTest` |
| A song written down and read back, its route, its share, what an older version does | `:core:domain` `KaraokeTest` |
| The real queue and picture rule with a made-up page: modes, mobile data, TV, speaker, the singer, a moved page, a silent page, a report | `:app` `KaraokeOnThePhoneTest`, `PictureRuleTest` |
| The neutral name in every list of Ask and of a state dump, and an ordinary video of the same band that keeps its name | `:core:data` `AKaraokeSongIsNotNamedTest` |
| A short name in free text goes only where it is told as a name | `:lib:common` `ReportRedactorTest`, `SkippedRulesChangeNothingTest`; `:app` `RedactionOnThePhoneTest` |
| Not sent to the Pi | `:app` `TargetsRepositoryTest` |
| Late answers: a newer choice wins, a changed address, a page that is asked once for all rows | `:app` `KaraokeOnThePhoneTest` |
| Nothing goes to an AI, YouTube Music or YouTube's end-of-queue related lookup | `:app` `WhatAnAiIsToldOfKaraokeTest`, `AskViewModelTest`, `GoToArtistAndAlbumTest`, `RelatedAfterQueueTest`; `:core:data` `SpoilerShieldTest` |
| On an emulator: Settings turns karaoke on and off without showing the address; the menu of a song; what a report leaves out is kept over a new start | `:app` `SettingsKaraokeRowTest`, `TheMenuOfAKaraokeSongTest`, `WhatWasOncePrivateIsKeptTest` |
| On an emulator: from the tile to a playing film, then without the singer at its place, one entry, no address kept | `:app` `AKaraokeFilmPlaysFromThePageTest` |
| Which words fit, what a person chose, a restart, and what the log does not say | `:core:data` `SongWordsFinderTest` |
| What LRCLIB is told, of the song and of who asks, once, one at a time, and quiet when it wants that | `:core:data` `LrcLibIsAskedPolitelyTest` |
| The times of the lines | `:core:data` `LrcTest` |
| Timed words, then YouTube Music's text, then any; nobody is asked about a song of the page | `:app` `LyricsLoaderTest` |
| On an emulator: the marked line, a tap, the nudge, other words, which words fit, the largest letters | `:app` `TheWordsFollowTheSongTest` |
| A film from a plain web address on real receivers | `:cli` `ReceiverMatrixTest`, "a karaoke film from its page" |

Not covered: the real LRCLIB, the real page, a real TV, and what a picture in a report shows of the page or of the words.

## Next

A colour that follows the singing, the volumes, the singer turned down in any song, the TV app, the kids' corner.
For words that are seconds off: one touch, "this line is sung now", in place of many taps of 0.1 s.
Open: [saving a song](../todos/a-karaoke-song-cannot-be-saved-on-the-phone.md), [the Pi](../todos/karaoke-on-the-pis-devices.md).
