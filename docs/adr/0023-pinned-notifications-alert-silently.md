---
title: The Exsurge banner and the alarm board alert silently, so they show on every lock screen, and the board is always pinned
kind: adr
status: superseded in part by 0054 (importance is now high; still silent); amended 2026-12-26 (Turn on)
updated: 2026-12-26
---

# 23. The Exsurge banner and the alarm board alert silently, so they show on every lock screen, and the board is always pinned

- Status: Accepted (amends [ADR 15](0015-exsurge-banner-is-a-live-update.md) and [ADR 21](0021-alarm-board.md))
- Date: 2026-10-08

## Context

Dewi, 2026-10-08: *"make sure the foreground notifications, lock screen notifications are always showing in
Totum for the Exsurge (and alarms), no matter what state it's in"*. His phone runs Android 16 **36.0**; Live
Updates (ADR 15) need 36.1, and report 0.1.587 showed the banner never promoted
(`requested=false promotable=false sdk=36.0`). Both notifications sat on `IMPORTANCE_LOW` channels, which
Android treats as silent, and a Pixel hides silent notifications from the lock screen by default. He chose,
from options put to him: show them, still quiet (rather than wait for 36.1 or change a phone setting); and
pin the alarm board always (rather than only while something is set or asked today).

## Decision

- `reminders/kit/PinnedChannel` makes one kind of channel for both: `IMPORTANCE_DEFAULT` (alerting, so shown
  on the lock screen and always-on display), no sound, no vibration, no badge, public on the lock screen. The
  notifications keep `setOnlyAlertOnce` and `VISIBILITY_PUBLIC`.
- An app cannot raise an existing channel's importance, so both move to new ids, `exsurge_pinned` and
  `dailyalarm_board`; the old `exsurge_banner` and `dailyalarm_set` are deleted when the new ones are made.
- The alarm board is always pinned. `AlarmBoard.heading` replaces `pinned`: Next (an alarm set, snoozed or
  ringing), AskingToday, LaterToday, NothingToday ("No alarm today"), AlarmsOff ("Alarms off", with a
  **Turn on** button that switches every alarm on; amended below) and NoAlarms ("No alarms").
- Because it is always visible, the board is redrawn at the next local midnight (`AlarmBoard.refreshAt`,
  scheduled through the ports), so "tomorrow" never stays "tomorrow".

## Consequences

- Both show on the lock screen on Android 16 36.0 and earlier; on 36.1 they are Live Updates as before.
- They sit in the shade's alert section rather than the silent one, and their icons show in the status bar.
  No sound or buzz.
- A user who had switched the old channels off finds the new ones on.
- `exsurge.bannerChannel` in diagnostics and the board's `dewidebug dailyalarm board pinned=…` line describe
  each channel (`importance=alerting lockScreen=… sound=false vibrates=false appNotificationsOn=…`); the
  board line also carries `heading=` and `refreshAt=`.
- Verified on `totum-api35` with a swipe lock: "Alarms off" and the Exsurge banner shown on the lock screen
  (grouped by Android as one Totum card).

## Amendment (2026-12-26): "Turn on" never guesses which alarm

"Turn on" switched on every alarm, also one that had been off on purpose for months. Logged as decision 116, while Dewi is away.

- **One alarm in the list:** the button says **Turn on** and switches that one on, as before.
- **Several:** the board says "⚪ Alarms off", "Choose which to turn on", and its button **Choose alarms** opens the alarms page,
  where each has its switch. **Open** is left out then: it is the same page.
- **The button is read whole at every size of letters.** Android keeps a notification's buttons on one line and cuts what does not
  fit. Measured on a screen 320 wide: "Choose which to turn on" beside ⚡ Quick alarm was cut even with ordinary letters, and with the
  largest also alone. "Choose alarms" and ⚡ Quick alarm fit side by side up to 1.15 times the ordinary size, and both are cut from 1.3
  on. So with letters larger than 1.15 the board shows **Choose alarms** alone; a new alarm is then one tap further, on the page it opens. (Turn on's own board, with one alarm, still has ⚡ Quick alarm cut at the
  largest sizes, as before.)
- Not chosen: switching on the ones that were on last. Alarms are switched off one at a time, so after two were switched off for
  a holiday "last" is only the second, and the first would stay silent without a word.

`BoardHeading.AlarmsOff` carries the one alarm's id, or none when there are several, and the button carries that id, so a tap can
never reach another alarm.
