---
title: Bedtime arms the one sleep timer, and every sleep timer fades out
kind: adr
status: accepted
updated: 2026-12-25
---

# 133. Bedtime arms the one sleep timer, and every sleep timer fades out

- Status: Accepted
- Date: 2026-11-06

## Context

Dewi, 2026-11-05 (agreed idea, Batch A phase 4): after 22:00 the sleep timer should stop at the end of the current item
and fade out, with the times configurable. The sleep timer already exists (`SleepTimer`: a countdown, "after this item",
"at the end of this album") and the queue already asks it as each item ends. It had no fade, and nothing started it for
you. The weekly-window maths was extracted for the work-apps feature (ADR 124) so a third copy would not be written.

## Decision

- **Bedtime drives the existing `SleepTimer`; it is not a second timer.** `Bedtime` (in the app's `bedtime` package)
  calls `SleepTimer.stopAfterCurrentItem()` when something starts playing during bedtime, so the player's moon button,
  the Quiet-modes chip and the queue's end-of-item question all see an ordinary "after this item" timer.
- **When it arms.** Evaluated when playback starts (or moves on to another item while playing), when bedtime begins
  while something plays (a coroutine sleeps until `BedtimeSettings.nextStart`, re-checked at least every 6 h, and
  worked out afresh whenever playback starts, because a coroutine's wait stops while the phone is asleep: 2026-12-24) and when
  the settings change. The decision is one pure function, `BedtimeSettings.decide` in `:lib:reminders`: switched off,
  outside bedtime, a sleep timer already armed, the kid lock on, a live stream (it never ends) or the timer turned off
  for tonight → skip, with the reason logged (counted, so a busy night does not fill the report); otherwise arm.
- **Bedtime is a night, built from `WeeklyWindow`.** Settings: the nights (days of the week), a start (default 22:00)
  and an end (default 06:00), plus the fade. `WeeklyWindow` holds one range per day, so a night that crosses midnight
  is two windows: the start to midnight on the night's day, and midnight to the end on the next. `runEnd` follows the
  run through midnight, and the night is identified by its end instant. A start before the end (01:00 to 06:00) is one
  window on the same day.
- **Cancelling it sticks for the night.** `SleepTimer.cancel()` (the person's tap) now also emits on `cancellations`;
  internal ends (the item finishing, the timer firing, playback moving off) do not. If the person cancels a timer that
  Bedtime armed, that night's end is remembered and nothing re-arms until the next night. (Amended below: only a cancel
  of the timer Bedtime armed counts, and it is remembered across a process death.) That the cancel sticks for the whole
  night is the coordinator's call; Dewi delegated it, 2026-11-06.
- **Every sleep timer fades, not only bedtime's.** `SleepTimer` takes a fade length (`Bedtime.fade`, default 20 s, 0 =
  off, set on the Bedtime page) and ramps `PlaybackController.setFadeLevel` (the player's own volume, a new port method
  implemented on the Media3 controller and the fake) over the last stretch: a countdown over its final seconds, an
  "after this item" or "end of album" timer over the final seconds of the last item (from its duration, position and
  speed). The level goes back to full the moment the timer ends or is cancelled, so the next play is never silent. No
  fade on a live stream or an item with no known length; those still stop, without a ramp (a cast now fades the TV's
  volume, amended below). Applying it to every timer rather than only bedtime's, over its last 20 s by default, is the
  coordinator's call; Dewi delegated it, 2026-11-06: one timer should behave one way, and a setting can switch it off (a
  fade length of 0 turns it off).
- **Settings** live on a "🌙 Bedtime sleep timer" page, reached from Settings and from the sleep timer's menu, stored as
  JSON (`bedtime_sleep_timer`). It ships **off**.

## Consequences

- A sleeper who wakes at 03:00 and plays something gets the timer again (a fresh play re-arms), unless they cancelled
  the timer earlier that night.
- Skipping to the next item while a bedtime timer waits pauses playback (the sleep timer's existing rule for moving off
  its item), then the next play re-arms it.
- The fade is a linear volume ramp at the player, below any volume boost; audio ducking and the phone's volume are
  separate and untouched.
- `SleepTimer`'s constructor gained a defaulted fade provider and `PlaybackController` gained `setFadeLevel`; both
  existing implementers are updated.
- Unverified until a phone run: that a `MediaController.volume` change reaches the service's player (the command is
  `COMMAND_SET_VOLUME`) and is audible as a fade.

## Amendment 2026-11-13

The fade is no longer "a linear volume ramp": [ADR 166](0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md)
moves it to a shared policy that is steady in how loud it sounds, adds a sleep timer on Pi targets, and logs the start
and end of each fade once.

## Amendment 2026-11-06: findings from the use-case sweep

