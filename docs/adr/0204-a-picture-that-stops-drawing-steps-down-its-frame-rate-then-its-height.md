---
title: A picture that stops drawing steps down, frame rate first and then height, on the phone and on the Pi
kind: adr
status: accepted
updated: 2026-12-17
---

# 204. A picture that stops drawing steps down, frame rate first and then height, on the phone and on the Pi

- Status: Accepted
- Date: 2026-12-02
- Builds on: [ADR 139](0139-the-decoder-and-the-screen-are-told-the-frame-rate.md) (the decoder is told the rate),
  [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (nothing runs per frame),
  [ADR 179](0179-a-silent-cast-moves-to-the-next-codec-and-an-unmeasured-tv-gets-h264-first.md) (the cast step-down)
- Corrects: [ADR 194](0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md)
  (streaming does not use `usable`)
- Dewi approved the behaviour on 2 December 2026 ("1 yes"). The shape below, the 10 s window, the no-frames-and-no-drops
  guard and the manual-pick rule were chosen by the builder.

## Context

Diagnostics report `20261202T102316-f98719b3` (Pixel 7): an AV1 1080p60 video on the hardware decoder
(`c2.google.av1.decoder`) at speed 2.0 with Skip silences on drew **nothing** while the sound played:
`rendered=0 droppedLate=1430` in every 30 s window. Frame rate times speed (60 x 2 = 120 decoded a second, less the silence
cuts) is more than that decoder delivers, and nothing in Totum reacted: the picture stayed black until the person gave up.
The only step-down in the app was the cast's (`CastStallJudge`, buffering based, ADR 179), which a phone playing on
itself never reaches.

## Decision

**One rule, judged in one place, applied through one ceiling.**

- **The judge** is `PictureStallJudge` in `:core:cast` (pure JVM, shared by the phone and the Pi's `:cli`). It is fed a
  sample on a clock (never per frame or per UI tick, ADR 61) and answers one `Kind`: `NOT_WATCHING`, `NOT_PLAYING`,
  `BUFFERING`, `MOVING`, `WAITING`, `NOTHING_TO_DRAW`, `GAVE_UP` or `STEP_DOWN`, with the idle time and a sentence saying
  why. It steps down after `WINDOW_MS` (10 s) with sound playing and no new frame while the decoder keeps dropping. A phone
  sample carries the renderer's `rendered` and `droppedLate`; a Pi sample (which has no frame counters) is judged on the
  playing position not moving. Dropping nothing and drawing nothing (a still image) is `NOTHING_TO_DRAW`, never a step.
  After a step `handled(stepped = true)` re-baselines; `handled(false)` (nothing lower) makes the next answers `GAVE_UP`
  until the picture moves, so it asks once and does not nag.
- **The ceiling** is `PictureCeiling(height, fps)` in `:core:domain`, with `PictureLadder.stepDown(offered, playing,
  held)` the one function that picks the next one: the highest strictly lower frame rate at the same height if the ladder
  offers one, otherwise the next lower height (keeping the frame-rate cap), otherwise null (the lowest rung: never go
  below it). `PictureCeiling.admits` is the one filter.
- **The ladders carry the lower frame rates.** A `VideoQuality` is still one per height, but gains `fps` and
  `lowerFrameRates` (the same height at lower rates, from yt-dlp's `fps` and from the signed-in client's formats);
  `CastRung` gains `fps`. The wire line of the phone's cast ladder carries it (`CastLadderLines`, which still reads the
  old three-field lines).
- **On the phone**, `PictureWatch` (in the playback service, which owns the player) samples every 2 s and asks the judge.
  A step is a custom session command to the app's controller (`ACTION_PICTURE_STALLED`, the way
  `ACTION_SCREEN_WANTS_AN_ITEM` already travels), which `PictureStallStepper` answers through
  `VideoPlaybackLauncher.stepPictureDown`: the launcher holds a `PictureCeiling` **per video** (a bounded map of 200), asks
  `PictureLadder.stepDown`, and replays through the same `playQuality` as a manual quality pick, from where it is. The app
  replies `ACTION_PICTURE_HANDLED` (stepped or not) and the judge re-baselines or gives up. `StreamChoices.qualityFrom`
  takes the ceiling as a third argument and picks within **min(cap, ceiling)**; it never writes `StreamChoices.height`, so
  the Settings cap and the height you chose by hand are untouched, and the next video opens at its best.
