---
title: Padlock and swipes switch: lock the whole screen, or switch off only the brightness and volume swipes
kind: feature
area: player
status: built 2026-12-23, button, tip and swipes switch 2026-12-24, the icon that unlocks 2026-12-26 (ADRs 251, 261, 298; JVM and emulator tests; not tried on a real device)
updated: 2026-12-29
---

# 🔒 Padlock and 🚫 swipes switch (gesture lock)

Decisions: [ADR 251](../adr/0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md) and
[ADR 298](../adr/0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md) (how it is unlocked).
Not the kid lock ([ADR 76](../adr/0076-kid-lock-pins-the-app-to-a-bare-video.md)): that pins the whole app to a
bare video; this leaves the app and the playing video exactly where they were, behind a screen that takes no
touches. Both are unlocked with [the same icon](#the-icon-that-unlocks). (Dewi's first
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
- **While it is on**, the screen takes no touches: taps summon no controls, the seek bar and the buttons
  cannot be reached, vertical drags change neither the brightness nor the volume, and back is ignored. The
  video plays on, and nothing is drawn over it while nobody touches it. A
  brightness chosen before locking stays applied; it just cannot be changed.
- **Turning the device does not leave fullscreen** while it is on, even when turning is what opened it.
  Unlocking in portrait then leaves it, as turning would have.
- **It does not hold Android itself**: the home and recents gestures still work. The kid lock (ADR 76) pins
  the app for that.
- **To unlock, touch the picture and hold the open padlock for 3 seconds** ([below](#the-icon-that-unlocks)). A toast says
  "🔓 Screen unlocked: taps and swipes work again".
- **It stays on** — across videos, out of and back into fullscreen, and across the app or the tablet
  restarting. There is no timeout and no auto-off. The icon is the only way off.
- The windowed (small) player has no button, no hold and no sheet: the lock is a fullscreen thing, and the flag is
  only ever read by the fullscreen stage, so it cannot trap anyone outside the player.

## The icon that unlocks

The same in this lock and in the kid lock over a video.

- **Touch the locked picture anywhere** and an open padlock comes up at the bottom right, where the padlock that locks is, with
  "🔒 Locked / Hold the padlock to unlock" beside it. It also comes up as the lock lands and when a locked
  video opens.
- **Hold it for 3 seconds.** A ring fills round it and the words count down: "⏳ Unlocking / Keep holding: 2".
- **A tap or a shorter hold does not unlock** and says "✋ Keep holding the lock for 3 seconds". The touch that brought the icon
  up never counts, so lift the finger first. A hand that rests on the picture does not matter: another finger can hold the icon.
- **It fades 4 seconds after the last touch.** It stays while a finger is on the screen, and longer for someone who asked Android
  for more time to act.
- **With a screen reader** a double tap on it unlocks.
- **In the kid lock** it is there only while Android has not pinned the app. Pinned, leave by unpinning as Android shows. The
  "👶 Kid mode" badge and the brightness slider come up and go with the same touches.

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

The lock itself is `ui/common/Padlock` (the state: a `StateFlow<Boolean>` seeded from what was kept, written through on every
change, no-op sets write nothing) and `ui/common/PadlockStage` (the hold, the sheet, the icon, back), one seam for every page
with a padlock. The player and the [clock](clock.md) each hold their own `Padlock`, so locking one leaves the other alone.

`ui/player/GestureLock` is the player's, with the swipes switch and the tip beside it, over `GestureLockStore`, which keeps the `GestureLockFlag`s (`locked`, `tip-shown`,
`swipes-off`, and the clock's `clock-locked`) — `SharedPrefsGestureLockStore` (own preferences file `totum_gesture_lock`) in the app, `InMemoryGestureLockStore` in tests and `FakeAppContainer`. The
container exposes it as `AppContainer.gestureLock`, beside `kidLock`. `AppShell` calls `rememberGestureLockControls` and
passes one `GestureLockControls` down through `FullPlayerOverlay` (both overloads) to the fullscreen
`VideoStageWithControls`; a player with no lock passes null and gets no button, hold or tip.
`StageCornerButtons` draws the button. In `PadlockStage`, `Modifier.holdToLock` watches presses in the Initial pass
without consuming them and fires after 3 s still-down and undrifted; locked, `LockedSheet`, over
the whole stage, consumes every touch, `UnlockIcon` lies on it while it is touched,
the controls are hidden and their toggles go quiet, `BackHandler` ignores back, and
`videoAdjustmentGestures` is not attached either (`enabled = fullscreen && !gestureLocked`).
`rememberVideoGestures(fullscreen)` is registered regardless, so an already-chosen session brightness
stays claimed while locked.

The icon is `ui/common/UnlockPeek.kt`, for every locked screen: `UnlockPeek` holds what is shown and until when, `LockedSheet`
feeds it the touches and `UnlockIcon` draws the padlock and its words. `kidlock/KidLockedStage` uses the same three, and its badge
follows the same `UnlockPeek.shown`. The hold is `holdToConfirm`; the ring, the words' look and the count are in
`ui/common/HoldRing.kt`, which the swipes switch uses too.

The swipes switch is `ui/player/SwipesSwitch.kt`: the button, the words and what was last said. Its hold is
`Modifier.holdToConfirm` over a `HoldState` (`ui/common/HoldState.kt`), the same one `HoldToConfirmButton` uses. `HoldState`
knows which finger is on it: `holdToLock` skips that finger, and the controls' auto-hide waits for it. Off,
`videoAdjustmentGestures` still takes the drag and calls `VideoGestureState.ignore`.

## Diagnostics

`gesturelock` lines: `locked from <why>: the screen takes no touches until the unlock icon is held
for 3 s`, `unlocked from <why>: the screen takes touches again`, `already locked|unlocked; asked again
from <why>` for a set that changed nothing, `back pressed while the screen is locked; ignored`, and one
line when the tip is shown. The why is the padlock button, the hold on the picture, the hold on the
unlock icon, or its accessibility action.

The icon adds `locked: <what> shown for <why>` once each time it comes up, and `unlock icon let go after about N of 3000 ms: still
locked`, under `gesturelock` for the player and `kidlock` for the kid lock.

The swipes switch adds `brightness and volume swipes switched off|on from <why>`, `…already off|on; asked again from <why>` and
`swipes button let go after about N of 5000 ms`, all under `gesturelock`; and under `gesture`, one line for each swipe
ignored, with its half, whether it was for the TV and a running count. The state block has `player.padlock` and
`player.brightnessAndVolumeSwipes`, and the first use on a phone is `SWIPES_SWITCHED`.

## Not done / needs a device

- Not looked at on a device by the builder: the hold landing on the stage, the sheet taking every touch
  and the icon unlocking are Compose behaviour, pinned by the instrumented stage test CI runs on the
  emulator; the pictures those tests take (`lock-icon`, `lock-hold`, `kid-lock-icon`) are the CI look.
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

`HoldRingTest` (2, JVM): the countdowns of both holds. `VideoGestureTvVolumeTest` (one more): an ignored swipe sends the TV nothing.

`GestureLockStageTest` (12, instrumented, on the real fullscreen stage). Four on the swipes button: a tap or a 4-second hold
changes nothing; a 5-second hold switches the swipes off without the padlock, and another brings them back (pictures `swipes-hold`,
`swipes-off`); sliding off cancels, and a 3-second hold on the seek bar still locks; the controls stay up during the hold while
playing. Eight on the padlock: a hold on the picture locks, a tap then summons no controls and swipes change neither the music
volume nor the window brightness, and a hold on the icon unlocks; at rest nothing is over the picture, and a touch brings the icon
where the padlock was (pictures `lock-button`, `lock-at-rest`, `lock-icon`); a tap or half a hold does not unlock (`lock-hold`); a
hold that begins with the touch that showed the icon does not, and neither does the old corner; a hand that rests on the picture, also the one that locked it, does not keep another finger from
unlocking; a lock kept from before shows the
icon at once and back is ignored; a screen reader's action unlocks without a hold.
Its setup is copied from `ControlsFadingOutTakeNoTouchTest`.

`TheWayOutOfTheKidLockTest` (4, instrumented): the same icon over the kid lock's video, none when Android has pinned the app, and
the badge and the brightness slider still work. `UnlockPeekTest` (2, instrumented): the icon over a white picture with Android's
animations off, and with the largest letters.
