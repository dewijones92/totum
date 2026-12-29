---
title: The parts of a karaoke song lie side by side in one file
kind: adr
status: accepted
updated: 2026-12-29
---

# 322. The parts of a karaoke song lie side by side in one file

- Status: Accepted (Dewi asked for karaoke and left the choices to Claude on 26 Dec 2026)
- Date: 2026-12-29
- Extends: [ADR 305](0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md)

## Context

The owner's karaoke page has the singer, the piano and a tune to follow apart, each in MP3 pieces that overlap. A person wants to turn each up or
down while the song plays. Three players side by side drift, and one that is late by a few thousandths of a second is heard as an echo.

## Decision

**One file, one clock.** The phone fetches the pieces, decodes each once and writes one WAV with four channels: the singer, the piano's left and right,
the tune. One player plays it, so a pause, a jump or another speed cannot move one part against another.

**The first step after the decoder mixes four channels to two**, with a volume for each part. Everything behind it (skipped silence, the boost) gets
the stereo it always got. A volume glides to its new value within 50 ms, because a step is heard as a click. The step knows our file by a label that
only our reader sets, so a film with four loudspeaker channels is left alone.

**The page's own mix plays at once.** The parts are fetched only when a person opens **🎚️ Volumes**, or has changed a volume before, and then not
over mobile data. When they are here the song starts again at its place with them, or as soon as it goes on when it was paused. The next time it
has them from its first moment.

**One at a time.** Cancel cannot stop a decoder in the middle of a piece, so the next try waits for the end of the one before: both would write to
the same half-made file. A decoder in which nothing moves for five seconds is given up. After Cancel or a failure only a person
begins again, also when other songs played in between.

**The singer switched off is the voice at 0.** The switch and the slider are one fact. The voice comes back as loud as it was before the
finger came down on the slider. Where the parts do not play, only the page's other file takes the singer away: the song starts again with it when the
slider reaches 0 without them, when they do not come, and when a film goes to a TV after the singer was switched off here.
A page that does not answer is asked once for each choice, and the song plays on as it was.

**The item keeps the page's address**, and the film keeps its picture. A TV or a loudspeaker gets the page's file, and has no volumes.

**Room:** 21 MB for each minute, in the cache folder, for the last four songs, and only when 200 MB stay free after it. "Clear cache" in Android takes them.

## Consequences

- There is a short break when the parts take the place of the page's mix.
- When the page says that a file starts before its song, that file has no volumes. None does today.
- The volumes count for all songs of the page. They stay on the phone, in no backup.
- A state dump says how much room the files take (`cache.songTracksMb`).
