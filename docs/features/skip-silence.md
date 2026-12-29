---
title: Skip-silence that actually skips
kind: feature
area: playback
status: shipped
updated: 2026-12-29
---

# Skip-silence that actually skips

**Ask (Dewi, 2026-09-25):** *"get silence skip as good as other apps such as pipepipe that actually
skip silences properly"*.

> 🐛 **It turned itself off on every restart. Fixed 2026-10-31.** Report 20261031T075258-0a131e26 (v0.1.779):
> *"I just restarted the app and weirdly skipped silences turned off by itself"*. The on/off choice lived only in
> `Media3PlaybackController` (`private var skipSilence = false`), never saved, while the speed beside it was. It is now
> kept in the same store as the speed (`PlaybackSpeedStore.skipSilence`, `SharedPrefsPlaybackSpeedStore`), read before
> every play and on connect (`saved choices on connect: 2.0x, skip-silence on`), and saved when you change it on talk.
> A song or a book chapter still never changes it (ADR 105). Test: `SkipSilenceSurvivesARestartTest` (device), seen red
> first with exactly the reported symptom.

## It did nothing, and said it was working

Measured before the fix with `SilenceIsReallyCutTest`: 24 seconds of media containing 8 seconds of
sound and 16 of silence.

| Case | Wall time with skip-silence on | Silence removed |
|---|---|---|
| Podcast | 23.8s | none |
| Podcast after a seek | 21.3s | none |
| Podcast at 2x | 12.4s | none |
| Video (the old speed-up path) | 20.7s | 3.3s of 16s |

The log meanwhile said `handling silence by REMOVE_SAMPLES`. The cause was a fight over one switch.
The service called `SilenceSkippingAudioProcessor.setEnabled(true)` directly, but `DefaultAudioSink`
re-applies **its own** skip-silence flag to the chain (`applySkipSilenceEnabled`) at every stream
start, seek, speed change and discontinuity. That flag is the player's `skipSilenceEnabled`, which
Totum never set, so the sink turned the processor back off before it heard anything.

The fix is to use the switch the player provides: the service now sets `player.skipSilenceEnabled`,
exactly as PipePipe does, and the sink applies it through the chain.

## What "properly" means: PipePipe's rule, measured

PipePipe is ExoPlayer **2.18.7** with `setSkipSilenceEnabled(true)`. Both skippers were run on the
JVM against the same synthetic speech (5 words of 250ms, 80ms gaps between words, then a pause).
This is ms of pause kept:

| Pause in the recording | PipePipe (2.18.7) | Media3 1.10 default (what Totum would have used) |
|---|---|---|
| ~100ms, between words | untouched | cut to 59ms, so speech sounds choppy |
| 300ms | 40ms | 103ms |
| 1s | 40ms | 243ms |
| 4s | 40ms | 840ms |

Media3 1.10's processor keeps 20% of every pause up to two seconds and fades the rest to 10%
volume, which is why it cannot match. Its "kept" length is also tied to its detection window, and
that window's length depends on the channel count: it sizes a byte buffer from a frame count, so
stereo engages at a quarter of the configured duration and mono at half.

So Totum has its own cutter, [`SilenceCutter`](../../core/sound/src/main/kotlin/com/dewijones92/totum/playback/SilenceCutter.kt),
with PipePipe's rule:

- A frame is quiet when every channel is at or below the **cut level**: an eighth of the recording's
  **speech level**, and never more than 1024. The speech level is the 80th percentile of the last
  twenty 20ms blocks that were at least twice the noise floor (the quietest of the last 250 20ms
  blocks that were not near-digital silence, about 5 seconds of ordinary audio). **It is PipePipe's rule normalised for loudness**: on a
  normally mastered recording the 1024 cap is what applies, exactly as in PipePipe; on a quieter one
  the same cut is made relative to its own speech, instead of deleting it.
- **Until any speech has been heard, only near-digital silence is cut**, so a quiet recording never
  loses its opening. The cost: room tone before the first word is left in. The level is learned
  afresh after a seek, a new item or turning skip-silence off and on, and kept across a speed
  change. The `cutting pauses` line says which.
