---
title: The words fill the screen and a colour goes along with the singing
kind: adr
status: accepted
updated: 2026-12-29
---

# 321. The words fill the screen and a colour goes along with the singing

- Status: Accepted (Dewi asked for karaoke and left the choices to Claude on 26 Dec 2026)
- Date: 2026-12-28
- Extends: [ADR 305](0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md),
  [ADR 320](0320-the-words-of-a-song-come-with-their-times-from-lrclib.md), [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md)

## Context

A song of the owner's karaoke page is a film with its words in it. When only its sound plays, on mobile data or in Listen, there were no words at
all. The page publishes a time for each syllable. For any other song there is a time for each line (ADR 320), in a small list.

## Decision

**🎤 Sing along** in the player's lyrics opens the words over the whole screen, for every song that has a source of words and shows no picture.

**The page's own words are read from the page**, for a song of the page, and nobody else is asked. They can be listed and tapped like any song's.
They are timed from where the song starts. A film can have something before it, so the file that was last given out for the song says how much later
the words come. A picture on the screen does not: a film on a TV shows none here. The words that are open move along when another file takes over.

**A line keeps its place.** Two lines are on the screen, the one that is sung and the next. When the next one's turn comes it stays where it is, and
the line after it takes the other place. Nothing moves under the singer's eyes.

**The colour says only what is known.** With a time for each syllable it crosses the syllable evenly and waits at its edge. With a time for
each line only, the line takes its colour at once: a made-up pace would lead the singer wrong.

**One size of letters for the whole song**: the largest at which its longest line fits in half the height, with no word broken. The size of letters
in Android's settings does not change it, since the words fill the screen anyway.

**The place is reckoned between the player's reports**, which come twice a second. A report that agrees to within 80 ms does not move it, or the
colour would tremble. Frames are asked for only while the song plays, and only the edge of the colour is drawn again.

**The big words stay open from song to song** and give way to a picture, and to a podcast or a book that comes after a song. The screen stays on
as it does for a video.

**When nobody knows yet how long a song is**, Totum may have to ask which words fit. If the length arrives while it still asks, it looks once more.

`Timed` and `indexAt` moved from the transcript to `:lib:common`, so "which one is now" is answered once for transcripts, lines and songs.

## Consequences

- One very long line makes the letters of the whole song smaller.
- A line of the page that cannot be read is left out, the others stay.
- On a TV the page's film has its words; words on a TV for other songs come with the TV app.
- The page's dots before a line are not drawn yet.
- After the big words are closed the player opens at its first tab, as it does after a video in full screen.
