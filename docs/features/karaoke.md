---
title: 🎤 Karaoke
kind: feature
area: library/playback
status: five parts built 2026-12-29 (ADRs 305, 320, 321, 322, 330); tests with a made-up page and made-up words; not tried on a real TV or the real Pi, with the real page or with the real LRCLIB
updated: 2026-12-29
---

# 🎤 Karaoke

The songs of a karaoke page of your own, as films with the words in them. Decision:
[ADR 305](../adr/0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md).

## What a person sees

- **Settings → Karaoke page**: type the address, with or without `https://`. **Turn off** takes it away. The address is in no backup and in no report; the home
  server is told it with a song and forgets it at its next start.
- **Library → 🧰 Everything in Totum → 🎤 Karaoke** is there once a page is set. It lists the songs with picture, title in Chinese and English, who made them, and length.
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

## The words of any song

Decision: [ADR 320](../adr/0320-the-words-of-a-song-come-with-their-times-from-lrclib.md). For a song of the page only
the page is asked, and there is nothing to choose or to move.

- **Details → Show lyrics** in the player, for music of any kind. With times, the sung line is marked and the list goes along with it. A tap on a line
  goes there.
- When Totum is not sure which words belong to this recording, it asks. **🚫 None of these** brings the text, or says that there is none.
  **🔀 Wrong words?** offers others. **⏪ 0.1 s sooner** and **⏩ 0.1 s later** move them. Totum remembers what a person chose.
- Without timed words that fit there is YouTube Music's text, or the text alone. Timed words of a
  recording of quite another length are offered under it.
- LRCLIB is told the title, the first artist, and that Totum asks (its name, version and public page). Nothing about the phone.

## 🎤 Sing along

Decision: [ADR 321](../adr/0321-the-words-fill-the-screen-and-a-colour-goes-along-with-the-singing.md).

- **Details → 🎤 Sing along** in the player, for music that shows no picture. The line that is sung and the next one fill the screen; each keeps its place
  until the one after it has begun.
- With the page's words the colour crosses each syllable, and Chinese characters have their reading above them. With LRCLIB's a line takes its colour
  at once.
- A tap shows the controls: close, the singer, the place in the song, pause, next. They go away by themselves while it plays.
- The next song brings its own words. When Totum has to ask which words fit, or has only words without times, that is shown there.
- Back ends it, and so does a picture or something that is no song.

## 🎚️ Volumes

Decision: [ADR 322](../adr/0322-the-parts-of-a-karaoke-song-lie-side-by-side-in-one-file.md). Only for a song of the page, while it plays on this phone.

- **Volumes** in the player has a slider for the singer, the piano and the tune to follow, and **↩️ As the page made it**. A change is heard at once.
- The first time the parts are fetched, with their progress in the sheet and on the progress strip, where it can be cancelled. The song plays meanwhile.
- **Singer** off and the singer's slider at 0 are the same thing, and the singer comes back as loud as before the finger came down. While the parts are
  not here, and on a TV, the page's file without the singer plays instead.

## Where it lives