- **Only a cancel of the timer Bedtime armed declines the night.** Bedtime tags its timer (`SleepTimer.stopAfterCurrentItem(owner)`,
  an opaque `BedtimeArming(runEnd)`), `cancellations` carries the owner of the timer that was cancelled, and Bedtime acts
  only on its own. Before, `armedRunEnd` outlived the timer (it fired, was replaced, or playback moved off), so a later
  manual cancel of any timer turned bedtime off for the whole night. `armedRunEnd` is now also cleared when the timer
  goes away (it is a diagnostic only). A test written first failed on the old code
  (`BedtimeTest`, "a manual cancel after bedtime's own timer fired ...").
- **"Turned off for tonight" survives a process death.** The night's end instant is stored beside the settings
  (`declinedRunEnd` in `bedtime_sleep_timer`) and read at start-up, dropped when already past. It is not in the Drive
  backup. Reverses the earlier "in memory only" call.
- **A cast still arms, and the fade moves the TV's volume.** `decide` never skipped a cast; what was silently skipped was
  the fade. Now, when the item is on a cast device that reports a volume (`PlaybackState.castVolume`), the fade ramps
  the device volume with the existing `setCastVolume` from where it started and puts it back when the timer ends or
  is cancelled. Where the device offers no volume, `[sleep]` logs "no fade: casting to <device>" (once per timer) and
  playback still stops at the end of the item. Unverified on a real TV (a stepped ramp in the TV's own volume steps).
- The status line on the Bedtime page re-reads on a one-minute clock (`rememberTickingNow`), so it moves at the night's
  boundaries within a minute without leaving the page.

## Amendment 2026-12-24: a timer that ends while the stream buffers stops it

Found by reading the code; no report shows it. Every way a timer ends (the countdown, a chapter's end, moving off the
chapter's item, moving off the items) paused with `if (isPlaying) togglePlayPause()`. `isPlaying` is false while a stream
buffers, so nothing was paused, the timer turned itself off, and the sound came back at full volume once the stream had
data. All four now go through one `stopPlayback`, which asks for `setPlaying(false)`: that pauses whatever the player means
to be playing. An item that has already ended is left alone, as before.

Nothing starts it again: the stall watchdog acts only on a player that wants to play, and a rescue already under way keeps
the pause (`RescueIntent`). Each end is logged under `[sleep]` with what it saw: item, playing, buffering, wantsToPlay, ended
and position. A countdown that ends between two items followed on 25 Dec, below.

## Amendment 2026-12-25: a countdown that ends between two items stops the next one

Found by reading the code; no report shows it. When an item ends, the queue looks the next one up before it plays it, which can take seconds. A countdown
that reached zero in that gap found an ended item, had nothing to pause and turned itself off, and the next item then played with no timer.

The timer now waits for what follows, for at most 60 seconds after the item ended, and only when something can follow by itself: auto-play is on, or "repeat this one" is. If the next item started by itself, it is paused.
**One a person started is left alone**: the play says why it started (`PlayReason`), so nothing has to be guessed. The volume goes back up only once that is settled.

The todo proposed the other way round, the queue asking the timer before each automatic play. That needs a question at every place that moves on by itself, and a wrong
answer there stops the queue. This is one method in `SleepTimer`; how the queue advances is unchanged.

| What follows the ended item | What happens |
|---|---|
| the next in the queue, a repeat of the queue or the group (also when that is the same item again), "repeat this one" (auto-play on or off), Explore, a related one, a new upload, the next song of a radio | paused |
| something tapped, Previous, a radio started by hand (the same one too), the same item started again by hand, a play that gives no reason | left alone |
| nothing within the 60 seconds, or auto-play is off without "repeat this one" | the timer ends as it did |

- While it waits, the timer reads 0:00 and can still be cancelled.
- The next item can be heard for a moment before it is paused.
- ⏭ pressed in that gap reads as "the next in the queue", so it is paused too.
- `PlayReason.Radio.carriedOn` says the queue moved on to a radio song by itself; a radio somebody starts does not carry it. The song before it does not
  matter: it may have been tapped in the queue.
- "Repeat this one", or a repeat of a queue or group of one, brings the same item back, and "repeat" may already have been its reason, so neither tells it from a restart by
  hand. `PlaybackState.reasonsGiven` does: it counts the reasons given, an automatic round gives one each time and the play button gives none. The timer
  compares it with the last moment the item was still playing, because a video's round gives its reason before the look-up, which can be before zero.
- "Repeat this one" works with auto-play off, so `followsByItself`, beside `AutoAdvancer`, answers for both whether the timer has anything to wait for.

`[sleep]` says when it waits, for how long and why, and what it did with what followed. Tests: `SleepTimerBetweenItemsTest`, and with the real queue
`ASleepCountdownBetweenTwoItemsStopsTheNextTest`. Not heard on a phone.

## Amendment (2026-12-25): "not tonight" is about the night, whatever its hours become

- What is remembered is the night itself, from its start to its end (`BedtimeNight`), not only when it ended. A new wake time or
  start used to make it look like another night, and the timer came back the same evening.
- New hours belong to the same night while they overlap it. The next night starts after it has ended, so a cancel never reaches it.
  An end stored before this counts as that night.