- **Measured on real recordings** (six-minute excerpts of an audiobook, a comedy podcast with
  music and ambience throughout, and a TTS narration, decoded locally), with hiss added and the
  level turned down. Pause time removed, and speech energy kept:

  | Recording | Totum | A fixed 1024 (PipePipe) |
  |---|---|---|
  | Audiobook, as mastered | 94-97% removed, 1.0000 kept | 98% removed, 0.9999 kept |
  | Audiobook, 18 dB quieter | 84-98% removed, 0.9999 kept | 99% removed, **0.95 kept** |
  | Audiobook, 24 dB quieter | 95-98% removed (0% with heavy hiss), 0.9999 kept | 99% removed, **0.01 kept**: the recording is gone |
  | Comedy podcast, 18-24 dB quieter | 1.1s of 360s lost, 0.9999 kept | 170-310s lost |
  | TTS, as mastered / 24 dB quieter | 92-96% / 92-97% removed, 1.0000 kept | 96% / 99% removed, 0.09 kept at -24 dB |

  The one case left alone is a quiet recording with heavy hiss (24 dB down, hiss at sigma 30):
  turned up to full volume that hiss would sit above 1024, so PipePipe would not cut it either.
- **Every frame is judged half a second ahead** (2026-09-26). The cutter holds 500ms of audio
  and decides each frame with the lower of two cut levels: the level when the frame arrived, and
  the level after it has heard the next 500ms. Before this, for about 340ms after a loud moment (a
  cough, a clap, a music sting, a loud host) the level stayed where the loud moment put it and the
  start of *quiet* speech that followed was cut; and the last words of a quiet guest before a loud
  host went the same way. Measured on the real audiobook 24 dB down, speech lost:

  | Case | Without look-ahead | With it |
  |---|---|---|
  | In the 3s after an 80ms burst | 323ms | 51ms |
  | In the 3s after a 1s burst | 336ms | 53ms |
  | A quiet guest (-24 dB) after a loud host, 12 turns | 3807ms | 432ms |
  | The same guest at -30 dB | 5944ms | 1848ms |

  **The cost, and it is a choice:** quieter speech coming up also lowers the level for the pause in
  front of it, so on loudly mastered podcasts less of each pause goes. On five 3-minute excerpts of
  real BBC and YouTube speech as mastered, 54-63% of pause time is removed, against 67-73% without
  look-ahead and 96-97% for PipePipe's fixed 1024 (which on the same excerpts 18-24 dB quieter
  deletes 53-165 seconds of speech). Rules that tried to win the removal back were measured and
  dropped: lowering the level only on a 2x or 4x fall, and treating anything at the noise floor as
  pause, bought 0-3 points and gave back most of the speech gain. Recovering the removal is the
  job of the speech-detecting mode, which knows a pause from a word by what it is rather than how
  loud it is.
- **The alternative measured before look-ahead** was a second, fast-recovering level (the median
  of the last ten sound blocks, used when it falls below an eighth of the speech level): it brought
  the loss after a burst to about 50ms but judged breaths as speech, and pause removal on the loud
  audiobook fell from 94% to 76%.
- **A steady music bed** between the cut level and 1024 blocks the cut on a moderately quiet
  recording where a fixed 1024 would cut it (the audiobook 6 dB down under a 110 Hz bed at 900:
  nothing removed, against 11.3s for a fixed 1024). The unit test's bed was lowered from 900 to 600
  when this design went in; that is this limitation, not a fix.
