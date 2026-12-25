---
title: 🎲 In a shuffle with random starts, only the first item starts at random on a speaker or TV
kind: todo
status: open 2026-12-25, waits for Dewi (it changes what a speaker plays)
area: casting/pi
priority: low
updated: 2026-12-25
---

# 🎲 In a shuffle with random starts, only the first item starts at random on a speaker or TV

"🎲 Start each at a random point" gives every item of the run a random start on the phone (`RandomStarts`). When the run goes to a
device, only the item that plays first takes its random start along (`startAtMs`). Every later one begins at 0 there.

**Found by reading** for [ADR 284](../adr/0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md), not reported.
That change leaves it as it was: `PlacesToSend` sends no place for an item with a start of its own.

## Outline

1. `PlacesToSend` sends the random start of a later item as its place.
2. The row and the line on the device's page need other words, because it is not "your place": for example "🎲 Starts at 12:00".
3. An item whose random start was used must not count as "told its place" when it comes back to the phone.
