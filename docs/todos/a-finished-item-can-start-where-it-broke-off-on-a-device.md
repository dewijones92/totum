---
title: 🏁 An item finished on the phone can still start where it broke off on a speaker or TV
kind: todo
status: done 2026-12-25 (ADRs 282 and 284 amended; not seen on a device)
area: casting/pi
priority: low
updated: 2026-12-25
---

# 🏁 An item finished on the phone can still start where it broke off on a speaker or TV

**Done.** The phone sends 0 for an item that was finished, or marked as not played, since it was last sent, and the device then forgets
where it broke off. Not for every finished item, as the outline below says: an item finished long ago and heard again on a speaker is
still finished on the phone, so a 0 each time would throw away the place where that second hearing broke off.

An item breaks off on a device at 20:00, is heard to its end on the phone, and is sent to that device again. It should start over. It does
when the device still knows that the phone had sent a place for it, because none any more is a change
([ADR 284](../adr/0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md)). It starts at 20:00 when the device does not:

1. another queue was sent to the device in between, or
2. the phone never sent a place for it, because it was unplayed at the first send.

The phone sends no place for a finished item and none for an unplayed one, so the device cannot tell the two apart
([ADR 282](../adr/0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md) accepts this). No place is lost, the screen says
"where it was left here", which is so, and "⏮️ From the start" is beside it.

**Found by the review** of ADR 284's change (r3#1), not reported.

## Outline

1. `PlacesToSend` sends 0 for an item that is finished or nearly finished.
2. `StartPlaces.sent` reads a 0 as "the phone wants the beginning" and ends a broken-off place, whatever it knew before.
3. Tests: with another queue in between, with no place at first, and an older Pi, which must still read the request.
