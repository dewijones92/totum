---
title: A 3-second hold on the fullscreen picture padlocks the screen; a 3-second hold on the top-left corner unlocks it
kind: adr
status: accepted
updated: 2026-12-26
---

# 251. A 3-second hold on the fullscreen picture padlocks the screen; a 3-second hold on the top-left corner unlocks it

- Status: Accepted; the way to unlock and the badge (points 5, 6 and part of 8) are replaced by [ADR 298](0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md): an icon
  that comes up at a touch, and nothing over the picture at rest
- Date: 2026-12-23
- Related: [ADR 76](0076-kid-lock-pins-the-app-to-a-bare-video.md) (the kid lock: it pins the whole app to a
  bare video, is reached from a controls tile, and is not persisted — but its unlock, a 3-second hold on the
  top-left corner, is this lock's unlock too); the stage's adjustment gestures (`VideoGestures.kt`, brightness
  on the left half, volume on the right); [ADR 261](0261-a-5-second-hold-switches-the-brightness-and-volume-swipes-off-and-on.md) (the switch for those two swipes alone, which
  came back the next day as a button beside this one, because it does a different job)
- Changes: a new `ui/player/GestureLock.kt` (the state and its store), `AppContainer.gestureLock`, the
  fullscreen stage in `VideoStage.kt` (the hold that locks, the sheet that takes every touch, the unlock
  corner, the badge), and the pass-through in `FullPlayer.kt` / `PlayerActions.kt` / `AppShell.kt`
- Source: Dewi's request, 2026-12-23: a "kids lock" for the video player. His first shape was narrow — only
  the brightness and volume swipes stop, everything else keeps working — and he replaced it the same day
  with the padlock below: while it is on, the screen takes no touches at all; on and off are both 3-second
  holds; and it is still on after the app or the tablet restarts.

## Context

The fullscreen stage takes vertical drags as brightness (left half) and volume (right half), and taps summon
the controls. Hand the tablet to a child and all of that is the first thing that happens: the volume blasts,
the picture dims, playback stops, something else gets tapped. The existing kid lock (ADR 76) answers a
different problem — it removes the whole app, controls included, and pins Android to it. Dewi asked for the
app left in place, playing, behind a screen that does not listen.

A lock that quietly turned itself off — at the end of the video, on leaving fullscreen, on a restart — would
fail the one job it has, because the person it is set for is not the person holding the tablet. So the state
is kept in the app's own preferences from the moment it changes, like the other small stores, and a fresh
start reads it back: on means on until the corner hold turns it off.

## Decision

1. **`GestureLock`** holds one boolean. `GestureLockStore` is the persistence seam (an in-memory store for
   tests and the fake container; a SharedPreferences store, file `totum_gesture_lock`, in the app). The state
   is seeded from the store at construction and written through on every change, before the flow moves —
   there is no later flush to lose. Setting the state it already has writes nothing. Every change is a
   `gesturelock` Diag line saying which way it went and why.
2. **The way on is a sustained 3-second hold on the fullscreen picture.** The stage watches presses in the
   Initial pass without consuming them (`Modifier.holdToLock` in `VideoStage.kt`): a press still down, and
   not drifted past the touch slop, when the 3 seconds run out locks the screen and shows a toast, because
   the hold itself is invisible. A press that lifts or wanders sooner is just a press — a plain long-press
   does nothing, and taps and drags are untouched until the hold lands. The windowed stage gets no hold:
   windowed, the same drag minimises the player, and the lock is a fullscreen idea.
3. **Locked, a sheet over the stage takes every touch and does nothing with it** (`GestureLockOverlay`):
   no controls — they are hidden as the lock lands and cannot be summoned — no seek, no play/pause, and no
   brightness or volume drags; back is ignored too, so the player cannot be backed out of either. The
   adjustment gestures are also not attached (`enabled = fullscreen && !gestureLocked` on
   `videoAdjustmentGestures`), so the drags are gone twice over. Playback itself is untouched: the video
   plays on.
4. **The stage still claims the window brightness while locked.** `rememberVideoGestures(fullscreen)` is
   registered whatever the lock says, so an already-chosen session brightness (see `ChosenBrightness`)
   remains applied for as long as a fullscreen stage is on screen, locked or not. What the lock stops is
   changing it: the drags that would choose a new one cannot be reached. (The first draft of this ADR said
   the locked stage "does not claim the window brightness". That was wrong — the review of the swipe-only
   version caught the code and the ADR disagreeing, and the code's behaviour is the intended one, so the
   ADR now says what the code does.)
5. **The only way off is a sustained 3-second hold on the top-left corner of the stage** — a 72dp corner,
   unmarked, mirroring the kid lock's unlock corner (`KidLockedStage`). A hold anywhere on the picture
   could be made by the child the lock is set for; a small corner is the one place a child's hand does not
   rest for 3 seconds. The toast at lock time says where it is, and a toast confirms the unlock.
6. **A badge stays on screen while locked**: a dark pill at the top centre of the fullscreen stage reading
   "🔒 Screen locked". It is not a flash at toggle time; the lock outlives the video and the app, so
   whoever picks the tablet up next can see the screen is locked. It is also the only thing at the top of
   the picture while locked — the title sits in the controls, which cannot be summoned — so it covers
   nothing. It is drawn only in fullscreen, where the lock can be toggled; the state itself applies
   whenever the fullscreen stage is next shown.
7. **Turning the device does not leave fullscreen while locked** (`fullscreenModeAfter`). Fullscreen opened by
   turning to landscape normally closes on turning back, and the windowed player has no lock, so a child
   turning the tablet would have been out with every control live. Unlocking in portrait closes it then.
8. **Amended 2026-12-24: the lock can be seen.** Dewi installed the first version and could not find it,
   because nothing on the screen said it was there. A padlock button now sits in the fullscreen controls
   beside the way out of fullscreen, and one tap locks; the hold still works. A one-off tip points at the
   button. The badge says how to unlock as the lock lands and at every touch while locked; that replaces the
   toast at lock time, which was shown once and is cut to two lines by Android. Unlocking stays the corner
   hold alone: a child who can tap a button must not be able to tap the lock off. A player with no lock
   (another device's) gets no button and no hold.

## Consequences

- The lock is global to the app, not per video or per fullscreen session — one switch, remembered. That is
  the request; a per-video lock would need the adult to set it again every time, which is the failure mode
  above.
- The flag applies only to the fullscreen stage, so the lock cannot trap anyone outside the player: the
  windowed player and the rest of the app never read it, and in fullscreen the corner hold is always there.
- Kid mode (ADR 76) and this lock are independent and can both be on; the kid lock's stage replaces the
  whole UI, so the padlock simply has nothing to draw under it.
- The state is a device-local preference, deliberately not part of the settings backup: it is a lock on
  this tablet's screen, and restoring it onto another phone from a backup would lock a screen nobody
  locked.
- Not verified on a device by the builder: the Compose half (the hold landing, the sheet taking every
  touch, the corner unlocking) is pinned by the instrumented `GestureLockStageTest`, which CI runs on the
  emulator; the state half is pinned by `GestureLockTest`.
