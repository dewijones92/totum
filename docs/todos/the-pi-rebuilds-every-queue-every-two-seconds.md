---
title: 🔁 The Pi rebuilds every device's whole queue every two seconds
kind: todo
status: done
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

**Done on 25 December 2026.** The journal now gets a `TargetLook`: the one item the device is at, whether it plays, and its place.
One row is built for each look, however long the queue. While something plays the player is asked for its place once, and not for its length;
before it was asked for the place twice and the length once. Every held device is still looked at, stopped or not. Keeping
the built rows between looks was left out: a row also shows who added it and whether it repeats, and what is kept wrongly is shown wrongly.
The keep-awake loop no longer builds whole states every 10 s either. `TargetDeckLookTest`, `TargetPlaysRouteTest`.

**What was planned.** Give the journal only what it compares (the item, playing, the place), or keep the built entries until the queue
changes.

**The trap.** Skipping decks that are stopped is wrong: the tracker keeps a stopped deck's last item (`TargetPlacement.kt`), so a
resume would be written down as a new play.

