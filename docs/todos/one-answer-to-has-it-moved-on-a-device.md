---
title: One answer to "has the item moved on this device?"
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-26
---

# One answer to "has the item moved on this device?"

Whether an item that fails may be passed over depends on whether something has played on that device (decision 158). The counting is one
class, `DeviceTries` in `:core:cast`. The question before it, whether the item has moved, is still answered twice:

- the phone: `NearbyPlace.movedOnAt`, from the place it asked for. It leaves out a place that is only the phone's own guess
  (`CastReading.isOwnGuess`) and a TV that tells no place;
- the Pi, and `OriginalFirst` on both: `MovedOn`, from the last load or jump. After a jump it waits until the device is within 5 s of the place it was sent to.

Make it one class beside `DeviceTries`, with the rules of both, asked by `NearbyPlace` and `TargetDeck`. Both sides' tests stay as they
are: `ATvThatTellsNoPlaceTest` and `TargetDeckWaitsWhenItIsTheDeviceTest`.
