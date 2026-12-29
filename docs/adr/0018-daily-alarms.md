---
title: Daily alarms — asked each morning, rung by Totum itself
kind: adr
status: accepted
updated: 2026-12-24
---

# 18. Daily alarms — asked each morning, rung by Totum itself

- Status: Accepted (the per-alarm "Alarm set" notification is replaced by one board: [ADR 21](0021-alarm-board.md))
- Date: 2026-10-07

## Context

Dewi, 2026-10-07: an alarm clock that asks each day whether it should ring, for example an alarm at half past five.
Three rounds of questions and a plan page (signed off "all good crack on") settled the design;
the backlog item is [todos/daily-alarms](../todos/daily-alarms.md).

## Decision

- A **list** of daily alarms (`DailyAlarm`: label, days, usual time, a time per weekday, editable time
  choices, first and last ask, re-ask interval, snooze), shipping with one, "Pick up time" at 17:30,
  **switched off**.
- A pure per-day state machine in `:lib:dailyalarms` (Idle → Asking → Set → Ringing ⇄ Snoozed → Done),
  run by `DailyAlarmController`. Asks at 08:00 on weekdays, again every hour, a last ask at 16:30 that
  stays up until the alarm time; unanswered means no alarm today. Yes (the usual time, a chip, or any
  time from a clock), No, and Change / Cancel once set.
- **Totum rings it itself.** A set alarm uses `setAlarmClock` (Doze-proof, the alarm icon shows); asks use
  exact alarms. Ringing is owned by `RingService`, a `systemExempted` foreground service (allowed for apps
  holding `USE_EXACT_ALARM`), so tone, voice and vibration keep going without the screen: the phone's alarm
  tone, the spoken line "<label>. It's half five." every 9 s (text-to-speech), and a repeating vibration,
  until Dismiss; Snooze is 5 minutes, unlimited. It pauses Totum's playback and resumes it after.
- **The alarm wins over Exsurge**: while one rings, Exsurge holds its takeover and voice (logged); its
  escalating calls bring the takeover back after.
- A ring missed while the phone was off still rings if under 30 minutes late; later is recorded `MISSED`. The same holds
  for one that was cut off while ringing (amendment of 2026-12-24).
- Settings → Daily alarms, and a Quick Settings tile showing today's state.

## Amendment (2026-10-12): set today from the page

Dewi: *"in the alarms page, I wanna be able to turn on an alarm??? not just via the notification"*. Each
alarm card has **Set for today** (time chips, Other time…, Cancel today). It sends a separate
`AlarmEvent.SetToday` rather than widening `Answer`: `Answer` still refuses a day that is idle or has
rung, so a stale morning notification tapped the next day cannot quietly arm an alarm. `SetToday` is
accepted in every state except ringing and snoozed, for today, any day of the week. A time already gone
is refused. Tapping it on an alarm that is off turns the alarm on in the same step
(`DailyAlarmController.setToday`): switching it on through the settings path first ran a tick that
posted the morning question, with its sound, just before the set cancelled it (found by review, shown
by a test of the old sequence). A refused time leaves the alarm off and the page says so.

## Amendment (2026-12-24): a ring that was cut off rings again

A saved `Ringing` was left alone by the tick and by the new day, and had no next wake. So an alarm that was ringing when
the phone died, restarted or updated Totum never rang again, on any day. And `RingService` knew only one alarm: with two
due at once, dismissing one silenced the other, which stayed `Ringing` for ever.

- **The machine is told whether the alarm is sounding** (`DailyAlarmPorts.isSounding`, answered by the alarms `RingService`
  holds in memory, so nothing is after a restart). A `Ringing` that sounds is left alone. One that does not rings again
  within the late-ring grace (30 minutes), and after that is `Done(its date, MISSED)`. A phone already stuck recovers
  at its first tick, and gets that day's question or alarm.
- **The grace is counted from when this ring was due**: its time, or the end of the last snooze (`Ringing.snoozedUntil`).
  A snooze that ends while the phone is off follows the same rule; before, it rang however late the phone came back. It
  holds across midnight too: an alarm set for 23:50 still rings at 00:05.
- **A missed one-off is kept for the day it is found**, not the day it was due. Android ticks more than once as the phone
  starts, and the second tick deleted one missed the evening before, unseen (found by the review; ADR 91 promises it stays).
- **A ring is checked every minute for its half hour**, so a crash of Totum is noticed too. After that a repeating alarm
  wakes at its next day. A clock that says it is before the ring was due (a phone starting with a wrong clock) puts the
  alarm back to waiting.
- **Android lets it ring after a reboot or an update.** An app is exempt from the background-start limit when it receives
  `ACTION_BOOT_COMPLETED` or `ACTION_MY_PACKAGE_REPLACED`, and when an exact alarm wakes it
  ([restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)).
  Android 15 bars six foreground types from a boot receiver (`dataSync`, `camera`, `mediaPlayback`, `phoneCall`,
  `mediaProjection`, `microphone`); `systemExempted` is not one
  ([Android 15](https://developer.android.com/about/versions/15/behavior-changes-15)), and an app holding
  `USE_EXACT_ALARM` may use it. If a start is refused all the same, the alarm does not count as sounding and is tried
  again at the next tick, within a minute. The device test hands the boot action to the receiver; a real reboot is not tested.
- **Each ring is stopped by its alarm's id.** What still sounds takes over the notification, the voice and the ring screen;
  playback resumes only when nothing sounds.
- **Dismissing ends the day that rang**, not the day it is dismissed: after midnight it no longer cancels the new day's
  alarm, and a new day that has already begun is set or asked at once.
- Reminders keep their own rule: a nag is put away at midnight. Exsurge keeps its own player and state (ADRs 2-4).

## Consequences

- Everything is logged under `dewidebug dailyalarm` with the state before and after, the machine's notes
  and the next wake; reports carry `dailyAlarms.*` per alarm.
- The tests run in the normal gate (the plan said opt-in like Exsurge's; the suite is small and fast, so
  a separate workflow was not worth it).
- The first real weekday on the phone is the proof; the emulator cannot show Doze or the phone's alarm
  volume.