- **A picture picked by hand lifts the ceiling for that video** (`selectQuality` removes it): a deliberate pick is the
  person's word and the judge will step from it again if it stalls again. Out of scope and unchanged: a manual pick
  respecting the network cap.
- **On the Pi**, `TargetDeck.watchLocked` asks the same judge (a `showsPicture` flag keeps a sound-only target out), and a
  step calls `TargetPlayer.stepPictureDown`: `ChromecastPlayer` asks `PiStreams.stepDown`, which calls
  `CastStreamServer.stepDown` (the ceiling is held in the server per item, kept across a reload, forgotten by a fresh
  play), then replays the last `PlayRequest` from the current position. `CastRungs.choose` takes the same ceiling, so the
  cast and the phone use the one function. The Pi's ladder (`HomeDownloads`) now includes the lower frame rates; it still
  does not offer other codecs (unchanged). The replay reuses ladder addresses already held, so it adds no YouTube call and
  needs no new use of the politeness gate (hard stop 4).
- **The person is told** through the one notice seam: `QueueNotice.PictureSteppedDown(rungText)`, shown by
  `QueueNoticeToasts.noticeMessage` from `notice_picture_stepped_down` ("📉 The picture kept freezing while the sound
  played, so this video now plays at 1080p30"). The Pi sets the TV's strip notice with the same words.
- **Not unified, on purpose:** `CastStallJudge` (the CastPlayer's buffering based judge) stays. It answers a different
  question (is the TV buffering) with different inputs.

### A slideshow steps down too: the drop-ratio trigger (amended 2026-12-03, Dewi: "yes")

The first trigger only fires when the picture draws **nothing**. On the emulator on 2 December a 4K60 VP9 video at 2x with
Skip silences drew about 8 frames a second against about 50 dropped: a slideshow, which still draws a frame now and then, so
the judge said `MOVING` every time and never stepped. The second trigger, in the same judge:

- **Rule.** While playing, not buffering, with a picture shown and watched, the judge steps down when the decoder drops
  more than **85%** of the frames it handled over a **10 s** window: `droppedLate / (rendered + droppedLate)`, from the
  deltas between the window's first and last sample. `DROPPED_PERCENT_LIMIT` is 85 and the compare is on integers
  (`dropped * 100 > frames * 85`), so exactly 85% does not step and 86% does.
- **How `skipped` was separated.** Media3's `DecoderCounters` keeps `droppedBufferCount` (what `droppedLate` reads) and
  `skippedOutputBufferCount` (what `skipped` reads) as separate counters. Only `droppedLate` is the numerator and only
  `rendered + droppedLate` the denominator; `skipped` is never added to either, so it is excluded by construction. It is
  carried in the sample and printed in the verdict line (`skipped=N (skipped frames are not counted as drops)`) so a report
  shows it. **Not confirmed on a device which of the two counters Skip silences' cuts land in**; if cuts count as skipped,
  they cannot trip this trigger, and if they count as dropped they can. The report line says which, once a phone sends one.
- **Windows are tumbling, not sliding.** A window starts at the baseline and every time it has run for 10 s it is judged and a
  new one starts from that sample. A brief burst inside an otherwise healthy 10 s does not step (the ratio is over the whole
  window). A window with fewer than `MIN_WINDOW_FRAMES` (20) frames is ignored, and a negative delta (a replaced decoder
  after a seek or a replay) restarts the window without judging it.
- **Guards unchanged.** `BUFFERING`, `NOT_WATCHING`, `NOT_PLAYING` and `NOTHING_TO_DRAW` answer before the window is
  looked at, and seconds spent buffering never count toward a window. *(Superseded the same day: this version retaked the
  baseline after any block, which made a brief buffering throw the window away. A brief buffering now pauses it; see
  "Brief buffering pauses the window" below.)*
- **One step per window, never below the lowest rung.** The no-frames trigger takes precedence when it says `STEP_DOWN` or
  `GAVE_UP`. After a drop-ratio step `handled(true)` re-baselines, so the next step needs a fresh window of the new stream;
  `handled(false)` (nothing lower) makes the next over-limit window answer `GAVE_UP` ("already at the lowest rung and the
  decoder still drops N%"), once per run of over-limit windows, and a window back under the limit re-arms it.
- **Phone only.** The Pi has no frame counters (its samples carry no `rendered`), so `judgePosition` is still the only rule
  there and a slideshow on a cast target is not caught by this trigger. A Pi equivalent would need the receiver to report
  dropped frames; not built.
- **Logs.** `dewidebug picture judge for <id> says <KIND>: <why> [dropRatio=0.93 limit=85% speed= skipSilence= decoder=]`, now
  also on every window that dropped at least half its frames, even when the kind has not changed, so a slideshow that stays
  below the limit is visible in a report. `why` carries `dropped= rendered= of N frames in Mms, skipped=`.
- **Evidence.** One emulator observation (4K60 VP9, 2x, Skip silences: about 8 fps drawn against about 50 dropped, `MOVING`
  every time). The 85% limit and the 10 s window were chosen from that and from the first trigger's window, not measured on
  the Pixel 7; the real ratio on a phone, and what Skip silences does to the two counters, are open.

### Brief buffering pauses the window, it does not reset it (amended 2026-12-03, after a real-device trace)

**Finding.** The emulator, 3 December 2026, 05:27 to 05:29: a 4K60 VP9 video at 2x with Skip silences on. Over about 90 s
`rendered` went 336 to 487 and `droppedLate` 4930 to 6828, so about 93% of the frames the decoder handled were dropped, well
over the 85% limit, and the judge **never stepped**. Its verdicts cycled `WAITING`, `MOVING`, `BUFFERING`, `WAITING` every few
seconds and `dropRatio=n/a` was logged on every line. A starved pipeline briefly enters `BUFFERING` every 5 to 10 s (the
longest blip in that trace was about 4 s), and every `BUFFERING` verdict retook the baseline, so neither the 10 s slideshow
window nor the 10 s no-frames count could ever finish. The Pixel 7 report (AV1 1080p60 at 2x, `rendered=0`) is the same shape
and would flap the same way. This defeated **both** triggers, so the fix is in the judge's clock, not in either trigger.

**The rule, as built.**

- **Buffering pauses the clock.** While a window is running, the first `BUFFERING` sample starts a pause: the judge notes the
  time and the `rendered`, `droppedLate` and `skipped` counters. Further `BUFFERING` samples change nothing. On the first
  sample that is no longer blocked, the pause ends: the window's start, and the time of the last drawn frame, move later by
  the time from the first buffering sample to this one, and the window's frame counters, the last-seen `rendered` and the
  drops-at-last-frame move on by what the counters grew over the same stretch. Time spent buffering is therefore not counted
  toward the 10 s, and frames counted during it (including the catch-up drops as the decoder resumes) are ignored. The window
  then carries on from where it stopped and still needs a full 10 s of playing time. Both triggers use the same clock, so one
  change serves both, and the Pi's position-frozen rule gets it too.
- **Reset, never pause, for a real reason.** The window is thrown away, and the next sample that is not blocked starts a fresh
  one needing a full 10 s, when: the person pauses (`NOT_PLAYING`), the picture is no longer watched or has no video
  (`NOT_WATCHING`), the item changes or the person seeks (`reset()`; `PictureWatch` calls it on a new media id and on a
  `Player.DISCONTINUITY_REASON_SEEK`), a step has just been taken (`handled(stepped = true)`, unchanged), the decoder's counters
  went backwards across the pause (a replaced decoder), or the buffering lasts **longer than `BUFFERING_RESET_MS` = 15 s**
  continuously. The cap is checked on every buffering sample (time since the first one) and again on the sample that ends the
  pause, so a sparse sampler cannot sneak a long stall through. Exactly 15 s is still a pause; 15.001 s is a reset.
- **Why 15 s.** One and a half windows. The longest blip in the trace was about 4 s, so 15 s leaves ample room for a starved
  pipeline's blips, while a stall that long is the network (or a person who has gone away) rather than a decoder falling
  behind, and a window stretched over more than 15 s of stall would judge two different situations as one. It is a judgement
  from one trace, not a measurement across phones; the constant is public so a later report can move it.
- **Unchanged.** One step per window, never below the lowest rung, `GAVE_UP` once, `NOTHING_TO_DRAW`, `MIN_WINDOW_FRAMES`, the 85%
  compare and the 10 s window. A pause does not clear `GAVE_UP` (only `reset()` and a moving picture do, as before).
- **`PictureWatch` passes `buffering` only when the player wants to play** (`playbackState == BUFFERING && playWhenReady`), so a
  person who pauses while the player is buffering gets `NOT_PLAYING` (a reset) instead of a pause that could outlast them.
- **Logs.** A `Verdict` now carries `windowNote`, and `PictureWatch` writes a line whenever it is set, appended after the
  usual line as ` | <note>`: `window paused: buffering began after Xms of the 10000ms window (cap 15000ms)` once at the start of
  a buffering, `window resumed after Nms of buffering, Mms paused in this window so far (ignored while buffering:
  rendered= droppedLate= skipped=)` once at its end, and `window reset: <reason>` (not playing, not watched, buffering over the
  cap, decoder replaced). `PictureWatch` writes `dewidebug picture window reset: a new item (<id>)` and `… a seek from Xms to
  Yms` for the two resets the judge cannot see. These replace the `BUFFERING` and `WAITING` lines a flapping stream used to
  write separately, so a stream that buffers every 6 s writes two lines per blip, not three, and never one per frame.
- **Evidence and limits.** One trace, from the emulator, replayed in `PictureStallJudgeTest` as 6 s playing and 1 s buffering
  at 93% drops (steps once, at 10 to 13 s) and 70% (never steps). Not run on a phone or the emulator since the change.

### What a report now says

- `[playback] dewidebug picture judge for <id> says <KIND>: <why> [speed= skipSilence= decoder=]` on every change of kind,
  on the phone; `[…] dewidebug … picture judge says …` on the Pi deck. Silence between them is a stable verdict, not a
  missing line.
- `dewidebug picture stall reported`, then either `stepped down 1080p60 -> 1080p30 (ceiling none -> 1080p30)` with
  `[offered= networkCap= remembered= pictureCeiling=]` and the judge's reason, or `not stepped: <why>` (including "is the
  lowest rung on offer").
- Every stream choice line now ends `[offered=… networkCap=… remembered=… pictureCeiling=…]` and names the rung, so why a
  rung was chosen is no longer unanswerable; a hand pick logs the ceiling it dropped.
- The diagnostics report has `playing.pictureCeiling` and `playback.videoDecoderKind` (hardware or software). The codec
  line told to the home server now says hardware or software per codec.

## Consequences

- A video that stops drawing on a phone or the Pi recovers on its own within about 10 s plus a replay, at one rung lower,
  and says so. A second stall steps again, never below the lowest rung offered.
- A step is a replay: there is a short gap while the lower stream buffers. The position used is the player's source
  position, which is approximate when silence is being cut (the existing resume logic has the same approximation).
- A video offering one frame rate at every height steps by height only. A video offering one height cannot step
  and says so in the log once.
- **Not measured on a device.** The judge, the ceiling, the ladders, `StreamChoices`, the launcher, the stepper, the cast
  server and the Pi deck are JVM-tested; the service-to-app command path and the real 1080p60 AV1 case were not run on a
  phone (hard stop 1 and no emulator for this builder).

## Out of scope, reported

- A hand-picked quality respecting the network cap.
- Hardware-only AV1 for streaming (ADR 194's wording is corrected, behaviour is not).
- Probing the decoder's performance points (`MediaCodecInfo.VideoCapabilities`) so the first pick can avoid the stall.

## Tests

`PictureCeilingTest`, `PictureStallJudgeTest` (`:core:cast`, `:core:domain`), `StreamChoicesTest` (ceiling cases, the
remembered height untouched), `TheLadderKeepsTheLowerFrameRatesTest`, `CastLadderTest`, `CastBestRungOnlyTest`,
`CastStreamServerFrameRateStepTest`, `CastLadderLinesTest`, `TargetDeckPictureStepDownTest` (`:cli`),
`AStalledPictureStepsDownTest` and `PictureStallStepperTest` (`:app`). The judge, ceiling and `StreamChoices` tests were
seen red first; the ladder, cast-server, deck and app tests were written with or after the code (see
`docs/tests/_index.md`).

The drop-ratio trigger's cases in `PictureStallJudgeTest`, seen red first against a stub that carried the new fields and
answered as before: 90% dropped for 10 s steps; 80% does not; exactly 85% does not and 85.8% does; a brief burst inside a
healthy window does not; seconds spent buffering do not count toward a window; skipped frames are not drops; too few frames
in a window; one step per window; it gives up once at the lowest rung; a healthy window re-arms it; a replaced decoder
restarts the window. The earlier test "any rendered frame in the window starts the count again" fed 500 drops against 1
rendered frame, which this rule rightly steps on, so it now feeds light drops.

The brief-buffering rule: `PictureStallJudgeTest` now has **37** tests (counted 2026-12-03; the earlier figures in this ADR
and in `docs/tests/_index.md` were 13 for the first trigger and 23 after the drop-ratio one). Five failed against the old judge
(a 93% slideshow with 1 s buffering blips every 6 s sampled each second, the same sampled every 2 s, no frames with blips, a 12 s
buffering resuming the window, and "ten seconds of playing time, not of wall time"); the 70% case, the 15 s cap and the
reset cases pass on the old judge because it already never stepped or always reset, so they guard the new one.
The earlier test "buffering never counts as dropping and restarts the window" asserted the behaviour this amendment reverses and
was rewritten as "buffering pauses the window clock instead of restarting it".

## 2026-12-08 amendment: the step-down note and every item problem go with their item

Found on the real LG TV (Pi build 0.1.1054): "📉 LG TV's picture kept stalling, so it is now sent at 720p" stayed on the target
after the item ended, was removed, or the TV was switched off. The note lives on the player (`ChromecastPlayer`'s `PiCastTv.notice`,
cleared only by the next `play()`), and the deck copied it into `TargetState.problem` whenever it was set.

Decision: the deck derives what it shows, in one place (`TargetDeck.state()`, through `shownProblem()` and `shownNotice()`), instead
of clearing at each of its many move-off paths. A player note is shown only while the deck holds an item (`queue.current` and a
destination). A deck problem whose trouble names an item (`TargetTrouble.itemId`) is shown only while that item is in the queue; a
failed item still queued keeps its "couldn't play" problem. A problem with no item (not connected, unreachable, switch on, won't
wake) is a target problem and stays until its own rule clears it. Neither the player's note nor the deck's `problem` field is
changed, so nothing can go stale by a path nobody thought of. Each hidden problem is logged once per change
(`dewidebug <target>: not showing …`). Tested at deck level by `TargetDeckStaleProblemTest`, 4 of 7 seen red first.

## Amendment, 8 December 2026: a failed stream on a weak link steps one height down before it gives up the picture ([ADR 227](0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md))

`StreamRecovery`'s ladder, once the retries are spent, was: the copy on the disk, SABR, the sound without the picture, move
on. A video whose stream kept failing on a poor connection went to sound-only without ever trying a smaller picture.
A new rung sits after the disk and before SABR: when `NetworkHealth` says `WEAK` and the item is a video with a lower
height on offer, recovery replays the same video one **height** lower from the position it failed at
(`VideoPlaybackLauncher.stepOneHeightDown`, through the same `PictureLadder.stepDown` and the same per-video
`pictureCeilings` as this ADR's stall step, with `heightOnly = true` so the frame-rate rung is skipped: a weak link needs
fewer bytes, and a 30 fps picture is not much fewer). It is tried **once per stuck point** (its own flag, not the rescue
counter, so SABR and the sound stay reachable and the ladder still ends at `moveOn`), never on a good link, and the
decision and its inputs are logged (`dewidebug link is WEAK: stepped … [reason= spent= rescues=]`, or why it did not).
The network cap and the height picked by hand are untouched, as above.
Tested by `AWeakLinkStepsThePictureDownBeforeTheSoundTest` (4 of 6 seen red on their assertions before the rung existed:
the rung order disk, step down, SABR, sound; the place kept; once per stuck point; a refusal is not reported to the health,
an unreachable stream is) and `PictureCeilingTest` (`heightOnly`).

## Amendment, 8 December 2026: buffering with plenty loaded is the decoder, and the device remembers what it could not decode

A 2160p60 AV1 video at 2x on a Pixel 7 froze the sound repeatedly while 46 s was already buffered. The judge needs a 10 s
window and each buffering pause paused that window, so it took about 25 s of freezes to step down. Now `BufferingCause`
reads how much is loaded ahead when playback goes BUFFERING: 10 s or more is the decoder, under 1 s is the network. A
decoder-caused pause is picture-stall evidence at once, with no window to wait for, once per stuck point and not again after
the judge has given up. The step is the one this ADR already defines, shared with the weak-network rung above (one step-down
path, two causes); the buffering line in the report names the cause. A decoder-caused step also records what the device
could not do: `DecodeLimits` keeps codec family, height, frame rate and speed band, a rung is refused when it is at least as
demanding as one that starved, in the same family, at the same speed band or a slower one (a failure at 1x refuses 2x, a
failure at 2x says nothing about 1x), entries last 30 days and are stored by `SharedPrefsDecodeLimits`. The starting rung
for the next video is the per-video ceiling tightened by those limits (`PictureCeiling.tighter`); a height picked by hand
bypasses them. A decoder cause is never reported to `NetworkHealth` (ADR 227): it says nothing about the link.
Tested by `PictureStallJudgeTest`, `DecodeLimitsTest`, `PictureStallStepperTest` and `AStalledPictureStepsDownTest`.

## Amendment, 11 December 2026: no picture on screen means the judge does not judge, and a limit is only learned from a picture someone could see

Diagnostics report `20261210T084050-2a13aa38` (Pixel 7, 1.5x, Skip silences on): Dewi was on another tab, so the video had no
surface (`[video] screen refresh preference cleared: the video surface left the screen`), yet the decoder kept decoding
(`rendered=0`, `skipped` climbing by about the frame rate times the speed, a few `droppedLate`). The judge read that as a
stalled picture and said STEP_DOWN three times (08:39:45, 08:39:57, 08:40:09). Each one rebuilt the source (an audible break
about every 12 s) and each one learned a false `DecodeLimits` entry (`av01 1080p25`, then `720p25`, then `480p25`, all in the
2x band). Report `20261211T172028-c8b5960f` shows those entries still on the phone a day later, refusing every AV1 rung at 2x.

- **`Sample.onScreen`** (new, default `true`) says whether the video has a surface to draw on. `blockedBy` answers
  `NOT_WATCHING` for `!onScreen`, after the casting and no-video checks and **before** buffering and the starved-decoder
  verdict, so a buffering pause while hidden is never decoder evidence either. A blocked sample resets the window (existing
  behaviour), so the ten seconds start again when a surface returns and drops counted while hidden never count.
- **The phone's signal is the ExoPlayer's own surface size** (`PictureSurface.of(player)`, `Player.getSurfaceSize()`): `0x0` is
  cleared (no player page open, or the app in the background), `-1x-1` is attached with no size yet, anything else is attached.
  The service's player is cleared once at creation (`clearVideoSurface()`) so "never attached" reads `0x0` instead of the
  ambiguous initial unknown. The app's `VideoSurface` composable already attaches and clears through the MediaController, so
  the app side did not change.
- **The Pi's deck is unchanged**: `TargetDeck` builds its samples without `onScreen`, which defaults to `true` (a device's
  picture is always on screen); a test pins that a frozen device position still steps down.
- **Every logged verdict carries `surface=` and `skippedFrames=`**, a STEP_DOWN is always logged, the `why` handed to the
  step-down path ends `[surface=...]`, and a surface change logs `dewidebug picture surface for <id>: old -> new`.
- **Limits learned before this fix are not trusted.** `DecodeLimits.export()` now starts with a `#learned-with-a-picture-on-screen`
  line and `restore` reads only text that has it, so every entry an older build saved (the false ones, and any true ones, which
  cost one stall each to learn again) is dropped once at the next start and logged
  (`dropped N limit(s) learned before the picture-on-screen check`).
- A step-down can still rebuild the source while the picture is on screen; that is its purpose. Switching the video track off
  while nothing is watching (to save battery) is not done here: `docs/todos/picture-off-screen-video-track.md`.

Tested by `PictureStallOffScreenTest` (7, six seen red on their assertions: 26 step-downs in 120 s hidden, `BUFFERING` where
`NOT_WATCHING` was expected, `STEP_DOWN` eight seconds after the picture returned), `PictureSurfaceTest` (3, the 0x0 case seen
red) and `DecodeLimitsTest` (2 new, one seen red). Not run on a phone.

## Amendment, 11 December 2026: the picture an armed (gapless) item will play says so

Report `20261211T172028-c8b5960f`: item `2cVnzx6ztJo` crossed in gaplessly, was listened to with no picture, and when the
first picture arrived at 17:20:00 it was 256x144. The arm path (`VideoPlaybackLauncher.arm`) chose the stream with the same
`chosenQuality` as a play but wrote no line, and the report buffer no longer reached the arm. The inputs on the phone at
17:20:08 were `speed=2.0x` with `deviceLimits` refusing every `av01` rung at the 2x band (the false entries above) and
`avc1 360p30@2x`, which leaves only the lowest rungs allowed. That is the strongest explanation, **not proved** for 13:26.
`arm` now logs `dewidebug <id> armed as <label> <codec> <rung> [offered= networkCap= remembered= pictureCeiling= speed=
deviceLimits=]` (or `as sound only (picture refused earlier= listening mode=)`) through the same `pictureLine` the play line
uses, so the next report can prove it. Tested by `AGaplessPickSaysWhichPictureItChoseTest` (2, seen red).

## Amendment, 11 December 2026: with no picture on screen for 3 seconds the video track goes off, and comes back with the surface

Dewi approved this on 11 December 2026 ("Yeah, they sound good. Crack on."), reversing the amendment above's "not done here"
([the todo](../todos/picture-off-screen-video-track.md)). With the player page closed or the app in the background the
service's player kept decoding a picture nobody saw (report `20261210T084050-2a13aa38`: `rendered=0`, about 1,100 frames
skipped in 30 s). The phone now stops it, and with separate video and audio streams it stops fetching the video too.

- **The Listen/Watch seam already had the switch, so it is reused, not duplicated.** [ADR 70](0070-listen-and-watch-follow-the-picture-not-the-pillar.md)'s
  "listening plays the same address with the video track switched off" is `TrackSelectionParameters.setTrackTypeDisabled(
  TRACK_TYPE_VIDEO)` set by the service on each item (`EXTRA_AUDIO_ONLY`). Both reasons now go through one place,
  `VideoTrackSwitch` (`set`, `disabled`, `itemListensOnly`): the service's item transition and the new `HiddenPicture` use it,
  and the effective state is "the item listens only, or the picture is parked".
- **The rule is `HiddenPictureGate`**, pure JVM, in `:core:playback`. It is given a look (the time, whether a surface is attached,
  whether the local player is the one in use, whether the item has no picture, whether the stream has a video track) and answers
  `Off(noSurfaceMs)`, `On(why)` or nothing. Off needs **no surface for `GRACE_MS` = 3 s** with the local player in use, an item
  with a picture and a stream that holds a video track. On comes at once when a surface returns, or when any of those stop being
  true (a hand-over to a cast, Pi or TV target, an audio-only item, a stream with no video). **A new item restarts the grace**
  (`itemChanged`): a video opened from a link or a notification starts while the player page is still attaching its surface,
  and a clock left running from before would switch the track off and straight back on for every such video. So a video
  started while hidden decodes for its first 3 s and then goes off. A rotation or a page transition detaches and re-attaches
  inside the grace and never flaps.
- **`HiddenPicture` is the glue** (service side, next to `PictureWatch`): it looks on `onSurfaceSizeChanged`, `onTracksChanged`
  and a timer for the end of the grace, so it needs no polling. The surface signal is the one the judge already uses,
  `PictureSurface.of(player).attached`. It never runs per frame or per UI tick (ADR 61).
- **Never on a cast, Pi or TV target.** `switchTo` calls `hiddenPicture.handOver(...)` first, which puts the track back before
  the player's `trackSelectionParameters` are copied to the new target (otherwise a TV would have been sent no picture), and the
  gate refuses whenever the service's current player is not the local one. The Pi's own picture path is unchanged.
- **Picture-in-picture.** A picture shown in picture-in-picture has a surface, so the gate never fires. The service is not told
  about PiP, so the log line says that rather than printing a `pip=` flag it cannot know. The 3 s grace covers the surface
  being recreated on the way in and out.
- **The app must still show the screen that brings the picture back.** Almost every screen is gated on `PlaybackState.hasVideo`
  (`isTypeSelected(VIDEO)`): the full player composes its `VideoSurface` only when it is true, so a disabled track would have
  made the surface unreachable and the picture could never come back (and the player would have looked like an audio item). The
  service therefore publishes `picture_parked` in the session extras (`CastStatus.EXTRA_PICTURE_PARKED`, the one extras
  publisher) **before** the track goes off, and withdraws it once the track is selected again (or after 3 s, or on a new item),
  and the controller reports `hasVideo = trackSelected || parked` (`HiddenPictureGate.hasVideo`). So every screen, the watch
  stats and the Listen/Watch switch behave exactly as when the picture was decoding unseen. `PlaybackState.picturePark` and the
  report key `playing.pictureParkedOff` carry it.
- **Something else re-enabling the track is put right.** The app re-applies its video and caption choice on every item and
  caption change through its controller; while parked, `HiddenPicture` turns the track off again and logs it.
- **The picture judge does not count the off time.** While the track is off the judge already reads `NOT_WATCHING` (no surface,
  and no video format), and `PictureWatch.videoSwitched` also resets its window at each switch (`dewidebug picture window
  reset: the video track was switched off|on`), so the 10 s count starts afresh after the picture returns.
- **Re-sync.** Re-enabling a track type makes ExoPlayer select the video renderer again at the current playback position, so the
  picture joins where the sound is. This is Media3's own behaviour and was not seen on a device. The log line for the switch
  carries the position, and `onRenderedFirstFrame` logs how long the first picture frame took.
- **Logs.** `dewidebug video track off: no surface for 3012ms [item= casting=false pip=... positionMs= playing= speed= graceMs=
  trigger= decoder=]`, `dewidebug video track on: <why> [item= positionMs= playing= casting=]`, `dewidebug video track on: the
  first picture frame came Nms after the switch`, `dewidebug picture parked=true|false for the app: <why>`, and the controller's
  `the service says the picture is parked off|back on`.
- **The emulator soak.** `tools/emulator/soak.py` plays links with no surface, so its rows now see the switch. What it reads is
  unaffected: `quality` is the app's own `<id> stream <quality>` line, and the start time is the first sound (the first
  picture frame is only the fallback). `videoDecoded` counts `format` lines for the video decoder, which an item still
  writes while its first 3 s decode; a start slower than that would have been called "no picture". The soak now also counts
  `video track off` lines per video (`videoParked`, printed in each row as `parked=`) and does not call a parked row "no
  picture". Not known without a run: whether switching the track off makes the player report a short buffering, which the soak
  counts as `stallsAfterStart`; the first soak after this change must be read for that.
- **Claude's calls, for Dewi to change:** the 3 s grace; that a new item restarts it; that paused or ended players
  are treated the same as playing ones (a paused player gets its video track off too, harmlessly); that `hasVideo` stays true
  while parked (the alternative, a state of its own on every screen, touches the player, the shell, shorts, stats and the kid
  lock).
- **Not measured, not run on a device.** Battery and heat saved (the todo's "check a hidden decode on the Pixel 7 with a battery
  trace" is still undone), the re-sync glitch when the page opens, that the video group stays in `currentTracks` while its type
  is disabled (ADR 70 relies on the same fact), and the PiP transition. The gate and the `hasVideo` rule are JVM-tested; the
  service glue is not (it needs a player).

Tested by `HiddenPictureGateTest` (10; the cases are in `docs/tests/_index.md`).

**Gap found 17 December 2026 ([ADR 245](0245-a-resume-rewind-lands-on-a-keyframe-only-while-a-video-track-plays.md)).** This
amendment's "a paused player gets its video track off too, harmlessly" was not harmless. With the track off, a resume
rewind's keyframe seek took its sync points from the side-loaded subtitle part of the merged source (one, at 0), and the item
went back to its start (seven times in reports 0.1.1076 and 0.1.1079). The switch itself is unchanged; the rewind now lands
exactly while the track is off, and the unasked rewind guard puts back such a seek adjustment.
