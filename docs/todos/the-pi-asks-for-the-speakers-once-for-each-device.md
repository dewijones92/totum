---
title: 🔊 The Pi asks for the list of speakers once for each device
kind: todo
status: open
priority: low
area: performance
updated: 2026-12-25
---

# 🔊 The Pi asks for the list of speakers once for each device

Found by reading the code on 25 December 2026 (a hunt for work done more often than needed). The rates come from the code; no
CPU use was measured.

`totum serve` starts `pactl` to list the speakers, separately for each speaker. How often depends on how that speaker is set:

| The speaker | Starts an hour, nothing playing | Starts an hour, playing |
|---|---|---|
| plain | 0 | 720 |
| marked as switched on by hand | 360 | 1,080 |
| marked as switched on by hand, and kept awake | 480 | 1,200 |

So one speaker can save something too: the check that keeps it awake could use the look made just before it, and the 5 s look of a play
could answer the 10 s one. The last row would become 360 and 720.

**Why it is not built.** With nothing playing it saves at most 120 starts an hour, about 3 % of the roughly 3,800 programs an hour that
the Pi starts for a connected speaker that is kept awake. About 2,900 of those are
[the Bluetooth signal script's](the-pi-reads-bluetooth-signal-more-than-it-uses-it.md), so that one comes first. This look also decides
that a speaker is gone and stops its play
([ADR 214](../adr/0214-a-speaker-play-checks-its-sink-first-and-a-sink-that-goes-is-a-lost-speaker.md)), so an answer that is old could
keep a lost speaker playing, or call a speaker that just came back lost.

**Not known:** what one `pactl` costs, and how the speakers on the real Pi are set.

**What to do, if it is ever worth it.** Share one list for a second or two between everything that asks in that time, for one speaker or
several, and let a play that starts ask fresh.
