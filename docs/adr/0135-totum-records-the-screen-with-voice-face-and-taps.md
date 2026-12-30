---
title: Totum records the screen, with voice, a face bubble and shown taps
kind: adr
status: accepted
updated: 2026-12-30
---

# 135. Totum records the screen, with voice, a face bubble and shown taps

- Status: Accepted
- Date: 2026-11-06

## Context

Dewi, 2026-11-06: he wants to show a friend something in Totum, and to record bug reports and demos, with the
screen, his voice, his taps and his face in a corner, started from a home-screen icon. The Pixel's own Screen record
is SystemUI's and has no public intent, so nothing can launch or preset it. The first design
([totum-recorder](../todos/totum-recorder.md)) kept the face bubble and the taps inside Totum, as a CameraX preview
and a pointer layer in the app's own window.

## Decision

- **One entry, three ways in:** an app-icon shortcut (`record_screen`) and a Quick Settings tile open
  `RecorderActivity`, a translucent dialog with three switches (🎙️ voice, 🙂 face, 👆 taps, remembered) and
  **Start recording**. While recording, the same entries show **Stop**, and the tile stops it directly.
- **Android's consent is asked every time.** `MediaProjection` tokens are single use and the dialog cannot be
  skipped. On Android 14+ the intent is `createConfigForDefaultDisplay()` when the face bubble is on, because a
  one-app share would leave out the bubble's overlay window, and `createConfigForUserChoice()` otherwise.
- **One foreground service, `RecorderService`**, typed `mediaProjection` plus `microphone` and `camera` only when
  those are in use and permitted (a type without its permission is a `SecurityException`). It starts the foreground
  first, then takes the projection, then registers the `MediaProjection.Callback` before `createVirtualDisplay`
  (Android 14 requires both orders). Stopping from the system's own capture chip arrives through that callback.
- **`MediaRecorder` does the encoding** (H.264 from the virtual display's surface, AAC from the microphone, MP4,
  30 fps, 8 Mbps, long side capped at 1920 and sizes made even), straight into a pending **MediaStore** row in
  `Movies/Totum`, so no storage permission is needed and the file is in the gallery. It is published only when the
  encoder stopped cleanly and the file is not empty; otherwise the row is deleted.
- **Visible, always:** an ongoing notification with a chronometer and ⏹️ Stop; when it finishes, a notification
  with 📤 Share and ▶️ Open (or ❌ with the reason). The save is a progress-strip task. Every decision and failure is a
  `dewidebug [recorder]` line: consent, plan, encoder and sizes, camera, taps, stop reason, file and bytes.
- **The face bubble is a system overlay window owned by the service**, not a Compose layer in Totum. It is a
  `TextureView` fed by Camera2 (the front camera, mirrored, cropped to a circle, draggable), added with
  `TYPE_APPLICATION_OVERLAY`, so it shows over every app and is captured by the full-screen share. It needs the
  "display over other apps" permission (already declared for Exsurge) and the camera permission; without either, the
  recording goes ahead without it and says so. The camera-typed foreground service is what lets the camera keep
  running while Totum is in the background.
- **Taps:** with `WRITE_SECURE_SETTINGS` granted (once, from a computer: `adb shell pm grant com.dewijones92.totum
  android.permission.WRITE_SECURE_SETTINGS`), the service turns the system's own Show taps on for the recording and
  puts the previous value back, remembering it on disk so a killed process restores it next time. Without that grant
  there is no way for an app to see touches in another app, so taps are drawn as circles by `TapCircles` while Totum
  is on screen. The two are never on together.
- **Rotation is not followed.** The encoder's surface is fixed at the start orientation; a phone turned mid-recording
  is scaled into it.

## Consequences

- Departures from the first design, my call, each for the same reason (the recorder is for other apps as well as
  Totum): the face bubble is an overlay rather than CameraX inside Totum, which also avoids a CameraX dependency and
  the app-size cost; taps can be system-wide when the one-off grant is given.
- **Totum's own sound is not captured as a separate track.** The microphone hears it from the speaker. Capturing it
  cleanly means replacing `MediaRecorder` with a hand-built `MediaCodec` + `AudioPlaybackCapture` + mixer + muxer
  pipeline; that was not built untested, and is the follow-up if the speaker pickup is not good enough.
