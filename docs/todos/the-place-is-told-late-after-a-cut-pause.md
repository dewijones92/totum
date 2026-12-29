---
title: The place is told late after some cut pauses
kind: todo
status: open 2026-12-29 (cause found by reading, not proven by a test; no change yet)
updated: 2026-12-29
---

# The place is told late after some cut pauses

With skip silences on, the sound jumps over a pause at once, but the app sometimes hears of that jump much later. Until
then the progress bar walks through the pause while the next words are already playing.

## The numbers

`SilenceIsReallyCutTest` in the nightly run
[52494890287](https://github.com/dewijones92/totum/actions/runs/52494890287), first emulator job. The recording is eight
tones of 1 s, each with 2 s of silence after it, as a WAV file. The sound was cut perfectly: 8,030 ms for 8,000 ms of sound.

| Clock since the first look | Place the app was told | What was heard |
|---|---|---|
| 504 ms | 999 ms | the end of tone 1 |
| 1,009 ms | 1,500 ms | the middle of tone 2 (3,500 ms) |
| 2,012 ms | 2,502 ms | the middle of tone 3 (6,400 ms) |
| 2,513 ms | 6,949 ms | the end of tone 3: right again |

It happened again after the fourth tone (11,417 ms, then 15,832 ms). At the other pauses the jump was told in time, and in the
MP3 case of the same run at every pause.

The session told Android its place at 15.103 s and next at 18.115 s, which is Media3's own three-second round and not the
jump. The place it told then was right. So the player knew its place all along, and only the message about the jump was
missing.

## The cause, by reading

`HeardClock.position` works out what was cut and is not heard yet (`holdingUs`) and says that a cut was heard when that **got
less** since the last look. When the cutter takes a whole later pause out between the same two looks, one goes off and as much
comes on, so it does not get less. The place it returns has jumped all the same, but `releasedUs` stays 0, so
`HeardSilenceAudioSink` never calls `onSilenceSkipped`, ExoPlayer reports no jump, and the session and the app go on counting
from the old place until the next round.

A WAV file needs no decoding, so two seconds of silence are gone in one go. That fits it happening there and not with the MP3.

**Two effects, if this is right:** the bar and everything else that reads the app's place can be up to 3 s of clock behind; and
on a video that jump is not paid out in steps of 400 ms ([ADR 163](../adr/0163-a-long-silence-cut-on-a-video-is-paid-out-in-short-clock-jumps.md)),
because nothing was counted as owed.

## What was looked at

- Media3 1.11.1: `ExoPlayerImplInternal.updatePlaybackPositions`, `ExoPlayerImpl.handlePlaybackInfo`, `MediaCodecAudioRenderer`
  and `MediaSessionImpl`. Each passes a skip on once it is told of it.
- Our `HeardSilenceAudioSink`, `HeardClock`, `HeardCuts` and `SilenceCuttingAudioProcessor`.

## Next

1. A test in `HeardClockTest` that is red now: one cut is heard and another of the same length is made between two looks. The jump
   must be announced once.
2. The likely cure: compare what was **heard** to be cut (`skippedHeardUs`) with the last look, and not what is still held back.
   The flushes and the end of the stream lean on the same number, so all of `HeardClockTest` and
   `HeardSilenceAudioSinkTest` must stay green.
