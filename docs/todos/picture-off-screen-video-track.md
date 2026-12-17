---
title: Switch the video track off while no picture is on screen
kind: todo
status: built 2026-12-11 (wave E pack M, ADR 204 amendment); battery saving and the on-device re-sync not measured
area: playback
priority: low
requested: 2026-12-11
updated: 2026-12-17
---

# Switch the video track off while no picture is on screen

With the player page closed or the app in the background the service's player still decoded the video (report
`20261210T084050-2a13aa38`: `rendered=0`, about 1,100 frames skipped in 30 s at 25 fps and 1.5x). That is wasted battery and
heat, and it is what made the picture judge see a "stall" (fixed by [ADR 204](../adr/0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md), 11 Dec 2026).

**Built 11 Dec 2026** after Dewi approved it ("Yeah, they sound good. Crack on."): no surface for 3 s switches the video track
type off through the Listen/Watch seam's `VideoTrackSwitch`, a returning surface switches it on, never on a cast, Pi or TV
target, never for an audio-only item. The ADR 204 amendment of that date has the design, the logs and what was decided by
Claude. The finding that shaped it: the app's screens are gated on `hasVideo` (the selected track), so a disabled track would
have made the picture unreachable; the service now publishes "parked" and `hasVideo` stays true while parked.

**A side effect, fixed 17 Dec 2026** ([ADR 245](../adr/0245-a-resume-rewind-lands-on-a-keyframe-only-while-a-video-track-plays.md)):
with the track off, a resume rewind's keyframe seek landed at 0:00 (reports 0.1.1076 and 0.1.1079, seven times), because
Media3's merged source then took its sync points from the side-loaded subtitle. The rewind now lands exactly while the track
is off, and the unasked rewind guard puts such a seek back. Any other seek that ever uses keyframe parameters while the
track is off would meet the same behaviour; `seekWith` is the only place that sets them today.

## Still open

- **Measure it.** How much battery and heat a hidden decode costs on the Pixel 7 (a battery trace, with and without the
  change); nothing here proves the saving.
- **Look at the join.** What the picture does when the page reopens (the re-sync is Media3's: the renderer is re-selected at
  the playing position), and picture-in-picture entering and leaving, on a phone. The next report's `video track on: the first
  picture frame came Nms after the switch` line gives the first number.
- **Pre-disabling on a new item.** A video started while hidden decodes for its first 3 s (a new item restarts the grace so a
  page that is about to attach its surface is not raced); disabling it before the first prepare would need to know that no
  page is coming. Not done.
- **Read the next soak for stalls.** Whether the switch makes the player report a short buffering (the soak counts it as
  `stallsAfterStart`) is not known; `soak.py` now prints `parked=` per row so the two can be told apart.
