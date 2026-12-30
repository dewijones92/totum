---
title: One level for a song on a TV
kind: todo
status: open
area: cast
priority: medium
updated: 2026-12-30
---

# One level for a song on a TV

On the phone the boost lifts a whole song by one level ([ADR 354](../adr/0354-a-song-is-lifted-by-one-level-for-its-whole-length.md)). A TV and a
player of the Pi still get it as for talk, because their sound is made by `CastStreamServer` and `PcmChain`, which are not told the loudness. The
engine is the same (`LoudnessBoost.heldGain`), so what is missing is handing the number over.
