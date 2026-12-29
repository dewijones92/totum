---
title: 🎤 Karaoke
kind: feature
area: library/playback
status: first part built 2026-12-26 (ADR 305); tests with a made-up page; not tried on a real TV or with the real page
updated: 2026-12-29
---

# 🎤 Karaoke

The songs of a karaoke page of your own, as films with the words in them. Decision:
[ADR 305](../adr/0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md).

## What a person sees

- **Settings → Karaoke page**: type the address, with or without `https://`. **Turn off** takes it away. The address is in no backup and in no report; the home
  server is told it with a song and forgets it at its next start.
- **Library → 🎤 Karaoke** is there once a page is set. It lists the songs with picture, title in Chinese and English, who made them, and length.
  It can be searched and sorted by title. A tap plays from there on, like any list.
- **The film opens by itself**, also in Listen mode. On mobile data it is the sound, and **Show the picture** brings the film. **Listen** on a song counts
  for that song only.
- **🎤 Singer** in the player goes to the film without the singer and back, at the same place. It is there only when the song has both.
- On a TV the film plays; on a speaker the sound. The same goes for the home server's devices (ADR 330). A home server of an older version cannot do it: the
  song then plays on the phone, with a sentence that says why.
- In a report, a state dump and what Ask is given, every song is "🎤 a karaoke song". The queue and the history on the phone keep its name.
- A song is not kept on the phone, so Totum does not offer to download it, one by one or as a list.
- Radio, Discover and "Go to artist" are not in a song's menu: they would need a song of YouTube.
- When the page does not answer, is not there, is newer than Totum or cannot be read, the list says which, with **Try again**.

## Where it lives

- `:core:karaoke`: `KaraokeAddress` (what was typed, and what a report must not hold), `KaraokeFormat` (the page's two kinds of file),
  `KaraokePage` (`songs()`, `lookUp()`), `choose` (which file plays).
- `:core:domain`: `KaraokeSongId`, `PlayHandle.Karaoke`, `PlayRoute.KaraokeStream`.
- `StateScrub` (`:core:data`) and `KaraokeIds.toldName` give the neutral name; `ReportRedactor` (`:lib:common`) takes `names` out of free text.
- `app/…/karaoke/`: `Karaoke` (one for the app), `KaraokeChoices` (what is saved), `KaraokePictureFetcher`. Screens in `ui/karaoke/`.
- On the home server: `KaraokeSongs` (the pages in memory, the look-up at each start) and `KaraokeHidden` (what no line of its log may have, and which
  files only the relay may open), both in `:cli`. On the phone `KaraokeOnDevices`; what is told to the Pi is in `:core:data` `KaraokeTold.kt`.
- Logs: `dewidebug` lines with the tag `karaoke` say how many songs were read, which file was looked for and why there was none. They name a song by its id,
  and a report has the id taken out.

## Tests

| What | Where |
|---|---|
| What may be typed, and what is taken out of a report | `:core:karaoke` `KaraokeAddressTest` |
| The list, a song's files, a new release, unknown words, each thing that can be wrong | `:core:karaoke` `KaraokePageTest` |
| A song written down and read back, its route, its share, what an older version does | `:core:domain` `KaraokeTest` |
| The real queue and picture rule with a made-up page: modes, mobile data, TV, speaker, the singer, a moved page, a silent page, a report | `:app` `KaraokeOnThePhoneTest`, `PictureRuleTest` |
| The neutral name in every list of Ask and of a state dump, and an ordinary video of the same band that keeps its name | `:core:data` `AKaraokeSongIsNotNamedTest` |
| A short name in free text goes only where it is told as a name | `:lib:common` `ReportRedactorTest`, `SkippedRulesChangeNothingTest`; `:app` `RedactionOnThePhoneTest` |
| Sent to the Pi by its id and shown by its name, the page told only with a song, an older Pi, a refusal | `:app` `TargetsRepositoryTest`; `:core:data` `KaraokeToldTest` |
| On the Pi: film and sound, the singer, a page that is silent, gone, false or at home, a new start; neither song nor page in the log, a file or an answer | `:cli` `KaraokeOnThePisDevicesTest`, `KaraokeHiddenTest` |
| On the Pi: neither song nor page in what mpv, ffmpeg and ffprobe are started with, or in mpv's own log, also when the song cannot be passed on | `:cli` `NoPlayerSeesTheKaraokePageTest` |
| Late answers: a newer choice wins, a changed address, a page that is asked once for all rows | `:app` `KaraokeOnThePhoneTest` |
| Nothing goes to an AI, YouTube Music or YouTube's end-of-queue related lookup | `:app` `WhatAnAiIsToldOfKaraokeTest`, `AskViewModelTest`, `GoToArtistAndAlbumTest`, `RelatedAfterQueueTest`; `:core:data` `SpoilerShieldTest` |
| On an emulator: Settings turns karaoke on and off without showing the address; the menu of a song; what a report leaves out is kept over a new start | `:app` `SettingsKaraokeRowTest`, `TheMenuOfAKaraokeSongTest`, `WhatWasOncePrivateIsKeptTest` |
| On an emulator: from the tile to a playing film, then without the singer at its place, one entry, no address kept | `:app` `AKaraokeFilmPlaysFromThePageTest` |
| A film from a plain web address on real receivers | `:cli` `ReceiverMatrixTest`, "a karaoke film from its page" |

Not covered: the real page, a real TV, the look of the page in a report's picture.

## Next

The words as text for any song (from LRCLIB), a colour that follows the singing, the volumes, the singer turned down in any song, the TV app, the kids' corner.
Open: [saving a song](../todos/a-karaoke-song-cannot-be-saved-on-the-phone.md).
