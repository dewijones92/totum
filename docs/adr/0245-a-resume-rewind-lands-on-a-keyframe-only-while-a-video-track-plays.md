---
title: A resume rewind lands on a keyframe only while a video track plays, and the guard puts back a seek the player sent to the start
kind: adr
status: accepted
updated: 2026-12-17
---

# 245. A resume rewind lands on a keyframe only while a video track plays, and the guard puts back a seek the player sent to the start

- Status: Accepted
- Date: 2026-12-17
- Amends: [ADR 57](0057-rewind-on-resume-and-per-show-intro-outro.md) (the resume rewind lands on the keyframe at or before
  its target), [ADR 204](0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md) (its 11 December
  amendment switches the video track off with no picture on screen)
- Source: Dewi, on reports 0.1.1076 and 0.1.1079: *"it randomly goes back to the start of the item"*. Fix agreed with Dewi
  on 17 December 2026.

## Context

Seven occurrences across five reports, every one the same sequence:

1. Paused with no picture on screen; 3 s later the service switches the video track off
   (`video track off: no surface for 3002ms`, ADR 204).
2. Play. The resume rewind calls `rewindToKeyframeBefore(positionMs)`, which seeks with `SeekParameters.PREVIOUS_SYNC`
   (ADR 57's 23 October consequence).
3. `[seek] ... load started ... www.youtube.com/timedtext`, then
   `position jumped 629856ms -> 0ms on <id> (seek adjustment)`. The same rewind with the video track on had adjusted to the
   real keyframe (4325320 ms -> 4321120 ms).

**The mechanism, in Media3 1.10.1.** A YouTube item with separate streams is
`MergingMediaSource(DefaultMediaSourceFactory source, audio)` (`MergingAudioVideoFactory` in `PlaybackService.kt`), and the
default factory's source for a video with a side-loaded subtitle is itself `MergingMediaSource(video, subtitle)`.
`MergingMediaPeriod.getAdjustedSeekPositionUs` asks only one child: `enabledPeriods.length > 0 ? enabledPeriods[0] :
periods[0]`. With the video track disabled, the inner merge's first enabled period is the **subtitle**. Its
`ProgressiveMediaPeriod` reads the seek map `SubtitleExtractor` writes, an `IndexSeekMap` with **one sync point, at 0**, so
`PREVIOUS_SYNC` resolves any target to 0. The player reports it as `DISCONTINUITY_REASON_SEEK_ADJUSTMENT`. (Read from the
1.10.1 bytecode: `MergingMediaPeriod`, `ProgressiveMediaPeriod`, `SeekParameters.resolveSeekPositionUs`,
`SubtitleExtractor`, `IndexSeekMap.isSeekable`.) An `EXACT` seek is returned unchanged by the same subtitle period, because
`resolveSeekPositionUs` returns the target when both tolerances are 0 and the one-point map is seekable.

The unasked rewind guard (`UnaskedRewindGuard`, report 0.1.597, which had no ADR until this one) only put back a
`DISCONTINUITY_REASON_INTERNAL`, so it let this through.

## Decision

1. **The rewind lands on a keyframe only while a video track plays** (`KeyframeRewind.kt`). `rewindSeekFor(videoSelected,
   videoSwitchedOff)` is pure: the keyframe at or before the target when `currentTracks.isTypeSelected(TRACK_TYPE_VIDEO)` and
   the video type is not disabled in the track selection parameters (`VideoTrackSwitch.disabled`, the one switch Listen and
   the hidden picture share); otherwise **exactly**. Both are read because the parameters change first and the track list
   follows on the playback thread, so either can be the one that already says "off". Landing exactly costs nothing when no
   picture is decoded: every audio frame is a sync sample. The rewind's line says which, why, and
   `[videoSelected= videoSwitchedOff=]`.
2. **One place seeks with other parameters**: `ExoPlayer.seekWith(parameters, positionMs)` sets them for one seek and puts the
   player's own back (exact, Media3's default). The rewind and the guard both use it.
3. **The guard also puts back a seek the player sent to the start** (`UnaskedRewind.kindOf`, pure, replacing `isOne`). A
   `DISCONTINUITY_REASON_SEEK_ADJUSTMENT` is an unasked rewind when it lands at 1 s or less, the seek aimed at 5 s or more
   (the discontinuity's old position is the seek's target), it is the same item, not live, **and the item is seekable**
   (`isCurrentMediaItemSeekable`). An item that cannot seek really does go to 0 on any seek, and putting it back would seek
   again into the same answer, so it is left alone. The internal kind keeps its old rule (seekable or not).
