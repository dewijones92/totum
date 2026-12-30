---
title: A jump back in an item that is over on a TV lands too early once silences were cut
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-29
---

# A jump back in an item that is over on a TV lands too early once silences were cut

With silences cut, the clock of a TV runs behind the place in the item: at 10:00 of a talk the TV can say 8:00. A place that is asked for is
turned into the time of the TV before a jump. When the item is over there, or waits after a stop, that jump or the next press of play sends the item
anew, and the time of the TV is then taken for the place in the item. So it would start at 8:00 and not at 10:00.

Read in the code on 29 December 2026 (`CastControlBridge.seek` and `setPlayWhenReady`, which end in `loadCurrent`), not seen on a device. It is older
than [ADR 351](../adr/0351-a-new-choice-is-heard-on-the-tv-at-once.md), which turned the place back only for an item that is sent again for a choice.

**How to see it:** play an episode with many silences on a DLNA or AirPlay TV with Skip silences on. Let it end, or press stop on the remote of the
TV after some minutes. Then drag back to a place you know, or press play. Compare what is heard with the place that was asked for.

**To do:** turn the place back in `loadCurrent`, the one way every sending goes, with the times of the pieces that the TV had. A test with cuts, an end
and a jump back that is red before. Planned together with the queue without a gap, which is about ends and starts too.
