---
title: Pausing a timer, and being in charge of it
kind: adr
status: accepted
updated: 2026-12-30
---

# 357. Pausing a timer, and being in charge of it

- Status: Accepted. Not yet tried on a real phone or tablet
- Date: 2026-12-30
- Builds on: [ADR 337](0337-a-clock-that-can-be-read-across-a-table.md) (the clock), [ADR 298](0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md)
  (the hold on the padlock), [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (no work per tick)
- Changes: ADR 337, point 6. A locked clock takes one change now: a pause, by a hold

## Context

A timer of ADR 337 could be paused, but only by a button among others, and a paused one looked like a running one from across the table: the
same disc, with a word under it that not everybody at the table can read. Wanted: pausing that is richer and easy to find, and whatever else
puts somebody in charge of a timer. The use to judge by is the same: a meal timer seen across a table, on a locked screen, by somebody who
may not read yet.

## Decision

**1. The disc itself is the pause button.** A tap on it pauses, and the next goes on. While the end sounds a tap still stops the sound, and
while the clock is locked a tap does nothing. A press that is held is on its way to the padlock, so it never pauses when it is let go early.
A paused disc stands still, turns pale and has a big ⏸️ on it: a shape, not a word and not only a colour.

**2. The big view keeps the one button that matters, ⏸️ or ▶️. The rest is one tap away behind "More".** Nothing may crowd out the disc.

**3. "Pause for…" goes on by itself.** 1, 2, 5, 10 minutes or any length. The paused timer remembers when it was paused, as a mark of ADR 337
(boot, time since the boot, time on the wall), and after how long it goes on. The one exact alarm is for whatever comes first, an end or a
going on, so it also holds with the screen off and over a restart. When it is noticed late, the timer went on when it should have, and not
when it was noticed: the pause is counted as asked. It goes on with the soft sign, and only when it is noticed within a minute, because a
sign that comes later says nothing true. Pausing it once more takes the time away, and then it waits for somebody.

**4. A paused timer says how long already, and when it ends if it goes on now.**

**5. "Pause all" and "Go on all"**, from two timers up. Each timer remembers whether Pause all put it to sleep, and Go on all wakes only
those. One that was paused by hand stays asleep. One that goes on by itself keeps its own time and is left alone by both.

**6. Under the padlock, holding ⏸️ for three seconds pauses, and ▶️ goes on.** It is the hold of the unlock icon, in the same piece of code,
beside that icon, and it shows and fades with it. The clock stays locked. This is the only change a locked clock takes, and only from there:
the controller has a door of its own for it, which knows nothing but pause and go on. Notifications, other apps and the rest of the page
are refused as before.

**7. ➖ 1 min stands beside ➕ 1 min, and there is ➕ 5 min.** ➖ stops at five seconds and never ends a timer; with less than that left it does nothing.

**8. "Until 18:30" is a length, worked out once, when it is set.** It is the next time the clock on the wall shows that time, so also
tomorrow, and over a night on which the clocks change it is the true number of hours. From then on it is a timer like any other, and ADR 337
holds: what passed is counted. So when somebody changes the phone's clock or takes it into another time zone, the timer ends after the same
stretch of time, and "ends at" shows the new time for it. A pause moves the end as well. Rejected: a timer that follows the wall. It would
jump, or end at once, for somebody who watches a disc, and it would be a second kind of timer beside the first.

**9. "🏁 Finished early" ends a timer before its time**, with the same sun and what was to spare: "6 min 20 s to spare". It makes no sound. No
word anywhere says that somebody was too slow. Other apps that listen hear "ended early", as when a timer is deleted.

**10. After an end the page says how long ago that was**, small, once a minute.

**11. "📜 What ended lately" keeps the last 50**: how long each took, how long of that it was paused, and 🔁 Again. A timer counts both as it goes.
One that was already running when this came to the phone has no such count, and then the list says only its length: no guess. A minute more
after the end is the same run, so it stays one line. Deleting a timer before its end leaves nothing there. The list can be emptied, with Undo.
It lies in the clock's own file, so it is in no report, no state dump and not in Android's backup, and Totum's own backup leaves it out too.

**12. The stopwatch marks the quickest and the slowest lap**, from three laps up and only when they differ, shows the average, takes the last
lap back, and a run can be kept in the same list. The list keeps the numbers of a run and not each lap.

## Consequences

- Who touches an unlocked disc pauses it. For a timer on a table the padlock is there, and the disc says so when it is paused.
- Timers, ready-made ones and choices kept by the version before load as they were. A test has the text that version wrote.
- Not now: [pausing a timer on another device](../todos/pause-a-timer-on-another-device.md), [the clock on Totum TV](../todos/clock-on-totum-tv.md),
  [a widget on the home screen](../todos/a-timer-widget-on-the-home-screen.md).
