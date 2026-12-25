---
title: Media3 1.11 plays the silence at the end of an item
kind: todo
status: fixed 2026-12-24 (a soak and a phone check still owed)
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