- A permission list grew: `RECORD_AUDIO`, `CAMERA`, three `FOREGROUND_SERVICE_*` types, `WRITE_SECURE_SETTINGS`
  (only ever granted by `adb`; lint's `ProtectedPermissions` is ignored on it for that reason).
- The recorder cannot start from nothing: `startForeground` with microphone or camera types must happen from a
  visible activity, which is why the dialog always comes first and the tile opens it rather than starting directly.

## Amendment 2026-11-06: findings from the use-case sweep

- **A killed process cleans up at the next start.** `TotumApplication` runs `cleanUpAfterAKilledRecording` after the
  rest of start-up (and only when no recording is running): the system's Show taps is put back when `recorder-taps`
  still remembers a previous value (before, only the service and the dialog restored it, so it stayed on until the
  next recording or dialog), and `OrphanedRecordings` looks in `Movies/Totum` for this app's rows still pending and added
  over a minute ago. A row whose file has bytes and a playable duration (`MediaMetadataRetriever`) is published; any
  other (empty, or `MediaRecorder` killed before the moov box was written) is deleted. Each decision is logged and the
  summary is in reports (`recorder.lastCleanup`).
- **The face bubble says when it is gone.** `FaceBubble` takes a callback; a camera that cannot open, disconnects, errors,
  loses its permission or cannot start a preview removes the bubble (before, the white circle stayed blank), the service
  sets `RecorderStatus.Recording.faceLost` and the ongoing notification drops "🙂 face" for "⚠️ face off: <why>". A bubble
  that never showed (no front camera) is reported the same way from the first notification.
- `recorder_saving` starts with an emoji (ADR 43). Reports carry a `recorder.*` block (status, choices, whether the
  system taps grant is held and whether the taps are left on, the last result, the last clean-up).

## Amendment 2026-12-24: a recording that ends badly says so

`MediaRecorder` had no listeners, so a full phone or an encoder error left "🔴 Recording" up with nothing being recorded, and Stop
then discarded the file as too short. The free space is now looked at every 5 seconds while recording, because
anything on the phone may be filling it, not only this file (`setMaxFileSize` would limit the file alone). At 200 MB left, or on an
encoder error, the recording ends through the same `finish` as Stop, with the reason first in the notification, also when nothing
could be kept. One that starts with less than 210 MB free still gets 10 MB. A file whose encoder did not stop well is judged by
`orphanVerdict`, as after a killed process: playable is kept. "Too short" is only for under 2 seconds, and never for one that stopped
by itself; anything else is told as lost, with the reason. The 200 MB, the 10 MB, the 2 and the 5 seconds are Claude's call.

## Amendment 2026-12-30: the options lie in the page's own window

Now and then the options were lost as they opened from an icon: the screen was dimmed, and no key or tap reached them. `RecorderActivity` was a
see-through page that was still empty, with its options in a second window, an `AlertDialog`. Both ways were opened 872 times each in one
run on GitHub's emulators, half of it beside busy processors. The second window was lost 6 times, the page's own window never. Straight after
the HOME key it was 2 of 233 and 0 of 300; in 361 more HOME itself came over the page, so those say nothing. In 6 of the 8 Android's log says the
same two things: the window gets the focus and, 15 to 34 ms later, loses it with the reason `NO_WINDOW`, just as the opening animation ends. In the other
2 it was gone before it had the focus. Why Android drops it is not known.

So `TotumDialog` draws the same box in the page's own window when the page is nothing but that box, and `setDialogContent` prepares such a page
(dimmed behind, resized for the keyboard). `SendReportActivity` and `RestartClockActivity` were made in the same way and use it too. Everywhere
else `TotumDialog` is the `AlertDialog` it was. For a screen reader it is still a dialog with a title, and nothing lies behind it that could be
reached. With the largest letters, when the buttons no longer fit beside each other, Cancel now comes above the other one and not below it.

Rejected: opening the options without an animation, which hides the moment and leaves two windows; asking for the focus again after a while.
