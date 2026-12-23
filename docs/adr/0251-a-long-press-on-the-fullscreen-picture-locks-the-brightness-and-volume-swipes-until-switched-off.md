---
title: A long-press on the fullscreen picture locks the brightness and volume swipes until switched off
kind: adr
status: accepted
updated: 2026-12-23
---

# 251. A long-press on the fullscreen picture locks the brightness and volume swipes until switched off

- Status: Accepted
- Date: 2026-12-23
- Related: [ADR 76](0076-kid-lock-pins-the-app-to-a-bare-video.md) (the kid lock, which this is not: it pins the
  whole app to a bare video, is reached from a controls tile, and unlocks by holding the top-left corner — none of
  which Dewi asked for here); the stage's adjustment gestures (`VideoGestures.kt`, brightness on the left half,
  volume on the right)
- Changes: a new `ui/player/GestureLock.kt` (the state and its store), `AppContainer.gestureLock`, the fullscreen
  stage in `VideoStage.kt` (the long-press, the detached drags, the badge), and the pass-through in
  `FullPlayer.kt` / `PlayerActions.kt` / `AppShell.kt`
- Source: Dewi's request, 2026-12-23: a "kids lock" for the video player — while it is on, the swipes that change
  brightness and volume do nothing; switched on by a long-press on the fullscreen player; on until he switches it
  off himself, and still on after the app or the tablet restarts

## Context

The fullscreen stage takes vertical drags as brightness (left half) and volume (right half). Hand the tablet to a
child and those drags are the first thing that happens: the volume blasts or the picture dims, and the adult has to
take it back to put it right. The existing kid lock (ADR 76) answers a different problem — it removes the whole
app, controls included, and pins Android to it. Dewi asked for the narrow thing: the video and its controls stay
exactly as they are, only the two adjustment swipes stop working.

A lock that quietly turned itself off — at the end of the video, on leaving fullscreen, on a restart — would fail
the one job it has, because the person it is set for is not the person holding the tablet. So the state is kept
in the app's own preferences from the moment it changes, like the other small stores, and a fresh start reads it
back: on means on until the same long-press turns it off.

## Decision

1. **`GestureLock`** holds one boolean. `GestureLockStore` is the persistence seam (an in-memory store for tests
   and the fake container; a SharedPreferences store, file `totum_gesture_lock`, in the app). The state is seeded
   from the store at construction and written through on every change, before the flow moves — there is no later
   flush to lose. Setting the state it already has writes nothing. Every change is a `gesturelock` Diag line
   saying which way it went and why.
2. **The toggle is a long-press on the fullscreen picture.** The stage's tap handler becomes a
   `combinedClickable`: tap still toggles the controls; a long-press (fullscreen only) toggles the lock and shows
   a toast saying which way it went, because the press itself is invisible. The windowed stage gets no long-press:
   windowed, the same drag minimises the player, and the lock is a fullscreen idea.
3. **Locked, the adjustment gestures are not attached** (`enabled = fullscreen && !gestureLocked` on
   `videoAdjustmentGestures`) — the drags do nothing at all rather than being read and ignored, and the stage does
   not claim the window brightness. Everything else — tap for controls, seek, play/pause, the controls themselves —
   works exactly as before.
4. **A badge stays on screen while locked**: a dark pill at the top centre of the fullscreen stage reading
   "🔒 Gesture lock on". It is not a flash at toggle time; the lock outlives the video and the app, so whoever
   picks the tablet up next can see why the swipes do nothing. It is drawn only in fullscreen, where the lock can
   be toggled; the state itself applies whenever the fullscreen stage is next shown.

## Consequences

- The lock is global to the app, not per video or per fullscreen session — one switch, remembered. That is the
  request; a per-video lock would need the adult to set it again every time, which is the failure mode above.
- Kid mode (ADR 76) and this lock are independent and can both be on; the kid lock's stage replaces the whole UI,
  so the gesture lock simply has nothing to draw under it.
- The state is a device-local preference, deliberately not part of the settings backup: it is a lock on this
  tablet's screen, and restoring it onto another phone from a backup would lock a screen nobody locked.
- Not verified on a device by the builder: the Compose half (the long-press landing, the badge, the drags doing
  nothing) needs the emulator look the orchestrator owns; the state half is pinned by `GestureLockTest`.
