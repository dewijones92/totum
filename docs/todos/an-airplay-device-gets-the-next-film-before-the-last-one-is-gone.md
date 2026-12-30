---
title: An AirPlay device gets the next film before the last one is gone
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-30
---

# An AirPlay device gets the next film before the last one is gone

A song and then a film were sent to CastBay over AirPlay within 29 ms, on an emulator in CI (receiver matrix, job 163160248850, cell
"saved film, sound, then its picture"). The film played, and the screen stayed black with CastBay's round arrow. Seen once. The same
cell was green in other runs. A person could do the same with quick skips, or by going from listening to watching at once.

**What the logs say:**

- `AirPlayControl.load` sends `/stop`, opens a new connection and sends `/play` at once. The wait for a DLNA TV
  ([#255](https://github.com/dewijones92/totum/pull/255)) is in `DlnaControl` only.
- CastBay had 18 ms between letting go of the song's player and "Playing" the film, the shortest gap of all films in that run. The next
  one was 37 ms, and green. That its screen was still tied to the old player is a guess.
- The answer to `/stop` says nothing about it: CastBay's network thread logs the stop, and its main thread lets the player go after that.
- Totum said "plays" because `/playback-info` told a rate and a place that moved on. Nothing read over AirPlay says what is on the screen.

**What to do**, in this order:

1. Measure: films in quick pairs to CastBay over AirPlay, 25 for each way: as now, asking `/playback-info` until nothing plays, and with
   a short pause. Log when its answer changes against the moment its main thread has let the player go.
2. When asking works: one place that waits, for DLNA and AirPlay alike, 3 s at most. A device that refuses the question gets the film at once.
3. When CastBay answers too early: a short pause that was measured, the same for every AirPlay device. No rule for CastBay by name.
4. A stand-in AirPlay device that needs time to let go, for the tests. The cell in the matrix stays as it is.
5. Look at the newer AirPlay way (`TEARDOWN`) by itself. It was not used here.
