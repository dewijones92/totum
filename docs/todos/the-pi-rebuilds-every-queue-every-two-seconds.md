---
title: 🔁 The Pi rebuilds every device's whole queue every two seconds
kind: todo
status: open
priority: medium
area: performance
updated: 2026-12-25
---

# 🔁 The Pi rebuilds every device's whole queue every two seconds

Found by reading the code on 25 December 2026 (a hunt for work done more often than needed). The rates come from the code; no
CPU, battery or disk use was measured.

`TargetDecks` asks every deck for its full `state()` every 2 s (`PLAY_LOOK_EVERY_MS`), playing or not, so the play journal can
notice that something began. `state()` turns every row of the queue into a `TargetEntry` and compares the list with the last one:
1,800 times an hour for each device, and more work the longer the queue.

**What to do.** Give the journal only what it compares (the item, playing, the place), or keep the built entries until the queue
changes.

**The trap.** Skipping decks that are stopped is wrong: the tracker keeps a stopped deck's last item (`TargetPlacement.kt`), so a
resume would be written down as a new play.

**Why it waits.** It is in `TargetDeck`, which the eighth bug hunt is changing.
