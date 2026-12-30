---
title: Clock — timers you can see across a table, a stopwatch and a big clock
kind: feature
area: side-quest
status: built 2026-12-29, pausing 2026-12-30 (ADRs 337, 357; JVM and emulator tests; not tried on a real device)
updated: 2026-12-30
---

# ⏱️ Clock

Decisions: [ADR 337](../adr/0337-a-clock-that-can-be-read-across-a-table.md), and
[ADR 357](../adr/0357-pausing-a-timer-and-being-in-charge-of-it.md) for pausing. Alarms are elsewhere: [daily alarms](daily-alarms.md).

## Ways in

- **Library → 🧰 Everything in Totum → ⏱️ Clock**, which says when the next timer ends, or that one is paused or has ended. **Settings → ⏱️ Clock**, also through the search.
- The **⏱️ Clock tile** in quick settings, which opens the running timer.
- **📌 Put on my home screen**, in the ⋮ of any timer of yours. Its icon opens the big view, ready, with one big ▶️ Start; or the
  timer itself when it already runs.
- The notification of a running timer, and the "⏳ Timer running" chip in the mini player.

## ⏳ Timers

- **Set any length** from a second to 24 hours: + and − for hours, minutes and seconds (hold to go on), or tap a number and type.
- **⚡ Quick lengths** start at once. The ones you used last come first.
- **My timers**: "🍽️ Meal · 20 min" is there at first. ⋮ changes its name, picture and length, moves it, puts it on the home screen, or
  deletes it (with Undo). "⭐ Keep as my timer" makes a new one.
- **🕡 Until a time**: "until 18:30", today or tomorrow. It is worked out once as a length, so a new wall clock or time zone does not move it.
- **Several at once**, up to 20, with **⏸️ Pause all** and **▶️ Go on all** from two up. Go on all wakes only what Pause all put to sleep.
- **📜 What ended lately**: the last 50, with how long each took and how much of that it was paused, and 🔁 Again. It can be emptied, with Undo.
- **Choices**: a soft sign half-way, a soft sign some minutes before the end (0 to 30, 5 at first), and how long the end sound lasts
  (10 seconds to 5 minutes, 30 seconds at first). A sign is some words and two quiet notes, only while the timer is shown big.

## Pausing, and being in charge

- **Tap the disc** to pause, and again to go on. A paused disc is pale and has a big ⏸️ on it. It says how long it has stood still, and when it
  ends if it goes on now.
- **⋯ More**, in the big view and on the page: **⏸️ Pause for** 1, 2, 5, 10 minutes or any length, after which it goes on by itself with a soft
  sign, also with the screen off; ➖ 1 min (never under five seconds), ➕ 1 min, ➕ 5 min, ⏲️ Set to, 🕡 Until a time; and
  **🏁 Finished early**, which shows the sun and what was to spare, without a sound.
- **Under the padlock**: touch the screen and hold ⏸️ for 3 seconds, beside the padlock. It pauses or goes on, and stays locked.

## The big view

- A disc that shrinks, and the digits. Blue, then yellow from the half, then orange in the last quarter.
- **💡 Screen stays on** or 💤 Screen may go off; **🌙 Dim**. Both are remembered.
- **🔒 Lock**, or hold the picture for 3 seconds: the same padlock as in [the fullscreen player](gesture-lock.md). Only a hold
  on ⏸️ changes anything then, and nothing from the notification, and the screen stays on. It stays locked until somebody holds the padlock for 3
  seconds, also after a restart. It does not hold Android itself: the home gesture still works.
- **The end**: a smiling sun, "🌟 Time's up" and a soft chime. A tap anywhere stops the sound. While locked it says to hold the padlock for
  3 seconds, which unlocks and stops the sound in one go. How long ago it was stands below, small. Then ✅ Done, ➕ 1 min or 🔁 Again.
- A podcast or a film is lowered while it sounds, and comes back. It does not stop. One that is fading out for the sleep timer goes on fading.

## When it cannot ring

| What happened | What it says |
|---|---|
| The alarm volume is 0, Do not disturb holds alarms back, or notifications are off | a line on the page and in the big view, before you rely on it |
| The phone was off at the end | "🌟 Ended at 12:40, while the phone was off"; it sounds only when that was less than 30 minutes ago |
| The phone was busy and noticed it late | "🌟 Ended at 12:40"; it sounds only when that was less than 30 minutes ago |
| The phone restarted and nobody has unlocked it yet | nothing until it is unlocked; Android does not start Totum before that |

## ⏱️ Stopwatch and 🕰️ clock

The stopwatch has laps (up to 500), which can be copied or shared, and it goes on when the page is closed. From three laps the 🐇 quickest and the
🐢 slowest are marked, with the average; the last lap can be taken back, and ⭐ keeps a run with what ended lately. After a restart it says that it
may be a few seconds out. The big clock shows the time and the date, with the same 💡, 🌙 and 🔒.

## Where it is in the code

| What | Where |
|---|---|
| The rules | `:lib:clock`: `ClockMachine`, `TimerMachine`, `PastRun`, `UntilATime`, `Stopwatch`, `BigViewRules` |
| Controller, notifications, the end sound | `app/…/clock/ClockController.kt`, `ClockNotifications.kt`, `TimerEndService.kt`, `LoweredPlayback.kt` |
| The page and the big view | `ClockScreen.kt`, `TimersPart.kt`, `TimerMore.kt`, `PastPart.kt`, `MyTimers.kt`, `BigView.kt`, `BigLayout.kt`, `BigDial.kt` |
| The padlock | `ui/common/Padlock.kt`, `PadlockStage.kt` |
| The chimes | `tools/clock/make_chimes.py` |

The ready-made timers and the choices travel in Totum's own backup. Running timers and what ended lately do not. Android's backup and a move to a new phone
leave the clock's file out, and so does a state dump, because it holds the names somebody typed.
In the log: tag `clock`, "dewidebug clock …" for each change with who asked, and how late an end was noticed.
