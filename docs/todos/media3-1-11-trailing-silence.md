---
title: Media3 1.11 plays the silence at the end of an item
kind: todo
status: fixed 2026-12-24, soaked 2026-12-25 (only a check by Dewi on the phone is still owed)
updated: 2026-12-25
---

# Media3 1.11 plays the silence at the end of an item

Media3 1.11.1 shipped in v0.1.856 (2026-11-04) and was rolled back to 1.10.1 the next day. With skip-silence on,
the pauses inside an item are still cut, but the silence after the last sound is played in real time before the
item ends. `SilenceIsReallyCutTest` (CI instrumented tests) caught it on the push, the rerun and the nightly run:
the 24 s fixture (eight 1 s tones, 2 s gaps) ended at 8.5 s on 1.10.1 and at 10.5 s on 1.11.1; the position logs
show the last 2 s gap playing at 1x (22107 → 24009 ms over ~2 s). Media3's own `SilenceSkippingAudioProcessor`
constants are unchanged and the app uses its own `SilenceCuttingAudioProcessor`, so the difference is in how 1.11
ends the stream (the sink or renderer waiting for the stream's length, or playing what the cutter drops at end of
stream). The cause is below.

1.11.1 also moved `MediaExtractorCompat` to `androidx.media3:media3-inspector` (`androidx.media3.inspector`) and made
`ParsableByteArray` reads fail on the plain JVM (it reads `Build.FINGERPRINT`); the AVI framer and, since
2026-12-24, the frame-rate stamp copy bytes without that path (`takeInto`).

**Not filed upstream**: a throwaway probe on totum-api35 (plain ExoPlayer, Media3's own `skipSilenceEnabled`, the same
fixtures) ended at the same time on both versions (gaps.m4a 12024 → 12023 ms; gaps.mp3 12064 → 12555 ms), so the change
only shows with our own `SilenceCuttingAudioProcessor`: something it relies on at the end of the stream changed in 1.11.
That is ours to fix (start from the 1.11 notes: `FLAG_STRICT_DURATION` checked by renderers, `StreamMetadata`
`positionOffsetUs`, the 500 ms PCM buffer), not a Media3 bug report.

## The cause and the fix (2026-12-24)

None of those three. Media3 1.11 turned ExoPlayer's **dynamic scheduling** on by default (it was experimental and off in 1.10):
the player's work loop no longer wakes every 10 ms, it sleeps for as long as the renderers say nothing can progress. Once the last
audio is written, `MediaCodecAudioRenderer.getDurationToProgressUs` answers up to half of what the audio buffer holds, about
500 ms. Our `HeardClock` releases the last cut only when it is asked for the position in the last 100 ms of the stream
(`END_SLACK_US`). Asleep across that window, nobody asks; the renderer then ends, the player's standalone clock takes over, and it
walks through the cut at 1x. The upstream probe above was clean because Media3's own processor does not rely on being asked.

`silenceAwarePlayer` (`AudioChain.kt`) builds the service's player and the silence preview with
`experimentalSetDynamicSchedulingEnabled(false)`, the loop both have always had. `SilenceIsReallyCutTest` is the proof.

Also in 1.11: `DefaultAudioTrackBufferSizeProvider` ignores its minimum and maximum PCM lengths unless a multiplication factor is
set, so `SkipSilenceOutputBuffer` asks for its 1 s through `setTargetPcmBufferDurationUs`; it would have become 500 ms unnoticed.

And a `MediaSession` now refuses, off the player's thread, to say who is connected, what its extras are or which player it has
(`verifyApplicationThread` in ten of its getters, eight of them public), where 1.10 answered from any thread. Every call of ours
was traced on 2026-12-25 and is on the main thread; only a test asked from its own. Preflight check 20 holds the list of places
with the reason for each and fails on a new one, and `CastNewsIsToldOnTheMainThreadTest` holds the cast news, which starts on other
threads, to the main one.

`renovate.json` no longer skips 1.11.1.

## The soak (2026-12-25)

On GitHub's emulators, main at `0a424a34c` (1.10.1) against the branch at `9b0fe70ef` (1.11.1), our own media, no YouTube
([run](https://github.com/dewijones92/totum/actions/runs/51709534620); the tables are in pull request #104).

- Four passes of each build, turn about: starts, seeks, a weak and a lost link, pauses, the picture away and back, hand-overs with
  gapless on and off, silence cutting and speed. 0 of 111 numbers worse, and 0 in the old build against itself.
- An hour unattended for each: 13 rounds, no failed start, stall, crash or ANR. Memory ended at 277 MB before and 272 MB after.

Two things to know:

- **A new speed is heard about 0.14 s later** with silence skipping off. Media3 1.11 keeps 500 ms of sound ready where 1.10 kept
  363 ms, and what is already in that buffer plays at the old speed. The soak first showed this as a position 0.1 s behind at 2x. A
  trial of 10 minutes at 2x, twice for each build, against the frames Android's mixer had really taken
  ([run](https://github.com/dewijones92/totum/actions/runs/51720886212)), found the position right: from 15 s to 10 minutes both
  builds stayed within 24 ms and ran at 2.000 times. Media3's 500 ms is left as it is.
- **A slower first sound for H.264 video cannot be ruled out**: 587 ms before and 850 ms after in the middle, but the old build alone
  ran from 479 to 1364.

Not measured: YouTube, a phone's own decoders, Bluetooth, a real TV, sound as it is heard, and the picture against the sound at 2x.

**1.11.2 is left alone** (2026-12-25): it only corrects the reported position when one *offloaded* track follows another, and we never
turn offload on, so it does not touch us; there is no nextlib build for it, and 1.12.0 (at rc02) may cover both in one soak.

**Owed, Dewi on the phone**, with skip-silence on: a podcast to its very end, and a film with Dolby or DTS sound.
