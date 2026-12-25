---
title: 📺 A cast sound that breaks off counts as finished
kind: todo
status: open
area: casting/pi
priority: medium
updated: 2026-12-25
---

# 📺 A cast sound that breaks off counts as finished

Found by reading on 25 December 2026. Not seen on a TV. The same fault is mended for the Pi's own speakers
([ADR 282](../adr/0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md)).

**What happens today** when the source of a cast from the Pi breaks off half way:

- without skip silence, the TV is sent silence for the rest of the item, which then counts as finished and watched;
- with skip silence, the TV is stopped at the break, the item counts as finished and watched, and the next one starts.

**What to do**, only when the relay still owed bytes:

1. `FfmpegAudioEngine` reports the existing `EarlyEnd` and not an end, and drops the short last piece. The segments made so far play.
2. When the TV asks for the next segment, the sound is made again from that place, as after any failed run.
3. When that run gives no sound and bytes are still owed, it is the existing `SourceUnreachable`: the TV says so, the item is not marked
   as watched, and the next one starts.

A podcast's sound for a cast has to come through the relay first; today only YouTube's does.

**The two costs:**

- in step 3 the TV is stopped when it asks for the missing piece, so what it had already read ahead is not heard;
- a TV that was already waiting for that very segment gets one error and has to ask again. How each kind of TV takes that has not been
  seen.

**Why it waits:** a cast that stops wrongly is worse than this rare fault, so it needs a real TV to try it on.
