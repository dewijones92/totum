---
title: Padlock and swipes switch: lock the whole screen, or switch off only the brightness and volume swipes
kind: feature
area: player
status: built 2026-12-23, button, tip and swipes switch 2026-12-24 (ADRs 251, 261; JVM and emulator tests; not tried on a real device)
updated: 2026-12-24
---

# 🔒 Padlock and 🚫 swipes switch (gesture lock)

Decision: [ADR 251](../adr/0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md).
Not the kid lock ([ADR 76](../adr/0076-kid-lock-pins-the-app-to-a-bare-video.md)): that pins the whole app to a
bare video; this leaves the app and the playing video exactly where they were, behind a screen that takes no
touches. Its unlock — a 3-second hold on the top-left corner — is borrowed from the kid lock. (Dewi's first
shape, the same day, locked only the brightness and volume swipes; he replaced it with this padlock before
either shipped. It came back the next day as the [swipes switch](#the-swipes-switch), because it does a different job.)

| You want a child to… | Use |
|---|---|
| watch, and touch nothing | 🔒 the padlock |
| use the player, but not change the brightness or the sound by swiping | 🚫 the swipes switch |

## What a person sees

- **Tap the padlock button** in the fullscreen controls, beside the way out of fullscreen, and the screen
  locks. The first unlocked fullscreen video on a device shows a one-off tip that points at it: "🔒 Tap the
  padlock to lock the screen for a child".
- **Or hold the fullscreen picture for 3 seconds.** A shorter press, or one that wanders, does nothing at
  all — there is no long-press toggle anymore.
- **The badge says how to unlock** for 5 seconds as the lock lands, and again whenever the locked screen is
  touched: "🔒 Screen locked / To unlock, hold the top-left corner for 3 seconds".
- **While it is on**, the screen takes no touches: taps summon no controls, the seek bar and the buttons
  cannot be reached, vertical drags change neither the brightness nor the volume, and back is ignored. The
  video plays on. A dark pill at the top centre of the picture reads "🔒 Screen locked" the whole time,
  and it covers nothing — the title lives in the controls, which are hidden and cannot be summoned. A
  brightness chosen before locking stays applied; it just cannot be changed.
- **Turning the device does not leave fullscreen** while it is on, even when turning is what opened it.
  Unlocking in portrait then leaves it, as turning would have.
- **It does not hold Android itself**: the home and recents gestures still work. The kid lock (ADR 76) pins
  the app for that.
- **Hold the top-left corner of the stage for 3 seconds** and it unlocks, with a toast: "🔓 Screen
  unlocked: taps and swipes work again". The corner is small and unmarked on purpose.
- **It stays on** — across videos, out of and back into fullscreen, and across the app or the tablet
  restarting. There is no timeout and no auto-off. The corner hold is the only way off.
- The windowed (small) player has no button, no hold and no sheet: the lock is a fullscreen thing, and the flag is
  only ever read by the fullscreen stage, so it cannot trap anyone outside the player.

## The swipes switch

Decision: [ADR 261](../adr/0261-a-5-second-hold-switches-the-brightness-and-volume-swipes-off-and-on.md).

- **Hold the button to the left of the padlock for 5 seconds** and the brightness and volume swipes are off. Hold it for 5
  seconds again and they are back. The button shows a finger swiping up and down, with a line through it while they are off.
- **While it is held**, a ring fills round it and large words over the picture count down: "⏳ Turning the brightness and
  volume swipes off / Keep holding: 3". Then: "🚫 Brightness and volume swipes are off".
- **A tap, a shorter hold or a finger that slides off changes nothing** and says "✋ Hold for 5 seconds to turn the brightness
  and volume swipes off".
- **Off, only those two swipes stop**, a cast device's sound included. Taps, the seek bar, the buttons, the padlock and the
  device's own volume keys work as before. A brightness already chosen stays.
- **It is kept** until switched back, across videos and restarts, on this device only.
- The controls stay up while the button is held, and the hold never sets off the padlock.

## Seams

`ui/player/GestureLock` (the state: a `StateFlow<Boolean>` seeded from its store, written through on every
change, no-op sets write nothing) over `GestureLockStore`, which keeps the `GestureLockFlag`s (`locked`, `tip-shown`,
`swipes-off`) — `SharedPrefsGestureLockStore` (own preferences file `totum_gesture_lock`) in the app, `InMemoryGestureLockStore` in tests and `FakeAppContainer`. The
container exposes it as `AppContainer.gestureLock`, beside `kidLock`. `AppShell` calls `rememberGestureLockControls` and
passes one `GestureLockControls` down through `FullPlayerOverlay` (both overloads) to the fullscreen
`VideoStageWithControls`; a player with no lock passes null and gets no button, hold or tip.
`StageCornerButtons` draws the button. There, `Modifier.holdToLock` watches presses in the Initial pass
without consuming them and fires after 3 s still-down and undrifted; locked, `GestureLockOverlay` — a sheet
over the whole stage — consumes every touch, `GestureLockUnlockCorner` (72dp, top-left) is its one hole,
the controls are hidden and their toggles go quiet, `BackHandler` ignores back, and
`videoAdjustmentGestures` is not attached either (`enabled = fullscreen && !gestureLocked`).
`rememberVideoGestures(fullscreen)` is registered regardless, so an already-chosen session brightness
stays claimed while locked. `GestureLockBadge` is drawn while locked.

The swipes switch is `ui/player/SwipesSwitch.kt`: the button, the words and what was last said. Its hold is
`Modifier.holdToConfirm` over a `HoldState` (`ui/common/HoldState.kt`), the same one `HoldToConfirmButton` uses. `HoldState`
knows which finger is on it: `holdToLock` skips that finger, and the controls' auto-hide waits for it. Off,
`videoAdjustmentGestures` still takes the drag and calls `VideoGestureState.ignore`.

## Diagnostics

`gesturelock` lines: `locked from <why>: the screen takes no touches until the top-left corner is held
for 3 s`, `unlocked from <why>: the screen takes touches again`, `already locked|unlocked; asked again
from <why>` for a set that changed nothing, `back pressed while the screen is locked; ignored`, and one
line when the tip is shown. The why is the padlock button, the hold on the picture, or the hold on the
top-left corner.

The swipes switch adds `brightness and volume swipes switched off|on from <why>`, `…already off|on; asked again from <why>` and
`swipes button let go after about N of 5000 ms`, all under `gesturelock`; and under `gesture`, one line for each swipe
ignored, with its half, whether it was for the TV and a running count. The state block has `player.padlock` and
`player.brightnessAndVolumeSwipes`, and the first use on a phone is `SWIPES_SWITCHED`.

## Not done / needs a device

- Not looked at on a device by the builder: the hold landing on the stage, the sheet taking every touch
  and the corner unlocking are Compose behaviour, pinned by the instrumented stage test CI runs on the
  emulator; the PR's evidence screenshot (`lock-badge`, taken by that test while locked) is the CI look.
  The look at the real screen is still the orchestrator's step, per the repo's rule that a Compose change
  is not verified until the screen has been looked at.
- The lock state is device-local and deliberately outside the settings backup (ADR 251): restoring a
  backup on another phone must not lock that phone's screen.

## Tests

`FullscreenModeTest` (4, JVM): turning opens and closes fullscreen; turning while locked does not close it, and
unlocking in portrait does; fullscreen from the button stays; audio is not opened by turning.

`GestureLockTest` (12, JVM): the swipes are on by default, stay off or on after a restart, write nothing when nothing
changes, and never change the padlock or the other way round; the saved names do not change; what a report says; the tip is
given once, also after a restart; starts unlocked with an empty store; starts locked when the store says so (the
restart case); a toggle writes through to the store at once, both ways; a fresh `GestureLock` over the
same store sees what the last one left; setting the state it already has writes nothing.

`GestureLockPreferencesTest` (2, instrumented): the swipes choice is read back from the preferences file on disk, both
ways; a padlock set by the version before the swipes switch is still on.

`SwipesSwitchTest` (1, JVM): the countdown. `VideoGestureTvVolumeTest` (one more): an ignored swipe sends the TV nothing.

`GestureLockStageTest` (6, instrumented): a tap or a 4-second hold on the swipes button changes nothing; a 5-second hold
switches the swipes off without the padlock, and another brings them back (pictures `swipes-hold`, `swipes-off`); sliding off
cancels, and a 3-second hold on the seek bar still locks; the controls stay up during the hold while playing. Also: the padlock button locks, the badge says how to unlock, goes short
and says it again at a touch; and on the real fullscreen stage, taps toggle the controls; a
3-second hold locks — the badge is up, a tap summons no controls, and swipes on either half change
neither the music volume nor the window brightness — `TestShots.take("lock-badge")` is taken while
locked, and a 3-second hold on the top-left corner unlocks, after which a tap brings the controls back.
Its setup is copied from `ControlsFadingOutTakeNoTouchTest`.