- **How the design was arrived at**, because four earlier versions were wrong, each found by an
  adversarial review with a probe. A fixed 1024 deletes quiet speech outright. An eighth of the
  recent peak latched at 1024 after one loud click and deleted a quiet speaker for good (40ms kept of
  300s); so did a floor plus the maximum of recent loud blocks. A floor-based cap then under-cut clean
  masters (72% of pause time on the real audiobook, against PipePipe's 98%), and a quarter of the
  median over-cut quiet ambience. The fraction and the percentile were picked from the table above.
- A pause shorter than **150ms** is left exactly as it was, bit for bit.
- A longer pause becomes **40ms**: 20ms either side of the cut. Those 20ms fade to zero and back,
  so the join cannot click. PipePipe splices hard.

**The cutter runs before the boost**, so it judges the recording rather than the boosted
recording. The other way round, the boost lifts the hiss in every pause over the cut level and
nothing is cut: 119ms of 6000ms of hissy pauses, against all of them now. The chain type puts the
cutter first by construction (`SilenceCuttingAudioProcessorChain(cutter, after = [booster])`).

## Video: the picture follows the sound, when you hear it

PipePipe removes samples on video too. ExoPlayer adds every skipped frame to the clock, so the
picture follows the sound instead of desyncing. The "~6s of drift over 20s" that made Totum speed
through video pauses instead was measured under a wiring bug (the vararg chain constructor, which
reports zero skipped frames), so it was evidence about the bug, not about the mechanism.

Measured on the emulator with a video whose frames encode their own index, rendered into an
`ImageReader`:

| | Frames drawn | From the sound | From pauses already cut |
|---|---|---|---|
| Cut, clock moved when the cut was **made** (ExoPlayer and PipePipe) | 261 | 97 | 164, flashed through in ~0.4s |
| Cut, clock moved when the cut is **heard** (Totum) | 129 | 113 | about 1 per pause |

ExoPlayer counts a skip the moment the processor makes it, but the audio that precedes it is
still in the output buffer, 250-1000ms from the speaker. So the clock jumps early, and for the last
part of every sentence the picture races through the pause the audio has not reached yet.
[`HeardSilenceAudioSink`](../../core/playback/src/main/kotlin/com/dewijones92/totum/playback/HeardSilenceAudioSink.kt)
wraps the sink and releases each skip only once playback reaches the cut. It works out where that
is from the frames the cutter has output (`HeardCuts`) and from the timestamp of the first buffer
after each flush. The arithmetic is [`HeardClock`](../../core/playback/src/main/kotlin/com/dewijones92/totum/playback/HeardClock.kt),
pure Kotlin and tested on the JVM. Two details matter:

- **A speed change or a skip-silence toggle mid-item flushes the processors**, and a new cutter
  starts at zero skipped. The sink adds only the current count, so until the new stream is heard,
  the position would lose every pause cut so far and freeze for up to the buffer's length. Each flush
  now leaves a checkpoint holding the previous stretch's own cut ledger, so its cuts count exactly
  as they are heard, across any number of flushes (tapping speed twice used to lose them all: 12059ms
  became 4578ms). An empty stretch between two flushes inside one buffer does not overwrite the
  ledger. A seek carries nothing, because the old audio is thrown away.
- **The player is told when a cut is heard.** The sink reports a skip ~100ms after it is *made*,
  and the media session sends positions to the app only on events and every 3s, so the app's
  position (the scrubber, SponsorBlock's skip check, saved progress) lagged behind. The wrapper
  swallows the sink's early report and makes its own when the cut is heard.
- **The last cut of an item must be released before the audio ends.** ExoPlayer declares an item
  ended only when the position has reached its duration. The sink stops being asked for positions
  about 20ms before a trailing cut's release point would have been reached (heard 8299ms against a
  cut at 8300ms), so the clock never jumped, and the player walked the last pause on its own clock
  in real time: 2 seconds added to every item that ends in silence. Once the sink has been handed
  the last of the audio (`playToEndOfStream`), a cut is released up to 100ms early. Found because
  the boost's 5ms look-ahead tipped the race every time: 10.8s with it on, 8.6s off. The skip-silence speed-up path (`SilenceDetectingAudioProcessor`,
`SilenceStrategy`, `SilenceRacer`) is gone: there is one mechanism for both pillars again.

## A long cut on video is paid out in short jumps (2026-11-13, ADR 163)

Finding 129: on a video a long cut could stall the picture, 7.5 s of buffering at one position. The clock jumps by the
whole cut the moment it is heard, so the picture has to skip a pause's worth of video at once. While a video track is
selected, the heard clock now releases at most 400 ms per position read (`HeardClock.maxJumpUs`), the rest owed and paid
on the next reads, never backwards; the player is told each time. Audio-only is uncapped, and so is the end of a stream.
It is not yet proved on a phone that this stops the stall, so the first thing it adds is evidence: one `silence` line per
50 jumps or 30 s (and the first) with the cuts heard, their lengths, the jumps, how many left more to pay, and the video
frames dropped since the last line (`SilenceCutStats`, `SilenceVideoPresence`).

