---
title: Clock — timers you can see across a table, a stopwatch and a big clock
kind: feature
area: side-quest
status: built 2026-12-29 (ADR 337; JVM and emulator tests; not tried on a real device)
updated: 2026-12-29
---

# ⏱️ Clock

Decision: [ADR 337](../adr/0337-a-clock-that-can-be-read-across-a-table.md). Alarms are elsewhere: [daily alarms](daily-alarms.md).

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
- **Several at once**, up to 20. Each can pause, go on, get a minute more, be **⏲️ set to** any length, start again or go.
- **Choices**: a soft sign half-way, a soft sign some minutes before the end (0 to 30, 5 at first), and how long the end sound lasts
  (10 seconds to 5 minutes, 30 seconds at first). A sign is some words and two quiet notes, only while the timer is shown big.

## The big view

- A disc that shrinks, and the digits. Blue, then yellow from the half, then orange in the last quarter.
- **💡 Screen stays on** or 💤 Screen may go off; **🌙 Dim**. Both are remembered.
- **🔒 Lock**, or hold the picture for 3 seconds: the same padlock as in [the fullscreen player](gesture-lock.md). Nothing on the clock can
  be changed then, not from the notification either, and the screen stays on. It stays locked until somebody holds the padlock for 3
  seconds, also after a restart. It does not hold Android itself: the home gesture still works.
- **The end**: a smiling sun, "🌟 Time's up" and a soft chime. A tap anywhere stops the sound. While locked it says to hold the padlock for
  3 seconds, which unlocks and stops the sound in one go. Then ✅ Done, ➕ 1 min or 🔁 Again.
- A podcast or a film is lowered while it sounds, and comes back. It does not stop. One that is fading out for the sleep timer goes on fading.

## When it cannot ring

| What happened | What it says |
|---|---|
| The alarm volume is 0, Do not disturb holds alarms back, or notifications are off | a line on the page and in the big view, before you rely on it |
| The phone was off at the end | "🌟 Ended at 12:40, while the phone was off"; it sounds only when that was less than 30 minutes ago |
| The phone was busy and noticed it late | "🌟 Ended at 12:40"; it sounds only when that was less than 30 minutes ago |
| The phone restarted and nobody has unlocked it yet | nothing until it is unlocked; Android does not start Totum before that |

## ⏱️ Stopwatch and 🕰️ clock

The stopwatch has laps (up to 500), which can be copied or shared, and it goes on when the page is closed. After a restart it says that it
may be a few seconds out. The big clock shows the time and the date, with the same 💡, 🌙 and 🔒.

## Where it is in the code

| What | Where |
|---|---|
| The rules | `:lib:clock`: `ClockMachine`, `TimerMachine`, `Stopwatch`, `BigViewRules` |
| Controller, notifications, the end sound | `app/…/clock/ClockController.kt`, `ClockNotifications.kt`, `TimerEndService.kt`, `LoweredPlayback.kt` |
| The page and the big view | `ClockScreen.kt`, `TimersPart.kt`, `MyTimers.kt`, `BigView.kt`, `BigLayout.kt`, `BigDial.kt` |
| The padlock | `ui/common/Padlock.kt`, `PadlockStage.kt` |
| The chimes | `tools/clock/make_chimes.py` |

The ready-made timers and the choices travel in Totum's own backup. Running timers do not. Android's backup and a move to a new phone
leave the clock's file out, and so does a state dump, because it holds the names somebody typed.
In the log: tag `clock`, "dewidebug clock …" for each change with who asked, and how late an end was noticed.
