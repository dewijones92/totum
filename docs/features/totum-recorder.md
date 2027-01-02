---
title: Totum recorder
kind: feature
status: built 2026-11-06, Batch A (pure-rule tests written 2026-11-07; not yet run on a device)
area: app
updated: 2026-12-31
---

# 🎥 Totum recorder

Records the phone's screen, with Dewi's voice, an optional face bubble and his taps shown, from an app-icon shortcut
or a Quick Settings tile. The video lands in `Movies/Totum` (the gallery) with a Share and an Open button on the
notification that follows. Decisions and reasons: [ADR 135](../adr/0135-totum-records-the-screen-with-voice-face-and-taps.md);
the original brief, the tests written and the tests still owed: [the todo](../todos/totum-recorder.md).

## What it does

1. Long-press the Totum icon → **🎥 Record screen**, or add the **🎥 Record screen** tile.
2. A dialog offers 🎙️ voice, 🙂 face in a corner, 👆 show my taps (remembered), then **⏺️ Start recording**.
   Missing microphone, camera or display-over-other-apps permission is asked for or explained; the recording goes
   ahead without that part.
3. Android's screen-capture consent appears (every time; the face bubble forces "entire screen").
4. A notification shows 🔴 Recording with the elapsed time and **⏹️ Stop**. The tile and the dialog stop it too, and so
   does Android's own capture chip.
5. On stop: the file is published to the gallery, the progress strip shows "Saving", and a notification offers
   📤 Share and ▶️ Open. A failure or an empty recording says so instead.

## Seam

- `app/…/recorder/RecorderActivity.kt`: the dialog, permissions, consent, hand-over to the service. The dialog is drawn in the page's own
  window by the shared `ui/common/TotumDialog.kt`, as for a report and for the clock's restart.
- `RecorderService.kt`: the foreground service (`mediaProjection|microphone|camera`), the start plan, stop and save.
- `ScreenRecording.kt`: `MediaProjection` callback, `MediaRecorder`, virtual display; `captureSize` is in `RecordingFile.kt`
  with the MediaStore row (`Movies/Totum`, pending until published).
- `FaceBubble.kt`: overlay window, Camera2 front preview, drag.
- `SystemTaps.kt`: the system's Show taps, put back afterwards; `TapCircles.kt`: circles inside Totum otherwise.
- `RecorderNotifications.kt`, `RecorderTileService.kt`, `RecorderState.kt` (what the tile, notification and
  `TapCircles` read), `RecorderChoices.kt`.
- Reused: the tile pattern (`collapseAndOpen`), static shortcuts in `xml/shortcuts.xml`, the operations strip,
  `SwitchRow`, `Diag`.

## Where it sits in the long-press menu (coordinator's call, 2026-11-07)

The launcher shows about four shortcuts, merged by rank, and static and dynamic shortcuts both start at rank 0, so
with four recent actions published the static **🎥 Record screen** and **Send report** were pushed out (screenshot
walk, `s52`). The split now: the static shortcuts are ordered New alarm, Record screen, Send report, Ask (xml order is
their rank), and Totum publishes **one** dynamic shortcut, the newest Recently action (`dynamicShortcutRoom`). The
launcher's four are then New alarm, that action, Record screen and Send report; **Ask for anything** is the one that
drops out while a Recently action exists (the ✨ button in the tab headers still opens it). The `pin` log line says how
much room was used.

## Limits, honestly

- **Show taps in every app needs a one-off grant** from a computer: `adb shell pm grant com.dewijones92.totum
  android.permission.WRITE_SECURE_SETTINGS`. Without it, taps are drawn only while Totum is on screen.
- **Totum's own sound is heard through the microphone**, not captured as its own track (ADR 135).
- **Rotation is not followed**; the recording keeps the orientation it started in.
- Not yet run on a device or emulator for the updated transform (report #393 showed the earlier double-rotation on a Pixel 7).

## After a killed process

At the next launch Totum puts the system's Show taps back if a recording that never finished had left it on, and
looks in `Movies/Totum` for this app's unfinished (pending) recordings older than a minute: one with a playable video is
published to the gallery, any other is deleted. If the face bubble's camera fails during a recording (taken by another
app, an error, the permission gone) the bubble is removed and the notification says "⚠️ face off: ..." so the status
never claims a face that is not there.

