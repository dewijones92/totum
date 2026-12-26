---
title: A reminder is a daily alarm that nags, and every time is one tap away
kind: adr
status: accepted
updated: 2026-12-25
---

# 92. A reminder is a daily alarm that nags, and every time is one tap away

- Status: Accepted
- Date: 2026-10-29

## Context

Dewi, 2026-10-29: *"sometimes in the night, I forget to close my fridge … I've had to throw the food the next day a
couple of times … every night it reminds me to close my fridge at 9 PM … visible in the same place that alarms are …
configurable … Also … the daily alarm edit and add UI … I just want to be able to easily change the time or add the
time."* A scout counted the taps: changing an alarm's time took five, behind Edit; "Add a daily alarm" made an alarm
switched off at 17:30 without opening anything; a one-off could only be cancelled.

His answers: the reminder **nags until Done** (a heads-up with a sound at its time, again every 10 minutes, about an
hour, no morning question); **general reminders**, with the fridge as the first; **tap the time** on a card to change
it, with −15/+15, one ➕ sheet for every kind of new alarm, new ones switched on; delete with Undo; one-offs editable;
a new usual time moves every day.

## Decision

- **No third system.** A reminder is a `DailyAlarm` with `kind = REMINDER` (`AlarmKind`, default `ALARM`, so stored
  alarms read as before). The same store, machine, board, page, sheet, diagnostics and stats.
- **In the machine** a reminder's day starts at midnight (not `askAt`) already `Set` for its time, so it never asks.
  At its time it goes to a new state, `Reminding(date, time, nudges, next)`, and emits `Remind(nudge)`, never
  `Ring`; it nudges every `snoozeMinutes` (10 by default) up to `REMINDER_NUDGES` (6), then stays put quietly with the
  notification up. Done (`Dismiss`) ends it as `Done(RANG)`; Snooze hides it until the next nudge; a reminder still
  nagging the next day is put away (`StopReminding`); a snooze after the sixth gives one more, still "6 of 6". Started
  after its time it still nags within its nag window (nag minutes × 6, an hour by default), later it is `MISSED`. Switching an alarm to a reminder mid-question puts the question away; the other way stops the
  nag.
- **An alarm earlier than its first ask** (a 07:00 alarm with the 08:00 ask, made from the ➕ sheet or moved there by
  −15) does not ask that day: like a reminder it is set from midnight and rings (`DailyAlarm.asksOn`, `dayStartsAt`).
  Before, it went to "no answer, no alarm" every day; the board row says "⏰ rings, no question".
- **The board heading** prefers an alarm: a reminder that is merely set (all day, from midnight) only heads the board
  when no alarm rings, is asking or is set, so the pickup's "asking" heading and its "Set it after all" stay
  visible, and a set reminder gets no countdown chip.