The cap alone made CI's picture test fail: while the clock owes part of a cut the picture follows the lagging clock and
draws frames of the pause that was cut. So the sink tells `SilenceVideoPresence` what is owed, and the video renderer
(`SilenceCutPauseVideoRenderer`, built in `silenceAwareRenderers`) drops a decoded frame that falls before the end of the
cut (30 ms tolerance, never the last frame) instead of drawing it (`SilenceCutPauseFrames`). Whether the capped clock stops
the stall is still open; the renderer repeats Media3's default video renderer settings (read against 1.11.1), so read it again on
a Media3 bump. Details and what was tried: ADR 163.

The end of a stream needs the clock to be asked for the position in its last 100 ms, so `silenceAwarePlayer` keeps ExoPlayer's
fixed 10 ms work loop. Media3 1.11 sleeps longer by default, and then the last pause plays in full
([why](../todos/media3-1-11-trailing-silence.md)).

## A cut must not starve the speaker

Removing a two-second pause means the decoder has to produce two seconds of audio to replace it,
while the output buffer drains. On the emulator it decoded about 5x faster than real time, so a
2s pause took ~400ms to refill, and a 363ms buffer ran dry: `audio underrun` at almost every cut,
heard as a break in the sound. PipePipe has the same default buffer and so the same break.

With skip-silence on, the output buffer is **1 second**
([`SkipSilenceOutputBuffer`](../../core/playback/src/main/kotlin/com/dewijones92/totum/playback/SkipSilenceOutputBuffer.kt)),
which covers pauses up to about five seconds at that decode speed. With it off, the default
buffer is used, because a bigger buffer delays a speed or boost change by the same amount. The
size is chosen when an audio track is created, so switching skip-silence on in the middle of an
item gets the bigger buffer from the next item.

## Proving it in the wild

| Line | Says |
|---|---|
| `skip-silence -> true (player now true)` and `the player's skip-silence is now true` | the setting reached the player and the player took it |
| `sink applied skip-silence=true` | the sink applied it to the chain, the step that used to undo it |
| `audio output buffer 1000ms (skip-silence=true)` | the output buffer that was chosen |
| `cutting pauses over 150ms to 40ms (rate=… ch=…, …; keeping level 999)` or `… learning the level afresh` | the cutter is active for this stream, and whether it kept what it had learned |
| `cut pause #1 (removed 1960ms; 1s removed so far)` | first cut, then every 100th |
| `cut #1 heard 1036ms into the stream: clock moved on 1960ms when it was heard, not when it was cut` | the clock correction is working |
| `this stretch: cut 8 pause(s), removed 15687ms from 24000ms of audio` | per stream, at every seek or item change |
| `no pause long enough to cut in 60s of audio (cut level 175, noise floor 250, speech peak 1400)` | why nothing is happening: the recording's pauses sit above the cut level |
| `audio underrun #n at …ms: the output ran dry` | a break in the sound, for any reason |
| vital `silence.cut` | pauses and seconds removed so far |
| `item-end <id> reason=ended … last 9780ms of media took 5048ms playing …: jumped 4732ms \| skipSilence=true …` | how much sooner than real time an item finished, and why it might have; the last five are kept in the vital `playback.lastEnds`. A trailing silence is cut like any other pause, so the clock jumps at the very end. See [queue-items-feel-early](../todos/queue-items-feel-early.md) |

## Tests