## Diagnostics

`dewidebug` lines under the `recorder` tag: options opened and from where, permission answers, consent given or
refused, the start plan (what was asked, what was usable, overlay and camera state, taps mode), encoder, size, dpi,
bitrates, the face bubble's preview size, sensor orientation and rotation, system taps on and restored, stop reason
and duration, the file's name and byte count, and why a file was discarded. Under `dialog-page`: when the options, a report or the
clock's restart get the phone's focus and when they lose it.

Reports carry `recorder.status`, `.choices`, `.systemTapsGranted`, `.systemTapsLeftOn`, `.lastResult` and
`.lastCleanup`; the face loss and each start-up clean-up decision are `dewidebug [recorder]` lines.

## 2026-12-24: what was switched off stays off, and a camera that fails does not stop the recording

Two faults, found by reading; neither has been met on the phone.

- The dialog kept the choices only in memory. If Android rebuilt it while its own permission or screen-capture question
  was up, the answer reached a new copy that believed everything was on, so a voice or a face that had been switched off
  could be recorded. The recorder now starts from the stored choices (`RecorderChoices.usable`), and the switches
  survive a rebuild. The log line `screen capture consent given; starting the service with …` says what was used.
- If the face bubble could not be put up at all (the camera service refusing, the window refused), the recording was
  dropped while the encoder still ran. It now goes on without the face and says why (`whyNoFace`); any half-made bubble is
  taken down.

Tests: `RecorderPureRulesTest` (3 new), `TheRecorderKeepsWhatWasSwitchedOffTest` (instrumented).

## 2026-12-24: a recording that ends badly says so

Found by reading; not met on the phone. Nothing listened to the encoder, so when the phone filled up or the encoder failed the
notification went on saying "🔴 Recording" with nothing being recorded. On Stop the whole file was then thrown away as "too short
to keep", however long it was.

- The free space is looked at every 5 seconds, whatever is filling it. At 200 MB left (less when it started nearly full, so that it
  always gets 10 MB), or on an encoder error, the recording stops, is saved, and the notification says first why it stopped.
- A file whose encoder did not stop well is kept if it can be played (`recordingResult`, the same `orphanVerdict` as after a
  killed process).
- "Too short" is said only under 2 seconds, and never for one that stopped by itself. Otherwise the notification says why it stopped,
  how much was lost and why.
- A recording that could not be put in the gallery says so, and the next start of Totum tries again.

Logged: `encoder said info=…`, `encoder error=…`, `settling <file>: stoppedWell=… bytes=… playableMs=… -> …`. Tests:
`RecorderPureRulesTest` (7 new), `ARecordingThatEndsBadlySaysSoTest` (instrumented).

## 2026-12-31: face bubble orientation and front-camera mirroring

Phone report #393 on a Pixel 7 (Android 17) showed the front-camera bubble rotated 90° counter-clockwise in portrait
(`preview=640x480 sensorOrientation=270 displayDegrees=0 rotation=270`). Android's Camera2 `SurfaceTexture` pipeline
(`OutputConfiguration.MIRROR_MODE_AUTO`) already applies `SENSOR_ORIENTATION` to orient the buffer upright for the
display's natural orientation (`Surface.ROTATION_0`) and automatically mirrors `LENS_FACING_FRONT`. Adding
`sensorOrientation` again in `TextureView.setTransform` double-rotated the preview sideways, and an extra
`postScale(-1f, 1f)` un-mirrored it.

`faceBubbleTransform` now computes the upright natural dimensions (`480x640` when `sensorOrientation` is 90° or 270°,
`640x480` otherwise), applies only display-rotation compensation `(360 - displayDegrees) % 360`, and center-crops into
the square bubble without squishing faces in portrait or landscape and without double-flipping. Logged with `upright=`,
`rotation=`, `scale=` and `mirroredByCamera=true`. Tests: `FaceBubbleTransformTest` (4).
