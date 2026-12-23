---
title: Gesture lock: a long-press turns the brightness and volume swipes off until you turn them back on
kind: feature
area: player
status: built 2026-12-23 (ADR 251; JVM tests written; not run on a device)
updated: 2026-12-23
---

# 🔒 Gesture lock

Decision: [ADR 251](../adr/0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md).
Not the kid lock ([ADR 76](../adr/0076-kid-lock-pins-the-app-to-a-bare-video.md)): that pins the whole app to a
bare video; this leaves the player exactly as it is and takes away only the two adjustment swipes.

## What a person sees

- **Long-press the fullscreen picture** and the lock toggles. A toast says which way it went: "🔒 Gesture lock on:
  brightness and volume swipes are off until you long-press the picture again", or "🔓 Gesture lock off:
  brightness and volume swipes work again".
- **While it is on**, vertical drags on the picture do nothing — no brightness change, no volume change. Tap for
  the controls, seek, play/pause and every button work as before. A dark pill at the top centre of the picture
  reads "🔒 Gesture lock on" the whole time, so the state is never a guess.
- **It stays on** — across videos, out of and back into fullscreen, and across the app or the tablet restarting.
  There is no timeout and no auto-off. The same long-press is the only way off.
- The windowed (small) player has no long-press: the lock is a fullscreen thing, and windowed the drags minimise
  the player rather than adjusting anything.

## Seams

`ui/player/GestureLock` (the state: a `StateFlow<Boolean>` seeded from its store, written through on every
change, no-op sets write nothing) over `GestureLockStore` — `SharedPrefsGestureLockStore` (own preferences file
`totum_gesture_lock`) in the app, `InMemoryGestureLockStore` in tests and `FakeAppContainer`. The container
exposes it as `AppContainer.gestureLock`, beside `kidLock`. `AppShell` collects the flow and passes
`gestureLocked` / `onToggleGestureLock` down through `FullPlayerOverlay` (both overloads) to the fullscreen
`VideoStageWithControls`, which attaches `videoAdjustmentGestures` with `enabled = fullscreen && !gestureLocked`,
turns its stage tap into a `combinedClickable` (tap toggles the controls, long-press toggles the lock) and draws
`GestureLockBadge` while locked.

## Diagnostics

`gesturelock` lines: `locked from <why>: brightness and volume swipes are off until it is switched off`,
`unlocked from <why>: brightness and volume swipes work again`, and `already locked|unlocked; asked again from
<why>` for a set that changed nothing. The toggle from the player passes the why "a long-press on the fullscreen
picture".

## Not done / needs a device

- Not looked at on a device by the builder: the long-press landing on the stage (and not fighting the tap or the
  drag detectors), the badge's placement over the picture, and the drags doing nothing while locked are Compose
  behaviour — the emulator look is the orchestrator's step, per the repo's rule that a Compose change is not
  verified until the screen has been looked at.
- The lock state is device-local and deliberately outside the settings backup (ADR 251): restoring a backup on
  another phone must not lock that phone's screen.

## Tests

`GestureLockTest` (5, JVM): starts unlocked with an empty store; starts locked when the store says so (the
restart case); a toggle writes through to the store at once, both ways; a fresh `GestureLock` over the same store
sees what the last one left; setting the state it already has writes nothing.

Still owed, with the reason: an instrumented stage test for the long-press, the badge and the inert drags — the
stage needs a real player session, so it belongs with the emulator pass above rather than a JVM test that cannot
see any of it.
