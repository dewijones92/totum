---
title: A device that says place 0 as an item ends takes the item's real place away
kind: todo
status: open 2026-12-28; a playback change, so it waits for somebody to agree to it
priority: medium
updated: 2026-12-28
---

# A device that says place 0 as an item ends takes the item's real place away

Seen once in a trial of the real-app tests (ADR 301), with Kodi over DLNA: the test's film ended on Kodi, "Back to phone" was
pressed less than a second later, and the phone played the film from its beginning (`handed … over at 148ms`).

The place had run on from 0 to 148 ms, which it does only while the last answer said *playing*, and nothing had told an end yet.
So Kodi had closed the film and said place 0, and still called itself playing. By its own log that lasts about half a second.

By reading the code, not seen: when Totum asks in that half second and nobody presses anything, the next answer is the end, the
place is still 0, and `CastControlBridge.shortOfItsEndLocked` takes it for a stop far from the end. The queue would wait there and
not go on.

Cure to think about, in `NearbyPlace`: when the last place was near the end and the device says 0 without being asked to jump,
the last place stays until the device has moved on from 0. A jump to 0 made in Totum, and one made on the device earlier in the
item, count as now. Tests: `NearbyPlaceAndRefusalTest`, letting go in that moment, and an end right after it.

The test's film is two minutes long now, so the journeys do not reach its end.
