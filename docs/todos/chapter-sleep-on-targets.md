---
title: End-of-chapter sleep, and a Moments tile, on a Pi target
kind: todo
status: open 2026-12-11 (wave E pack I1; ADR 232; Dewi's call whether it is wanted)
priority: low
updated: 2026-12-11
---

# End-of-chapter sleep, and a Moments tile, on a Pi target

The phone's sleep timer offers "end of chapter" when the playing item has chapters ([bedtime-sleep-timer](../features/bedtime-sleep-timer.md)).
A target's sleep timer (the Pi, ADR 166) offers only the existing choices, and the player over a target shows no Moments
tile (the `LocalMoments` host is null there, the way the Trail is).

Why not now: a target sleep runs on the Pi (`TargetDeck`, `SleepFade`) and needs the chapter list on the wire (`TargetRules`)
and the rule re-used from `ChapterBoundaries` (`:core:domain`, already shared with the CLI). It is a protocol change, so it
is a decision, not a quiet add.

Moments over a target need the target's position and item id, which `TargetState` already carries; the missing part is the
tile's host.
