---
title: A picture that stops drawing steps down, frame rate first and then height, on the phone and on the Pi
kind: adr
status: accepted
updated: 2026-12-02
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
