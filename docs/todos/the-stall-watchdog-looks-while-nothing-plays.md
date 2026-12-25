---
title: ⏱️ The stall watchdog looks every 5 seconds with nothing playing
kind: todo
status: open
priority: low
area: playback
updated: 2026-12-25
---

# ⏱️ The stall watchdog looks every 5 seconds with nothing playing

Found by reading the code on 25 December 2026 (a hunt for work done more often than needed). The rate comes from the code; no
battery use was measured.

`StallWatchdog` looks at the player every 5 s from launch to the end, about 720 times an hour, also when nothing is loaded or
the player is paused. Each look reads a value already in memory, so it costs very little.

**What to do.** Wait for the player to want to play, as `ListenRecorder` does since the same day, and look every 5 s only then.
The sign must be the wish to play and not `isPlaying`, which is false in the very stall the watchdog is there for.

**Why it waits.** It rescues a stuck play. A mistake here is silence that nobody rescues, the gain is tiny, and Dewi is away and
cannot check it on the phone. Pin first: a stall just after a resume, a stall at the end of an item, and a rescue already spent.
