---
title: A song is lifted by one level for its whole length
kind: adr
status: accepted
updated: 2026-12-30
---

# 354. A song is lifted by one level for its whole length

- Status: Accepted. [ADR 35](0035-even-out-rides-the-level.md), [ADR 112](0112-the-boost-is-at-full-loudness-at-once.md) and
  [ADR 335](0335-the-speech-aware-settings-go-and-even-out-stays.md) stand, for everything that is not a song.
- Date: 2026-12-30. The choices are Claude's.

## Context

The boost was made for talk. It follows the loudness and turns quiet moments up. In a song the quiet moments are meant to be quiet: a
verse before a chorus, one piano before the orchestra. Measured on seven public-domain pieces, each as recorded and 10 dB quieter, 180 s of
each:

| | Auto | Even out | One level, held |
|---|---|---|---|
| Distance between the quiet and the loud parts changes by | -0.6 to -9.7 dB | -1.5 to -17.4 dB | at most 0.2 dB |
| The lift moves within 1 s by at most | 6.2 dB | 18.1 dB | 1.9 dB |
| Within 10 s by at most | 18.9 dB | 24.0 dB | 2.9 dB |
| Samples that clip | 0 | 0 | 0 |

## Decision

**Same button, no new setting. For an item whose kind is MUSIC, Auto and Even out both lift the whole song by one level, from its first
sample.** Only the look-ahead limiter still works, on hard accents. A song is brought to -18 LUFS, never turned down, and never lifted by more
than 20 dB.

| What plays | What it gets |
|---|---|
| A song that says how loud it is | One level |
| A song that does not | As before, and the button says so |
| Talk with songs in it, an episode, a book | As before: it is talk, and a held level would leave a quiet speaker quiet |
| A concert | One level if its kind is MUSIC, else as before |
| A live stream, or one that was live | As before: its loudness is not known while it goes on |
| An album | Each song its own level. The steps between the songs of one album are therefore not kept: [todo](../todos/one-level-for-a-whole-album.md) |
| A song on a TV or a player of the Pi | As before for now: [todo](../todos/one-level-for-a-song-on-a-tv.md) |

### Where the level comes from

Finding the level while the song plays was tried first and failed: until it had settled, it changed the distance between quiet and loud by up to
11 dB. So the level has to be known before the first sample, and YouTube says it.

**What YouTube's number means.** `loudnessDb` is not a loudness but a distance from -14 LKFS. Two recorded answers, one of the TV client and
one of the web client, carry `trackAbsoluteLoudnessLkfs` beside it, and for every track the two differ by exactly 14. Read as a loudness it
would have made songs far too loud or left them alone.

- The absolute number wins; otherwise it is `loudnessDb` - 14.
- Missing is unknown. **An exact 0 is unknown too**, because a format that leaves zeros out cannot be told from one that says zero.
- Outside -60 to -0.1 LUFS it is not believed.
- One video can have several numbers: its dubbed tracks, or a version with louder voices, were 4 to 5 dB apart. If the tracks differ by more
  than 1 dB, the loudness is unknown.
- **Unknown is never guessed.**

It is read from the answers that are fetched anyway, YouTube's own and yt-dlp's, also at a download. No request is made for it. The last
2,000 are kept in a small file, so that a downloaded song has its level without a network.

### The border between two items

Media3 tells the sound chain about each new item exactly between the last sample of one and the first of the next, also when they are played
without a gap. The level is read there, from the item itself. So a song never starts with the level of the song before it, and talk after a song
starts as talk always did.

When the sound output cannot be used again, Media3 clears the chain twice, by its source code: for the old item, then for the new one. So the level is
read every time the chain is cleared, not only the first time; `BoostingAudioProcessorTest` has that order.

A queue that goes on by itself keeps to its kind: after talk comes the next talk, and a song after a song. Talk next to a song is only heard when a
person asks for it, and the test in the real app does the same.

## A limit that was missed, and who went on

The limits were written before the results. One was: the lift moves by at most 1.0 dB within a second. **The string quartet had 1.9 dB.** It
comes from the limiter, on hard accents; the same piece has 4.6 dB with Auto. The six other pieces stayed within the limit. The agent that
coordinates this work was told, and decided on 2026-12-30 to go on, because the piece is better off than with Auto in every row. The limit of the
lasting check is now: **never worse than Auto on the same piece, and at most 2.0 dB**.

-16 LUFS instead of -18 was measured too, and missed limits on two pieces: louder songs meet the limiter more often.

## Not known yet

YouTube's number was never compared with the sound itself: the recorded answers have no sound with them. The app now does that. With the boost
on, it measures each song while it plays, and after half a minute or more of it a report says both numbers.

## Consequences

- In a report: `loudness: <id> is -22.4 LUFS, says <who>`, `boost: a song of -22.4 LUFS: held at +4.4dB for the whole song`, and at the end
  `boost: that song was heard at -22.1 LUFS over 201s; its level came from -22.4 LUFS`. If the last two are far apart, the reference is wrong.
- A song can now sound quieter than before: Auto brought its quiet parts up, and its first seconds.
- Talk is bit for bit as it was: without a level, not one step of the old path changed.
