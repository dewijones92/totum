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

`totum serve` starts `pactl` to list the speakers every 5 s for each speaker that plays (about 720 an hour), and every 10 s for
each speaker that somebody marked as switched on by hand (about 360 an hour). Two devices at once ask for the same list twice.

**What to do.** One list, shared for a second or two by all devices that ask in that time.

**Why it waits.** With one speaker nothing is saved. This look also decides that a speaker is gone and stops its play
([ADR 214](../adr/0214-a-speaker-play-checks-its-sink-first-and-a-sink-that-goes-is-a-lost-speaker.md)), so an answer that is
old could keep a lost speaker playing or call a speaker that just came back lost. Do it only when two speakers play at once
often, and let a play that starts ask fresh.
