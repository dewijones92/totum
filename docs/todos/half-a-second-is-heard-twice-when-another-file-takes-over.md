---
title: About half a second is heard twice when another file takes over
kind: todo
status: open 2026-12-29
area: playback
priority: low
updated: 2026-12-29
---

# About half a second is heard twice when another file takes over

When the file of a playing item is changed (Listen or Watch, the singer of a karaoke song, the parts behind its volumes), the new one
starts a little before the place that was heard last.

**Measured** on CI's emulator on 28 December 2026 with a made-up film: the parts took over at 4,399 ms and began at 3,897 ms, so
502 ms came twice. Nothing is ever left out.

**Why:** `QueueModeSwitch.current` takes the place from `PlaybackController.state`, which is told twice a second, and the old file
plays on until the new one is known. A slow lookup makes it longer.

## Outline

1. The switch says that the item goes on from where it is. `Media3PlaybackController.play` then reads the player's own place just
   before it sets the new file, if the same item is still in it.
2. Only for a switch. A rescue keeps the place where the stream failed (ADR 331), and a jump made in between still wins.
3. The film test (`AKaraokeFilmPlaysFromThePageTest`) then allows much less than its 2 s.

It is no quick fix, because every start of every item goes through that function.
