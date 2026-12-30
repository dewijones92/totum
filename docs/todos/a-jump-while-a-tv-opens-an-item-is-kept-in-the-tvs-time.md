---
title: A jump while a Chromecast opens an item is kept in the time of the TV
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-30
---

# A jump while a Chromecast opens an item is kept in the time of the TV

With silences cut, the clock of a TV runs behind the place in the item. `TimeMappedCastPlayer` turns the time of a Chromecast into that place where
it is asked for it, but not in the events that it passes on. `CastStepDownWatch.onPositionDiscontinuity` takes a jump from such an event. It keeps it
as the place to start from when the TV refuses the item, or its address ran out. So the item would start too early then, by the silence that was cut
before that place.

Read in the code on 30 December 2026, not seen on a device. It is older than
[ADR 351](../adr/0351-a-new-choice-is-heard-on-the-tv-at-once.md), and since 29 December 2026 a jump while another way is looked up is taken in the
same way.

**To do:** keep the second of the source. A test with cuts and a jump while the item opens, that lands at the second of the source and is red before.
`OutsideJumps` hears the same events, but asks the player for the place, so it is right. What the app itself hears of a jump
(`Media3PlaybackController`) was not looked at. Planned together with the queue without a gap.
