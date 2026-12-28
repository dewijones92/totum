---
title: Letting a TV go in the second a film ends starts the film again on the phone
kind: todo
status: open 2026-12-28; a playback change, so it waits for somebody to agree to it
priority: low
updated: 2026-12-28
---

# Letting a TV go in the second a film ends starts the film again on the phone

Seen once in a trial of the real-app tests (ADR 301), with Kodi over DLNA: the test's film ended on Kodi, "Back to phone" was
pressed less than a second later, and the phone played the film from its beginning (`handed … over at 148ms`).

A DLNA player that has stopped says that its place is 0. Until Totum has judged that the film is over, that 0 is the place a
hand-over takes. It needs a tap within about one second of the end.

Cure to think about: a device that says it is over gives no new place, so the last one from while it played stays. Test:
`CastControlPlayerTest`, a hand-over between the device's "stopped" and the end being told.

The test's film is two minutes long now, so the journeys do not reach its end.
