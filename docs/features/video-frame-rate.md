---
title: Smooth video at any speed
kind: feature
status: shipped
area: playback
updated: 2026-12-03
---

# Smooth video at any speed

**Ask (Dewi, 2026-11-06):** 2x video on his Pixel 7 "just doesn't look smooth". It showed 8.5 frames a second.

**What it does:** every video's frame rate reaches the decoder before it is configured, so a hardware decoder runs at
the clock it needs (60fps at 2x is 120 decoded a second), and the screen is asked for the refresh rate that shows the
frames evenly. Decision and measurements: [ADR 139](../adr/0139-the-decoder-and-the-screen-are-told-the-frame-rate.md).

**Seams:**
- `core/playback/…/FrameRateStamp.kt`: `StampsFrameRate` wraps every extractor (`totumExtractors()`);
  `FrameRateStampingTrack` holds a rateless video track's format and first 12 frames, `frameRateFrom` judges the rate.
- `lib/innertube/…/LiveDash.kt`: the live manifest's `frameRate`.
- `app/…/ui/common/VideoSurface.kt`: the one video surface; `evenRefreshFor` picks the display mode.

## A frozen picture steps down (2026-12-02)

**Ask (Dewi, 2 Dec 2026, "1 yes"):** a Pixel 7 report showed AV1 1080p60 at 2x with Skip silences drawing nothing (`rendered=0
droppedLate=1430` per 30 s) while the sound played. When the picture draws nothing for about 10 s while the sound plays,
Totum steps down itself: the same height at a lower frame rate first, then the next lower height, never below the lowest
rung, and says so ("📉 The picture kept freezing while the sound played, so this video now plays at 1080p30"). The drop is
for that video only: the Settings cap and a height chosen by hand are untouched, and a quality picked by hand lifts it.
The Pi applies the same rule when casting. Decision: [ADR 204](../adr/0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md).

**Seams:** `PictureStallJudge` (`:core:cast`, the one judge, phone and Pi); `PictureCeiling` and `PictureLadder.stepDown`
(`:core:domain`, the one ceiling function); `StreamChoices.qualityFrom(offered, cap, ceiling)` and `CastRungs.choose(…,
ceiling, …)` apply it; phone: `PictureWatch` (service, 2 s sample) to `ACTION_PICTURE_STALLED` to `PictureStallStepper` to
`VideoPlaybackLauncher.stepPictureDown` and back with `ACTION_PICTURE_HANDLED`; Pi: `TargetDeck.watchLocked` to
`ChromecastPlayer.stepPictureDown` to `PiStreams.stepDown` to `CastStreamServer.stepDown`. `CastStallJudge` (buffering) is
separate.

**A slideshow steps down too (2026-12-03):** a picture that still draws a frame now and then but drops more than 85% of the
frames the decoder handles over a 10 s window (`droppedLate / (rendered + droppedLate)`, `skipped` frames not counted) steps
down the same way, once per window, with the same guards (buffering, not watching, nothing to draw, the lowest rung). It
needs frame counts, so it is phone only; the Pi cannot see a slideshow. Seen on the emulator: a 4K60 VP9 video at 2x with
Skip silences drew about 8 fps against about 50 dropped. Not confirmed on a phone: which counter Skip silences' cuts land in.

**Brief buffering pauses the window (2026-12-03):** a starved pipeline goes into `BUFFERING` every 5 to 10 s, and the judge used
to retake its baseline each time, so neither trigger could finish its 10 s (an emulator trace: about 93% dropped for 90 s and
no step). Now time spent buffering is not counted toward the 10 s and frames counted during it are ignored; the window resumes
when playback does. It is thrown away only for a real reason: the person pauses, the picture is not watched, a seek, a new
item, a step just taken, a replaced decoder, or a buffering longer than 15 s (`BUFFERING_RESET_MS`). Same clock for both
triggers and for the Pi's frozen-position rule. Not run on a phone since the change.

**Logs:** `dewidebug picture judge for <id> says <KIND>: …` per change of verdict, and also on any window that dropped at
least half its frames (`[dropRatio= limit=85% …]`) and on every window event (` | window paused: …`, ` | window resumed after
Nms of buffering …`, ` | window reset: <reason>`), `dewidebug picture window reset: a new item …` and `… a seek from Xms to Yms`,
`dewidebug picture stall reported`,
`… stepped down 1080p60 -> 1080p30 (ceiling none -> 1080p30) [offered= networkCap= remembered= pictureCeiling=]` or
`… not stepped: …`; every stream choice line carries the same bracket. Report fields `playing.pictureCeiling`,
`playback.videoDecoderKind`.

**Tests:** `PictureCeilingTest`, `PictureStallJudgeTest` (37), `StreamChoicesTest`, `TheLadderKeepsTheLowerFrameRatesTest`,
`CastLadderTest`, `CastBestRungOnlyTest`, `CastStreamServerFrameRateStepTest`, `CastLadderLinesTest`,
`TargetDeckPictureStepDownTest`, `AStalledPictureStepsDownTest`, `PictureStallStepperTest`. Not covered: the service to
controller command on a device, and the real AV1 case on the Pixel 7.

**Logs (frame rate):** `[video] frame rate … worked out …`, `[video] frame rate not worked out …`, `[video] screen refresh
preference …`, and the existing `[format] video … @Nfps` and `[playback] dropped N frames …` lines.

**Tests:** `FrameRateFromSampleTimesTest` (including whole-millisecond WebM/MKV times, a clock that does not start at
zero and reordered frames), `FrameRateStampingTrackTest`, `StampsFrameRateTest` (the wrapper over a Matroska-shaped
extractor: video held and stamped, audio never held, an early end, a seek, a stated rate), `EvenRefreshTest`,
`LiveDashTest`. Not covered: the real `MatroskaExtractor` on a real WebM (its `SparseArray` needs a device). Verified on
the Pixel 7 by SurfaceFlinger frame times and the player's dropped-frame counter (ADR 139).
