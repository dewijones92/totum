---
title: A 5-second hold on a button in the fullscreen controls switches the brightness and volume swipes off and on
kind: adr
status: accepted
updated: 2026-12-24
---

# 261. A 5-second hold on a button in the fullscreen controls switches the brightness and volume swipes off and on

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 251](0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md)
  (the padlock, which shares this switch's store and corner), [ADR 45](0045-a-group-asks-before-it-downloads.md) (hold to
  confirm), [ADR 249](0249-a-tap-while-the-video-controls-fade-out-shows-them-and-never-reaches-a-control.md) (the fading
  controls), [ADR 43](0043-every-state-string-starts-with-an-emoji.md) (state strings start with an emoji)
- Source: Dewi, 24 Dec 2026, asked how to disable only the brightness and volume swipes so that a child can use the app
  without them, and for a clear button that a small child would find hard to press, "for e.g. 5 seconds". The place, the look and
  the words are Claude's call.

## Context

The padlock (ADR 251) stops every touch. That suits a child who only watches. It does not suit a child who may use the app:
they need the pause button, the seek bar and the way out of fullscreen, and only the two swipes are a nuisance, because one
stray drag makes the sound loud or the picture dark.

A swipe-only lock was the first idea for ADR 251 and was replaced by the padlock the same day. Both exist now because they do
different jobs: the padlock is "do not touch", this switch is "use it, but not the swipes".

## Decision

1. **One button, beside the padlock**, in the fullscreen controls and only where the padlock is. The icon is a finger swiping
   up and down; with the swipes off, the same icon has a line through it. There is no second switch in Settings.
2. **A 5-second hold, both ways.** A tap, a shorter hold or a finger that slides off changes nothing and says "✋ Hold for 5
   seconds to turn the brightness and volume swipes off" (or on).
3. **The hold shows itself twice**: a ring fills round the button, and large words over the picture count down. The finger
   covers the ring, so the words are what an adult reads.
4. **Off means the two swipes do nothing**, on the phone's sound, a cast device's sound and the brightness, and show no
   readout. Everything else works, the device's own volume keys included. A brightness already chosen stays applied, as with
   the padlock (ADR 251, point 4).
5. **The swipe is still taken while off.** Left alone, a drag that ends on the picture would count as a tap and bring the
   controls up. Whether a swipe counts is settled as it starts.
6. **It is kept** across videos, fullscreen and restarts until switched back, starts as on, and stays on this device: like the
   padlock, it is not in the settings backup.
7. **The padlock's hold leaves this press alone.** It watches the whole stage and would lock the screen at 3 seconds. It now
   skips the one finger that the button is holding; a 3-second hold anywhere else locks as before.
8. **The controls stay up while the button is touched**, and their 3-second wait starts again when the finger lifts.

`GestureLock` keeps both switches, because they are the same kind of thing: something the fullscreen stage stops listening to,
kept until switched back. Its store now holds named flags instead of a pair of methods for each. The file
`totum_gesture_lock` and the key `locked` are unchanged, so a padlock that is on survives the update.

`Modifier.holdToConfirm` over a `HoldState` (`ui/common/HoldState.kt`) is the one hold, taken out of `HoldToConfirmButton`,
which now uses it.

## Consequences

- The seek bar in fullscreen is one button (48 dp) shorter.
- A screen reader's long press switches at once, without the 5 seconds, as `HoldToConfirmButton` already allowed.
- `HoldToConfirmButton` looks and acts as before, with one difference: with Android's animations off its fill used to jump to
  full at once, and it now fills in real time. The countdown needs that.
- A child who can hold a button for 5 seconds can turn the swipes back on. The padlock, or kid mode (ADR 76), is for that child.
- The two holds have different lengths on purpose: 3 seconds for the padlock, 5 for this.
- Written on a machine that cannot build, and not tried on a real device: the instrumented `GestureLockStageTest` in CI is the
  first run.
