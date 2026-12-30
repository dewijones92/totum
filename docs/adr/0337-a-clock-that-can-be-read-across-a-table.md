---
title: A clock that can be read across a table
kind: adr
status: accepted
updated: 2026-12-30
---

# 337. A clock that can be read across a table

- Status: Accepted. Not yet tried on a real phone or tablet
- Date: 2026-12-29
- Builds on: [ADR 17](0017-reminder-kit-shared-by-side-quests.md) (the reminder kit),
  [ADR 251](0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md) and
  [ADR 298](0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md) (the padlock), [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (no work per tick)

## Context

Totum had alarms, but nothing that counts down. Wanted: a stopwatch, countdown timers, and a button that keeps the screen awake. The main
use is a meal within a set time, seen across a table by everybody at it, on a screen that does not go off and that a stray touch cannot
change. Every length is to be chosen freely.

## Decision

**1. The rules are one pure module, `:lib:clock`.** `ClockMachine.apply(memory, event, now)` answers every question: timers, the
stopwatch, the ready-made timers and the choices. The app's half (`app/…/clock/`) is a side quest on the reminder kit.

**2. Time that passed is counted, not the time on the clock.** A timer remembers what was left at a mark, and a mark has the boot, the
time since the boot and the time on the wall. In one boot the time since the boot counts, so changing the clock or the time zone changes
nothing. After a restart only the wall clock is left, so that is used, and the timer says so when it ended while the phone was off.

**3. It rings as Android's own clock does**: one exact alarm for the soonest end, which also comes in Doze; a foreground service for the
sound; a full-screen notification that opens the big view over the lock screen when the screen is off, and pops down when it is in use, so
a film is not covered. An end that is noticed over 30 minutes late makes no sound.

**4. One sound for all timers that end together**, soft and struck every five seconds, for as long as was chosen (30 seconds at first).
What Totum plays here is lowered through `PlaybackController.lowerForASound` and goes on. The player's loudness has one owner,
`PlayerLoudness`: the sleep timer's fade times a quarter while any sound asks for room. So a chime never lifts a player that is fading out
for sleep, and it stays lowered until the last sound is over. Asking Android for room would have paused it,
because talk pauses where music is lowered. Other apps are asked in the usual way.

**5. The big view is a disc that shrinks**, for somebody who cannot read numbers, with the digits beside it. Its edge moves as a clock's
hand does. The colour goes from blue to yellow at the half and to orange at the last quarter. These three differ for colour-blind eyes too,
and never carry the message alone, because the disc has shrunk as well. Nothing flashes. The end is a smiling sun and "Time's up", and no
word says that somebody was too slow.

**6. The padlock is one seam now, `Padlock` and `PadlockStage`**, which the fullscreen player and the clock share. Each has its own flag, so
locking a film does not lock the clock. While the clock is locked the controller itself refuses every change, whoever asks: the page, a
notification or a later door ([ADR 357](0357-pausing-a-timer-and-being-in-charge-of-it.md) lets one thing through: a pause, by a hold in the
big view). The end still comes. Unlocking also stops the sound, so an adult does one thing and not two.

**7. 💡 is the kit's `HoldScreen`**, on at first and remembered. A locked clock keeps the screen on whatever 💡 says. Ten minutes after an
end the screen may sleep. Against burn-in the picture moves by a few pixels each minute, and 🌙 dims it.

**8. The time is read where it is drawn.** The disc reads it in the draw phase, and a step is 1/720 of the length and at most a second.
Nothing ticks while the page is not on the screen: the notification counts by itself, and one alarm waits.

Rejected: a timer in the playback service, which would live and die with a film; `AlarmManager.setAlarmClock`, which puts an alarm icon in
the status bar for each boiled egg; a second lock of the clock's own; a red disc and a bell.

## Consequences

- The lock does not pin the app: the home gesture still works, as with a film. Offering that as well is a
  [todo](../todos/clock-lock-can-also-keep-the-app-open.md).
- After a restart nothing rings before the phone is unlocked for the first time, because Android does not start Totum until then.
- While Totum is pinned by the kid lock, a timer sounds but the big view does not come up over the film
  ([todo](../todos/clock-lock-can-also-keep-the-app-open.md)).
- The two chimes are made of sine waves by `tools/clock/make_chimes.py`, so nobody else's recording is in the app.
- A report has each timer's state and how late the last end was noticed (`clock.lastEnd`), and never its name. The file that holds the names
  is left out of a state dump and of Android's own backup, so on a new phone own timers come back only from Totum's backup.

## What the runs showed

On GitHub, on an emulator with Android 15 ([run](https://github.com/dewijones92/totum/actions/runs/52466270688)):

- A timer of 12 seconds, started before the screen went off, ended within 5 seconds of its time, sounded as an alarm, lit the screen with the
  big view, and went quiet after the 15 seconds chosen for it. Without the line that plays the chime the test says "no alarm sound".
- The first version of the big view was one single thing for a screen reader, because the tap that stops the sound lay over the whole page
  all the time. It lies there only while something sounds now.
- 18 safeguards were taken out, 13 one at a time for the unit tests and 5 together on the emulator. For 16 a test turned red. For the locked clock's choice of
  timer the test was too weak and was made stricter. The last was a rule that made the disc's full size grow with every added minute. No test
  missed it, so it went.

Not tried: a real phone or tablet, a real night in Doze, a real restart, and how loud the chime is in a room.

Tests: `:lib:clock` (counting, asking, ready-made timers, stopwatch, the rules of the big view, the codec); `:app` `ClockControllerTest`,
`LoweredPlaybackTest`, `EndSoundTroubleTest`, `TheDiscCanBeSeenTest`, `WhatTheBigViewShowsTest`, `PadlockTest`; `:core:playback`
`PlayerLoudnessTest`, `SleepTimerFadeTest`; instrumented `TheBigClockTest`, `ATimerEndsWithTheScreenOffTest`.
