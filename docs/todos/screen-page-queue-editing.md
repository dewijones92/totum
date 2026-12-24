---
title: Edit the queue from the PC screen page (remove, reorder, Play next)
kind: todo
status: open
priority: low
updated: 2026-12-22
---

# 📜 Edit the queue from the PC screen page (remove, reorder, Play next)

Scope B of Dewi's request of 22 Dec 2026 (*"see the queue, have play controls, etc., like a full-fledged
experience"*); scope A, seeing the queue, tapping a row to play it and the transport controls, is built
([ADR 254](../adr/0254-the-pc-screen-page-shows-the-phones-queue-and-has-play-controls-the-phone-still-decides.md)).

## What is left

- 🗑️ Remove a row, ↕️ move a row (drag, or move to top or bottom), ⏭️ Play next, and Undo, from the page's queue panel.

## How it should fit (from ADR 254)

- Each is one more `ScreenCommand` read by `readScreenCommand` and sent through `/screen/do`, naming the row by its
  position and its item id as the row tap does, so a row that moved is still found and a gone one is refused in words.
- `ScreenQueue` grows one call per edit, and `PhoneScreenQueue` makes the same `PlaybackQueue` call the Queue tab's
  own action makes (`removeAt`, `move`, `placingNext` for Play next per ADR 195), never a copy; Undo goes through the
  app's one Undo.
- The page reads the rows again on the version change it already watches; nothing new is pushed.
- The Pi's page keeps refusing until a Pi deck offers the same through `ScreenQueue`.
- Tests as ADR 254's: a JVM route test per command, the phone side against a real `PlaybackQueue`, and the bench
  (`tools/cast-bench/screen/queue-screen.sh`) driving the panel.

## Open questions for Dewi

- Should the page ask before removing (the app's Queue tab removes with Undo, no question)?
