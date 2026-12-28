---
title: A DLNA TV that still loads an item is told as playing it
kind: todo
status: open 2026-12-26
area: casting
priority: medium
updated: 2026-12-26
---

# A DLNA TV that still loads an item is told as playing it

Found by reading, in the review of Totum TV; not seen on a TV. A DLNA device that says `TRANSITIONING` neither plays nor is paused, so
`CastReading.playsNow` is null. `CastControlBridge.snapshot()` calls that READY, and the card
([ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md)) ticks off "plays" too early, with a time that is too
short.

A Totum TV says "still loading" in so many words: `ScreenControl` fills `CastReading.buffering`, and the phone shows it as loading.

Cure: `RendererState` gets a state of its own for loading, which `DlnaControl` says for `TRANSITIONING` (today it is `OTHER`), and
`RendererWatch` fills `buffering` with it. Not for every `OTHER`: a device that never says whether it plays would load for ever on the
phone. Look at AirPlay and Kodi in the same change.

**Kodi does not say `TRANSITIONING` for long.** It says `PLAYING` at 0:00 as soon as it was asked to play, while it still opens the file. On the
receiver bench that was 0.3 s after the load, and the film began about 20 s later (a film in pieces with no index,
[ADR 304](../adr/0304-a-tv-that-plays-files-is-given-the-original.md)). By reading, the card says "It plays" all that time. So the cure has
to look at the place too: a device that tells its place, says `PLAYING` and has not moved from where it began is still loading. Not for a TV
that never tells a place (`ATvThatTellsNoPlaceTest`).

Tests: `DlnaControlTest`, a device in `TRANSITIONING` is loading, and one in a state nobody knows is not; `WhatPlaysThereIsToldTest` for the
card.
