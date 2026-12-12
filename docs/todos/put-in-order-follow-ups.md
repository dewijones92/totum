---
title: 🔢 Put in order follow-ups
kind: todo
area: queue
priority: low
status: open 2026-12-11 (wave E pack N; built and unit-tested, not yet seen on a device; these are what it leaves)
updated: 2026-12-12
---

# 🔢 Put in order follow-ups

[ADR 233](../adr/0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md) ships the numbering mode on the
phone's Queue tab and on a device's. What it leaves, none of it decided by Dewi:

- **Seen on a device.** The builder could not run the emulator. The orchestrator's first run of the instrumented tests found
  the labelled header button made the header three lines (now an icon) and one `PutInOrderTest` failing on a badge
  assertion (the test now reads the badge from the unmerged tree and scrolls each row into view). Still to look at by eye: the
  badge over the artwork and the bar's wording at 360 dp.
- **The Pi must be on this build** before a device can be put in order; an older Pi does not know the two new `TargetAction`s.
- **A device's Undo does not check the device is as Done left it** (the phone only polls it). It restores by ids and appends
  anything added since; a stricter check would need the deck to hold the previous order itself.
- **The player's Up next has no "Put in order"**: it has no numbering surface. If wanted, its long-press sheet could open the
  Queue tab in the mode with that row as 1.
- **Cost on a 5,860-row queue** of numbering from the tail: up to one position-only update per row in one transaction, the same
  as a Play next near the front. Not timed on a device; `sparse-queue-positions.md` was the cure and is built (ADR 239, 12 Dec 2026:
  gapped positions, so numbering writes only the rows whose position had to change).
- **Number by typing, or "move these to the end"** are not built; the request was numbers by tapping.
