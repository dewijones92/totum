---
title: A sleep countdown that ends between two items does not stop the next one
kind: todo
status: done 2026-12-25 (ADR 133 amended; not heard on a phone)
priority: low
updated: 2026-12-25
---

# 😴 A sleep countdown that ends between two items does not stop the next one

> **Built 2026-12-25, [ADR 133](../adr/0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md) amended.** The other way round from the fix
> proposed here: the timer waits for what follows and pauses it if it started by itself, so the way the queue advances did not change. A repeated queue or
> group of one item is covered as well; "repeat this one" is not, and still plays on.

When an item ends, the queue looks the next one up before it plays it, which can take seconds for a video. A countdown that
reaches zero in that gap finds an ended item and nothing to pause, turns itself off, and the next item then plays with no
timer. "After this item", "end of album" and "end of chapter" are not affected: the queue asks them as the item ends.

In a report it reads `[sleep] sleep timer done, the countdown ended: nothing was playing to pause [... ended=true ...]`,
followed by a new item starting.

Likely fix: the queue asks the timer once more before it plays an item it was advancing to by itself, and never for one the
person tapped. Not done with [ADR 133's amendment of 24 December](../adr/0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md)
because it changes how the queue advances, not only the timer.
