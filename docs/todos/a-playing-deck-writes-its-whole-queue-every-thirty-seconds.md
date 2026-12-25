---
title: 💾 A playing device writes its whole queue to the Pi's disk every 30 seconds
kind: todo
status: open
priority: medium
area: performance
updated: 2026-12-25
---

# 💾 A playing device writes its whole queue to the Pi's disk every 30 seconds

Found by reading the code on 25 December 2026 (a hunt for work done more often than needed). The rates come from the code; no
CPU, battery or disk use was measured.

`TargetDeck.tick()` runs every 30 s while a device plays and calls `save()`, which writes the whole deck, every row of the queue
included, to one JSON file. Only the place has changed. That is 120 whole writes an hour for each playing device.

**What to do.** Save the place in a small file of its own, and the queue only when it changes. The place must survive a restart as
well as it does now (`TargetDeckRestartPlaceTest`).

**Why it waits.** It is in `TargetDeck`, which the eighth bug hunt is changing.