| Level | Test | Claim |
|---|---|---|
| JVM | `ItemEndWatchTest` (8) | the item-end line: real-time play reports no jump, a trailing cut shows as media passing faster than it was heard, speed is not mistaken for a jump, paused time is not counted, an item left early says so, SponsorBlock seeks near the end are counted, an unknown duration never starts the tail, and five ends are kept |
| JVM | `HeardSilenceAudioSinkTest` (10) | on a video a 7 s pause is released as jumps of at most 400 ms (seen red first at one 6,960 ms jump), with no video it is still one jump, each capped jump is announced, and the renderer is told what is still owed (zero once paid, never on audio-only, zero after a seek); and a seek or a new item learns the cut level again, a speed change keeps it; the wrapper's wiring through a scripted inner sink and the real cutter: the sink's early skip report is swallowed and the player told once when the cut is heard; one, two or three flushes in a row give the same position; after `playToEndOfStream` the last cut counts. Each fails when its piece of wiring is removed |
| JVM | `HeardClockTest` (20) | the cap pays a heard cut out over several reads, never backwards, the whole cut arrives, the cut is reported once, a seek forgets what was owed, and the end of the stream pays the rest; and also:  a flush straight after a seek back does not count cuts from where playback used to be; a cut already announced is not announced again after a flush; a flush noticed before the stream restarts is not stranded; a cut carried across a flush is announced when heard; two flushes before either is heard count each stretch's cuts separately; at the end a cut in the last moments is released and one further ahead is not; a cut made but not heard does not move the clock; it moves and is announced once when heard; never backwards; a mid-item flush carries the cut silence until the new stream is heard, never past its start; a seek carries nothing. Mutation-checked: dropping the carry fails two tests, the stock early clock fails one |
| JVM | `SilenceCutPauseFramesTest` (6) | a frame in the owed cut is dropped, one at or after its end is drawn, one within the 30 ms late tolerance is drawn, nothing is dropped when nothing is owed, the last frame is never dropped |
| Device | `SilenceIsReallyCutTest` (picture case) | the picture stays with the sound: no cut pause is played, the pauses do not get worse from the first to the last, and the player's own count says that it left out the frames of the pauses. The 24 runs that CI had recorded are right by it, the three that the share had called red among them |
| JVM | `PictureWithTheSoundTest` (11) | what the picture case judges by: a quick and a slow machine are right, a picture that plays one pause or all of them, one that loses more at each pause, and a player that leaves out nothing are wrong; the end of a pause may be drawn when the player says that its output ran dry, and a played pause is wrong even then; what was left out of an earlier film does not count |
| JVM | `SilenceCutStatsTest` (5) | the first release is reported, then every few or after a time, a line carries cut and jump lengths, the remainder count and the dropped frames since the last line, a window starts again |
| JVM | `BoostAndSkipSilenceTogetherTest` | Media3's real processors in the chain's order, boost on, speech peaking at 3000 with hiss at 300 in its pauses: they are all cut. With the boost first (the committed-before wiring), 119ms of 6000ms |
| JVM | `SilenceCutterTest` (23) | a matrix of quiet recordings (600-3000 peak, Gaussian hiss) after nothing, a click, a cough or 5s of music keeps at least 99% of its speech energy, and has at least 70% of its pause time removed wherever the hiss is 26 dB or more under the speech (fails with the round-3 latch); a quiet recording is cut the way PipePipe would cut it turned up to full volume, and hiss that would sit over 1024 is kept; a music bed well under the speech is cut; a quiet recording that talks straight away keeps its opening; a long cut is not reported as nothing to cut; quiet speech that follows 5s of loud music or one loud click at the start of a stream loses at most its opening word (the mid-stream case is the trade-off above); quiet speech (peaking at 197) is never cut away; a quiet recording with hiss (1000/120) still has its pauses cut; a normally mastered one (20000/800) is cut as PipePipe cuts it; pauses louder than 1024 are kept as PipePipe keeps them; pauses under 150ms untouched; every longer pause becomes 40ms; the sound either side is bit-exact; the join fades to near zero; the skipped count equals exactly what was removed; the same output in any chunk size; stereo is a pause only when both channels are quiet; 1025 is never a pause; a cut counts only once playback reaches it, and keeps counting while a long pause is still being cut; trailing pauses. Mutation-checked: removing the fade fails one test, miscounting skipped frames fails another |
| JVM | `SpeechModelTest` (6, incl. the filter bank being the windowed DFT the FFT replaces) | the Kotlin network gives ONNX Runtime's answers within 0.0001 over 64 chunks (synthetic tones, noise, silence, real speech); speech is told from silence; reset forgets; a wrong-sized chunk and a foreign file are refused. Mutation-checked: swapped LSTM gates, zero padding, and dropped context each fail it |
| JVM | `SmartCutTest` (15) | plus: with dense gaps not-speech is withheld rather than guessed, a detector started mid-speech does not call it not-speech, occasional gaps leave Smart working (together these pin the warm-up to 3-12 chunks), and the withheld count counts only would-be not-speech; switched on while audio is flowing it judges what follows (the review's mutant, ignoring the offset, judged 0 frames); a replaced track does no more work; until the detector answers a frame is cut exactly as Standard; a detector on its own thread reaches the same verdicts as inline; a chunk that arrives after its frames were decided is not modelled |
| JVM | `SmartCutTest` (first 6) | the track says speech in speech and not in hiss, will not guess ahead of what it has heard, reads audio at 48 kHz as it does at 16 kHz; Smart cuts a noisy pause Standard must keep, never cuts a loud stretch that is not speech, and switched on after the cutter was made cuts the same as from the start (red at 0ms vs 1124ms before the fix) |
| JVM, opt-in | `RealSpeechSmartTest` (6) | on the LibriVox clip: 75%+ of pause time as mastered, 85%+ at 18 dB down, never less than Standard at any level, a quiet guest keeps their words (fails at 956ms lost if the detector is ignored), the noisy demo clip saves 1.5x Standard's time, and a minute of audio is processed in well under 15s |
| JVM | `LookAheadCutTest` (4) | a quiet guest (700) after a loud host (14000) keeps the start of every turn, and before one keeps the end, within 60ms; a cough in a quiet recording does not cut the words after it; the pauses are still cut. Three fail with the look-ahead off (1051-1303ms lost), and "keeps the end" fails when only the level ahead is used (1362ms) |
| Device | `SilenceIsReallyCutTest` (9) | WAV, MP3 and stereo AAC podcasts, after a seek, at 2x, a video, and a video whose drawn frames are checked against the sound; a quiet podcast with the boost on is still cut. Time a notification's sound holds the player back is not counted (`SoundInterruptions`), and one case sounds one on purpose: the app's own 21:00 reminder had failed two CI runs that way. That case lasts 30 s, has more talk than pauses and waits until the player has heard of the sound. On a slow machine the playback thread takes in sound without a break until its output is full, and with mostly pauses it was never full: it heard of the sound 8 s later, when all was over (CI, 2026-12-29). Every case is judged by the player's own count of the silence it took out (`SilenceTakenOut`): at most half a pause of it may be left in, which a slow machine cannot change. No count is a failure. The clock only has to show less than the recording lasts. It is left out only when the player itself says that its output ran dry in that run, never because a run was slow; the message says which rule decided. The output has to hold a second of sound, which is what keeps the cuts from breaking it up (a 250ms buffer broke it at 4-5 points). Until 29 Dec 2026 it judged the clock and counted every time the output ran dry, so a slow emulator was red five times though every pause was cut (once with five dropouts about 815 ms apart, and 10,527 ms where 10,000 were allowed). Underruns are still in its log. The case with a picture has a rule of its own (`PictureWithTheSound`): at most 7 of a pause's 30 frames are drawn, and at most half of them when the player says that its output ran dry (an emulator slowed on purpose drew the last 10 of one pause, 2026-12-29). Red on the old code at every case (table above), and red with the cutting switched off |
| JVM | `SilenceTakenOutTest` (5) | the measuring part of that test, with made-up lines: a change of speed adds up, what was cut before a seek or in an earlier item does not make up for a pause left in, and a player that cut nothing counts as nothing |

## Two modes: Standard and Smart (2026-09-26)

Dewi chose, from a written comparison: a neural voice detector (Silero VAD), a test clip built in
plus the live item, and **Smart as the default**. Settings → *Skip silence* has the choice and a
*Hear the difference* card; the mode applies at once, to whatever is playing too, because the
processor attaches or detaches the speech track on the live cutter without dropping the half second
it holds.

- **Standard** is everything above: loudness only, judged half a second ahead.
- **Smart** is Standard's cut **plus**, wherever the detector hears no speech, cutting up to a
  quarter of the speech level (Standard stops at an eighth, capped at 1024). A frame the detector
  calls speech, or cannot judge yet, is decided exactly as Standard would, so Smart can only take
  out more, never touch a word Standard keeps. Measured before settling this: "never cut anything
  called speech" removed 21-46% of pause time, because the detector's verdict lingers through short
  gaps; the union removes more than Standard everywhere.

| On real speech | Standard | Smart | PipePipe (fixed 1024) |
|---|---|---|---|
| Pause time removed, as mastered (five recordings + the LibriVox clip) | 54-70% | 73-81% | 96-97% |
| Pause time removed, 18 dB down with hiss | 80-96% | 91-97% | 99% |
| Speech energy lost | under 0.02% | under 0.06% | 0.05% as mastered, 7-71% at 18 dB down |
| The LibriVox clip with room noise (the demo) | saves 6.3s on the JVM, 6.8s on the phone | saves 11.2s on the JVM (11.4s on the phone before the warm start) | |

The first three rows were measured before new tracks started in warm-up (below), on five local
recordings that were deleted afterwards and cannot be re-run. On the committed LibriVox clip, with
the warm start, Smart removes 77% of pause time as mastered (79% without it), 84% at 12 dB down,
89% at 18 dB down (91%), 80% at 24 dB down and 97% at 30 dB down, with the same speech energy
lost: each start or seek gives up about 190 ms of Smart's extra cutting.

**The detector, and why it is plain Kotlin.** Silero VAD v6.2.3 (MIT, 16 kHz model): a 256-point
filter bank, four 3-tap convolutions, one LSTM cell of 128, a sigmoid. ONNX Runtime 1.30's arm64
library alone is 33 MB (about 12 MB compressed), roughly twice the size budget that was agreed, so
`SpeechModel` runs the network itself from a 1.24 MB weight file (`silero_vad.bin` in `:core:sound`'s Java resources, one copy for the phone and the Pi,
exported once from the `.onnx`). A numpy transcription matched ONNX Runtime to 0.0000024 over all
1,875 chunks of the clip, and `SpeechModelTest` pins the Kotlin version to ONNX Runtime's own
outputs within 0.0001 on every commit. About 160x real time on a laptop JVM (200 us per 32 ms chunk). `SpeechTrack` feeds it:
mono downmix, a 15-tap low-pass and linear resampling to 16 kHz, 512-sample chunks with 64 of
context, hysteresis (speech from 0.5, until below 0.35), and one chunk of guard either side of a
word. The cutter's half-second look-ahead is what lets the verdict arrive before a frame is
decided. The licence is in `app/src/main/assets/licenses/MIT-SileroVAD.txt`.

**Off the audio thread.** The first device run put the model on the audio thread and the sound
broke up after cuts: the audio thread races through the silence it has just removed, and doing the
filtering, resampling and model there made that catch-up late. Now the audio thread only stores one
number per frame and hands over blocks of 2,048; a single low-priority `speech-detector` thread
resamples, runs the model, and publishes each verdict. A frame whose verdict is not back yet is cut as
Standard would cut it, and a chunk whose frames have already been decided is not modelled at all
(counted as `dropped behind`), so a slow device loses only the extra cutting, never the sound. The
model measured 0.4-3.2 ms per 32 ms chunk on the emulator (`us each` in the report); 200 us on a
laptop JVM after replacing the filter bank with an FFT (the model's filter bank is exactly a
periodic-Hann-windowed DFT, which `SpeechModelTest` checks) and restructuring the first convolution.
On the emulator, with it that starved (a gigabyte of swap), the device suite failed 0, 4 and 2 of 8
tests in Standard and 1, 2 and 0 in Smart: indistinguishable, where the first, on-thread version
failed 3 and 3 while Standard passed.

**Found on the device, not by the JVM tests:** Smart first cut exactly what Standard cut on the
phone. The JVM tests handed the speech track to the cutter's constructor; the app attaches it
afterwards, and a lambda property inside the cutter read the constructor parameter (null) instead
of the property. The report's new line, `smart judged N frames speech, M not, K not yet known; X
cut beyond standard`, said `0 frames` and gave it away. `SmartCutTest` now attaches it the way the
app does.

**Proving it in the wild:** the `silence` log says `cutting as smart (listening for speech ...)` or
`cutting as standard`, `mode -> …` on every change, `speech model loaded in Nms` (or a warning, and
Standard until it loads), and every stretch reports how many 32 ms chunks were speech and how many
frames Smart cut beyond Standard. `settings.silenceMode` is in every report's state block.

### On real speech, in CI

`…playback.audioquality.*` measures the cutter (and the boost) on a committed public-domain clip:
60 seconds of *How the Camel Got His Hump* from LibriVox's dramatic reading of Kipling's *Just So
Stories* (archive.org `justsostories_1602_librivox`, Public Domain Mark), 4:30-5:30, several
readers 10 dB apart, 33 pauses, mono Ogg Opus at 32 kb/s (232 KB), in
`core/playback/src/main/res/raw/silence_test_clip.ogg` so the Settings preview can play the same
file. Measured on it with the look-ahead: 70% of pause time removed as mastered, 80% at 18 dB down
with hiss, 96% at 30 dB down, with under 0.1% of speech energy lost in every case; at 24 dB down
with heavy hiss only 39%, because the hiss peaks sit at the cut level (no words lost). That last
case is what speech detection is meant to fix. The suite runs only when this area changes, in its
own workflow; see `docs/tests/_index.md`.

### Honest caveats

- A pause whose hiss would sit above 1024 with the recording turned up to full volume is left in,
  and so is room tone before the first word. A music bed with its own dynamics can count as speech
  and keep pauses in (5-15% removed in a probe, against 99% for a fixed 1024); whether a pause under
  a music bed should be cut at all is a judgement, not a bug.
- Extremely quiet speech with no hiss at all (peaks around 110, 42 dB down) sits near the lowest
  cut level of 32 and loses about 3.5s per minute.
- Hiss that hovers near the cut level can end a cut early, so a long pause may come out as two or
  three pieces with 40ms fades between them. PipePipe does the same near 1024.
- A video pause is released as a jump in the clock. Frames more than 500ms late make the decoder
  drop to the previous keyframe and decode forward, so on a stream with keyframes seconds apart a
  long pause may show as a short freeze of the picture. The test video has a keyframe every second;
  real YouTube streams have not been measured.
- Pauses much longer than about five seconds can still make the sound break briefly on a slow
  device, while the decoder catches up. That break is logged as an underrun.
- **Smart needs a moment after every start or seek.** The sink fills its 1s output buffer in a
  burst, faster than the speech detector can answer, so those first frames get no verdict and are
  cut as Standard would cut them (a review probe: a 2s burst at 48 kHz had no verdicts at all).
  The table's Smart figures come from tests that answer instantly, so they are an upper bound for a
  device; the report's `not yet known` count says how much of a stretch went unjudged.
- **Smart's extra cut is not capped.** It cuts anything the detector calls non-speech up to a
  quarter of the speech level, so a quiet music bed, intro or video ambience about 12 dB under the
  voice goes in a pause. That is the agreed rule; Standard is the choice for content where it
  should stay.
- After chunks were skipped as too late, and at the start of every new track (a seek, a new item,
  switching Smart on), the detector keeps running but its "not speech" verdicts are withheld for six
  chunks, about 190 ms, so those frames are cut as Standard would cut them; "speech" is acted on at
  once. Resetting the detector's memory after a gap was tried and measured worse (a cold start calls
  the first chunks of a word non-speech). The tests pin the length to 3-12 chunks: dense gaps must
  withhold rather than guess (9 frames of speech came back as not-speech with none), a detector
  started mid-speech must not call the speech around it not-speech (21 frames with no warm start, 3
  with a warm-up of 2), and occasional gaps must leave Smart still telling pauses from speech (a
  warm-up of 13 or more fails it). Six sits inside that window; it is not a measured optimum.
  **What is left:** a review probe of 58 drop patterns found 4 in which 3-4 frames (30-40 ms) still
  flipped 10-25 chunks after a gap, because the detector's memory takes 0.6-0.8 s to catch up; too
  short on their own to make a 150 ms cut, but not proven harmless. The report gives
  `N not-speech withheld while warming up after a start or a gap` (counted in chunks); the frames of
  those chunks show up among the `not yet known` frames rather than on top of them.
  A replaced track (a seek, a new
  item, a mode change) stops using the detector's thread at once; a failed model load is retried a
  minute later rather than never.
- The half second of look-ahead has edges. At a speed change, a skip-silence toggle or an item
  boundary the processor is drained, so the frames still held are judged without the audio after
  them, as before look-ahead; such a change also takes about 500ms longer to be heard. A sink flush
  that is not a seek (a stalled output being reset) now drops up to 500ms of held sound rather than
  held silence. All rare, none measured on a device.
- How it sounds is not verified by ear from here. What is measured is the timing, the join, the
  picture and the underruns.