4. **The put-back is an exact seek**, so the same subtitle period hands it back unchanged, and it is made **once per item and
   place**: if the player sends the same item back to the start from the same place again, the guard leaves it and counts it,
   so a shape this ADR did not foresee can never loop. Only the seek-adjustment kind keeps or reads that memory: an internal
   rewind is put back every time, as it always was (each one follows its own failed subtitle load, seconds apart, so it
   cannot loop tightly), and it does not use up the one put-back an adjustment from the same place gets. The memory is
   forgotten when the item changes (`onMediaItemTransition`, logged), so an item played again later gets its put-back again.
5. **Logs and counters.** The jump line gains `[live= seekable=]`; the warn line names the kind (`internal, nobody seeked` or
   `a seek adjusted to the start`) and why, and ends `-> putting it back with an exact seek`. `playback.unaskedRewinds` is
   kept and joined by `playback.unaskedRewinds.internal` / `.seekAdjustment`, and
   `playback.unaskedRewindsLeftAfterOnePutBack` counts a second adjustment left alone.

## Consequences

- With the picture off, a resume rewind lands on its exact target, so it rewinds exactly the table's 2-20 s; with the picture
  on it still lands on the keyframe at or before (up to one group of pictures more), as ADR 57 says.
- With the video track selected, a keyframe seek that really does land 1 s or less from a target of 5 s or more (a long first
  group of pictures, whose only keyframe is at the start) is now put back by the guard with an exact seek. That costs a slower
  seek (decoding from the keyframe up to the target) in exchange for never restarting the item, and gives up part of ADR 57's
  keyframe win (landing on a keyframe already in the back buffer, so playback resumes at once) in that case only. A report
  shows it as `a seek adjusted to the start` with `seekable=true` while the rewind line says `videoSelected=true`.
- The fix covers any time the video track is off with a side-loaded subtitle selected, whatever switched it off: Listen mode
  disables the same track type, and the rewind reads it the same way.
- Every other seek was already exact and is unchanged. A `PREVIOUS_SYNC`, `CLOSEST_SYNC` or `NEXT_SYNC` seek anywhere else in
  the app would meet the same Media3 behaviour; there is none today (`seekWith` is the only caller of `setSeekParameters`).
- A report now settles it: `resume rewind to Nms, landing exactly: the video track is switched off ...
  [videoSelected=false videoSwitchedOff=true]` and no `position jumped ... -> 0ms (seek adjustment)` after it. If the guard
  ever acts, its warn line and `playback.unaskedRewinds.seekAdjustment` say so.
- Upstream: the merge choosing its first enabled period, even when that period's seek map knows nothing about the media, is
  Media3's behaviour; per the repo rule a short issue is drafted for Dewi rather than posted (not done in this change).
- Tests: `RewindSeekTest` (4, the decision), `AResumeRewindWithTheVideoTrackOffLandsExactlyTest` (4, the extension on a
  proxied `ExoPlayer`: exact with the track off or sound only, `PREVIOUS_SYNC` and back to exact with the picture on, exact
  with a selected track switched off; a JVM test cannot build a non-empty `Tracks`, since `TrackGroup` calls the unmocked
  `TextUtils.isEmpty`, so the proxy answers `Tracks.EMPTY` and the picture-on cases pass `videoSelected = true`, a parameter
  whose default is the production read, `currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)`),
  `UnaskedRewindTest` (5, the seek-adjustment kind with the reports' 629856, 2303769 and 1828877 ms and its negatives: not
  seekable, landed past 1 s, aimed under 5 s, another item, live, a plain seek), `UnaskedRewindGuardTest` (7, the put-back is
  exact and restores the player's parameters, once only, not on an unseekable item, not on a plain seek; added after the
  local review: the internal put-back is exact and restores the parameters too, an item that changes and comes back gets its
  put-back again (the first version remembered the place across items), and an internal rewind does not use up an
  adjustment's one put-back (the first version recorded the internal one too)), and the
  instrumented `AResumeRewindWithThePictureOffDoesNotRestartTheItemTest` (2: on the service's own `MergingAudioVideoFactory`
  with a picture-only mp4, a sound-only m4a and a selected VTT, a `PREVIOUS_SYNC` seek with the picture off lands under 1 s as
  the control, and the rewind lands at its 8 s target). The device test was written by a builder that cannot use the
  emulator and has not been run yet.
