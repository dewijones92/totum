---
title: A film carried over to a DLNA TV shows its beginning first
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-26
---

# A film carried over to a DLNA TV shows its beginning first

Seen in three of three rounds of the real-app test (ADR 301), 2026-12-26: Totum on a phone plays a film, and CastBay takes it over at
second 10. DLNA has no way to say "start here", so `RendererWatch` holds the jump until the TV says that it plays. Until the jump
arrives, the TV shows the film from second 0.

| Round | Load to jump sent | Load to the film at its place | The beginning is seen for |
|---|---|---|---|
| 1 | 4.5 s | about 7 s | 1.7 s |
| 2 | 4.4 s | about 6.5 s | 2.8 s |
| 3 | 4.6 s | about 6.5 s | 1.4 s |

Measured on GitHub's emulator, which is slower than a TV. The phone's own page is not wrong meanwhile; only the TV is.

Not built, because it is a trade-off: some TVs ignore a jump that comes before they play, and then the film stays at its beginning.
Two ways to look at, each through the receivers' matrix (ADR 299) first:

- send the jump as soon as the TV has taken the address, and again once it plays if it is not at the place;
- for a stream that Totum makes itself, a playlist that begins at the place. The TV's own clock then starts at 0, so every place it tells
  has to be moved.