- **Android**: a "Reminders" channel at high importance with sound, so it pops up; the nag carries ✅ Done and Snooze.
  A reminder is scheduled as an exact alarm, not an alarm clock (no clock icon in the status bar, no system "next
  alarm"), and the board never heralds it. On the board it is a row like any alarm ("📌 reminder", "🔔 now, until
  done"), its action while nagging is "✅ Close the fridge: done", and while set "Skip 21:00" instead of Change.
- **The fridge** (`DailyAlarm.FRIDGE`: "Close the fridge", 21:00, every day, on) is added once per install by
  `DailyAlarmController`'s `seeds`; the ids already seeded are stored (`seeded`), so deleting it does not bring it back.
- **Editing.** Tapping a card's big time opens the clock straight away; −15/+15 sit beside it; the day initials toggle
  in place; everything rarer is under ⚙️ More (title, Alarm/Reminder, each day's time, the question's choices and ask
  times, or the nag interval), with 🗑️ Delete and an Undo snackbar. `DailyAlarm.retimed` moves every day's own time
  and the choices by the same amount as the usual time; `DailyAlarmController.shift(minutes)` (−15/+15, and the clock, which
  opens on the time the card shows and shifts by the difference) also moves today's set time by the same amount, so an
  answered 18:00 becomes 18:15 rather than the new usual time, or cancels today when the moved time has already gone
  (so the old time cannot still ring). Undo brings back the alarm and its day. A one-off's time and title
  are changed by tapping them (`SetOn` on its date; a time already gone is refused).
- **The ➕ sheet** is the one way to add: title, ⏰ Alarm / 🔔 Reminder, Once / Every day / Weekdays / Choose days;
  Once keeps the +15 min … chips and the day; repeating takes a time. New repeating ones start on
  (`addRepeating`). The clock dialog (`TimePickDialog`, shared) can switch between the dial and typing.

## Amendment (2026-12-25): what a person changes reaches today, and the card says so

A read of the alarms code found five ways in which the page said an alarm was set, or moved, while nothing would ring, or the old
time still would. The rule: **what the card says is what happens, and where a case is unclear it rings and the card says why.** Logged
as decision 110, while Dewi is away.

- **It asks at least once.** With *First ask* at or after *Last ask* no question was ever posted, so the alarm never rang. Now it
  asks once, at the first ask, and that question stays until the alarm's time (`DailyAlarm.asksOnce`). The rule is in the machine,
  so an alarm already stored that way is cured too; the editor says it asks once.
- **Made or switched on after its last ask, before its time: set for today without asking.** That is a person's act: the ➕ sheet,
  the switch, the board's **Turn on**, today's day switched on, and a restore that brings the alarm. Before, the sheet said "set"
  and the day was already over. A phone that was off past the last ask stays as it was: no answer, no alarm.
- **A one-off moved while it rings, is snoozed or nags** is set for its new time and the old ring ends. Before, the page showed the
  new time, nothing was set, and Dismiss deleted it. `retime` answers yes only when it really is set.
- **A new time for today's weekday moves today**, set or answered. One that was moved by hand to another time stays there.
  −15/+15 and the clock still move whatever is set by the same amount.
- **A question that is up follows the new time.** Before, its Yes went on saying, and setting, the old one. It is shown again in
  its place without a sound (`ShowQuestion.quietly`), and that does not count as an ask.
- **A time that has gone ends today** and the card says which time. It is remembered (`Done.gone`), so putting the time back
  brings today back as it was: −15 by mistake, then +15.
- **Today's day switched off** ends an alarm or a reminder that nobody chose for today, and puts an open question away. One a person
  answered or set for today still rings, and the card says why. What already sounds goes on. Switching the day on again brings
  today back. A time that had gone, and that nobody chose for today, ends with its day too, so a later change of time cannot set it.
- **An undone delete brings back what was up**: the question, or a reminder that had nagged for the last time, in its place and
  without a sound (`putBack`), so it can still be answered.
- `DayState.Set.byItself` tells the two apart. A day stored before this counts as chosen, so it rings.
- An alarm made in the evening for the morning is no longer called *missed* on its first day.

The rules are one event, `AlarmEvent.Edited(before, movedBy)`, in the machine; every edit goes through it. Not changed: an alarm that
does not ask (earlier than its first ask) or a reminder, switched on within its grace after its time, still rings or nags at once.

## Consequences

- An alarm and a reminder cannot drift apart: a fix to the board, the store or the page serves both.
- `Reminding` is counted as `RINGING` in the stats log, so a nagged reminder counts as rung.
- The board notification can now carry a reminder's Done action, so a nagging fridge can be cleared from the lock
  screen without opening the app.
- Tests of the amendment: `AsksAtLeastOnceTest`, `AnEditReachesTodayTest` and `OneOffAlarmTest` (`:lib:dailyalarms`),
  `AnAlarmRingsWhenThePageSaysTest` (`:app`), and on the device `TodayFollowsThePageTest` and
  `AnAlarmMadeAfterItsLastAskRingsTest`.
- Tests: `ReminderTest` and `RetimeTest` (`:lib:dailyalarms`), eight controller tests, `AlarmPageEditTest` on the
  device.