- `:core:karaoke`: `KaraokeAddress` (what was typed, and what a report must not hold), `KaraokeFormat` (the page's two kinds of file),
  `KaraokePage` (`songs()`, `lookUp()`), `choose` (which file plays).
- `:core:domain`: `KaraokeSongId`, `PlayHandle.Karaoke`, `PlayRoute.KaraokeStream`.
- `StateScrub` (`:core:data`) and `KaraokeIds.toldName` give the neutral name; `ReportRedactor` (`:lib:common`) takes `names` out of free text.
- `:core:data` `words/`: `LrcLib` (the question and the answer), `KeptAnswers` (politeness and the cache), `Lrc` (times), `pickFor` (which words fit),
  `SongWordsFinder` (the one place that decides). `ui/player/PlayerLyrics.kt` shows them with `LinesThatFollow`, which the transcript uses too.
- `SungLine` and `SungPart` (`:core:karaoke`) are the words with their times; `LyricsLoader.kt` has the two sources, the page and everything else.
  `SingAlong.kt` is the screen, `SungLines` the one drawing, `SongClock` the place between two reports of the player.
- The volumes: `SongTracksMaker` fetches and `FourTracksWriter` writes the one file, `TrackMix` mixes it (`:core:karaoke`). `TrackMixingAudioProcessor` is
  the first step of the sound, and `SongTracks` says which song has its parts here (`:core:playback`). `SongVolumes` decides when to fetch
  (`app/…/karaoke/`), `SongVolumesSheet.kt` is the screen.
- `app/…/karaoke/`: `Karaoke` (one for the app), `KaraokeChoices` (what is saved), `KaraokePictureFetcher`. Screens in `ui/karaoke/`.
- On the home server: `KaraokeSongs` (the pages in memory, the look-up at each start) and `KaraokeHidden` (what no line of its log may have, and which
  files only the relay may open), both in `:cli`. On the phone `KaraokeOnDevices`; what is told to the Pi is in `:core:data` `KaraokeTold.kt`.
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
| The real queue and picture rule with a made-up page: modes, mobile data, TV, speaker, the singer (also when a film moves to a TV; to a Chromecast: `AfterTheMoveTest`), a moved page, a silent page, a report | `:app` `KaraokeOnThePhoneTest`, `PictureRuleTest` |
| The neutral name in every list of Ask and of a state dump, and an ordinary video of the same band that keeps its name | `:core:data` `AKaraokeSongIsNotNamedTest` |
| A short name in free text goes only where it is told as a name | `:lib:common` `ReportRedactorTest`, `SkippedRulesChangeNothingTest`; `:app` `RedactionOnThePhoneTest` |
| Sent to the Pi by its id and shown by its name, the page told only with a song, an older Pi, a refusal | `:app` `TargetsRepositoryTest`; `:core:data` `KaraokeToldTest` |
| On the Pi: film and sound, the singer, a page that is silent, gone, false or at home, a new start; neither song nor page in the log, a file or an answer | `:cli` `KaraokeOnThePisDevicesTest`, `KaraokeHiddenTest` |
| On the Pi: neither song nor page in what mpv, ffmpeg and ffprobe are started with, or in mpv's own log, also when the song cannot be passed on | `:cli` `NoPlayerSeesTheKaraokePageTest` |
| Late answers: a newer choice wins, a changed address, a page that is asked once for all rows | `:app` `KaraokeOnThePhoneTest` |
| Nothing goes to an AI, YouTube Music or YouTube's end-of-queue related lookup | `:app` `WhatAnAiIsToldOfKaraokeTest`, `AskViewModelTest`, `GoToArtistAndAlbumTest`, `RelatedAfterQueueTest`; `:core:data` `SpoilerShieldTest` |
| On an emulator: Settings turns karaoke on and off without showing the address; the menu of a song; what a report leaves out is kept over a new start | `:app` `SettingsKaraokeRowTest`, `TheMenuOfAKaraokeSongTest`, `WhatWasOncePrivateIsKeptTest` |
| On an emulator: from the tile to a playing film, then without the singer at its place, one entry, no address kept | `:app` `AKaraokeFilmPlaysFromThePageTest` |
| Which words fit, what a person chose, a restart, and what the log does not say | `:core:data` `SongWordsFinderTest` |
| What LRCLIB is told, of the song and of who asks, once, one at a time, and quiet when it wants that | `:core:data` `LrcLibIsAskedPolitelyTest` |
| The times of the lines | `:core:data` `LrcTest` |
| Timed words, then YouTube Music's text, then any; only the page is asked about its songs | `:app` `LyricsLoaderTest` |
| On an emulator: the marked line, a tap, the nudge, other words, which words fit, the largest letters, an open list when another file takes over | `:app` `TheWordsFollowTheSongTest` |
| The page's words: times, readings, a line that cannot be read, the colour in a syllable | `:core:karaoke` `SungWordsTest` |
| Where the song starts in the file that was given out: a film on a TV, the sound on a speaker, and back | `:app` `KaraokeOnThePhoneTest` |
| The place between two reports of the player, a pause, a jump | `:app` `SongClockTest` |
| On an emulator: how much of a line has the colour, a line that keeps its place, readings, long lines, the next song, Back, a picture, something that is no song, another file that takes over, a length that comes later | `:app` `SingAlongTest` |
| The parts as the page lists them, and those that do not fit together | `:core:karaoke` `KaraokeTracksTest`, `KaraokePageTest` |
| Each sample of each part in its place, the overlaps, little room, the last four songs | `:core:karaoke` `SongTracksMakerTest`, `FourTracksWriterTest` |
| The volumes glide, and are not over full scale | `:core:karaoke` `TrackMixTest` |
| When the parts are fetched, mobile data, a pause, a failure, Cancel (also after another song) and Try again at once, the singer's switch with and without the parts, a slider pulled down step by step, a page that is silent | `:app` `SongVolumesTest` |
| A decoder that stands still is given up; a cancel does not wait for a server that says nothing or stops in the middle | `:core:playback` `UntilFinishedTest`; `:core:data` `HttpBytesTest` |
| On an emulator: the parts stay together after a pause, 50 jumps and three speeds | `:core:playback` `ThePartsOfASongStayTogetherTest` |
| On an emulator: real MP3 pieces lie where they were made, to the sample | `:core:playback` `RealPiecesAreLaidSampleForSampleTest` |
| On an emulator: the sliders; a film that goes on with its parts | `:app` `SongVolumesSheetTest`, `AKaraokeFilmPlaysFromThePageTest` |
| A film from a plain web address on real receivers | `:cli` `ReceiverMatrixTest`, "a karaoke film from its page" |

Not covered: the real LRCLIB, the real page, a real TV, and what a picture in a report shows of the page or of the words.

## Next

The singer turned down in any song, the TV app, the kids' corner.
For words that are seconds off: one touch, "this line is sung now", in place of many taps of 0.1 s.
Open: [saving a song](../todos/a-karaoke-song-cannot-be-saved-on-the-phone.md), and
[half a second that is heard twice](../todos/half-a-second-is-heard-twice-when-another-file-takes-over.md) when the parts take over.
