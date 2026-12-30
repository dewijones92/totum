---
title: The clock's padlock can also keep Totum open
kind: todo
area: side-quest
priority: low
status: open
updated: 2026-12-29
---

# 📌 The clock's padlock can also keep Totum open

The padlock of the [clock](../features/clock.md) takes every touch, but the home gesture still works, as in the player. The kid lock pins the
app with Android's own pinning. The clock could offer "📌 Also keep the app open" when it locks.

- `KidLockWindow` does the pinning now, for one activity, with its question from Android, its turning of the screen and its way out. That has to
  become a piece of its own first. `OverAPin` is something else: it brings an alarm over an app that is pinned.
- Beside it: while the kid lock has Totum pinned, a timer that ends only sounds. `RingService` shows its page there through `OverAPin.open`,
  and `TimerEndService` could do the same.
