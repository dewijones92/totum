---
title: An item chosen for a TV just as that TV answers a tap without one may stay silent
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-26
---

# An item chosen for a TV just as that TV answers a tap without one may stay silent

Found by reading, not seen. A DLNA or AirPlay TV is tapped without an item, and an item is chosen for it at the moment its answer is on the
way from the playback service to the app. The item needs a connection of its own (`DeviceSends`, `Send.takes`), but `NearbyRoad` takes the
answer to the first tap for it, because both have the same device. So the item is played, and then the second connection is made with
`whileAnotherFollows`, which waits for an item that has been already. The window is as long as a message between the two takes.

Cure: the app gives each connection it asks for a number, the service sends it back with `NearbyConnection` and `NearbyMiss`, and `NearbyRoad`
waits for its own number instead of the device. Test in `AnItemForASlowTvTest`: tap without an item, choose one, the first answer, then the
second: the item plays once, after the second.
