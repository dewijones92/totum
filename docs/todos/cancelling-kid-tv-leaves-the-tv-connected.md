---
title: Cancelling Kid TV while it starts leaves the TV connected
kind: todo
status: open 2026-12-25; waits until somebody can try it on a TV (January 2027)
priority: medium
updated: 2026-12-25
---

# Cancelling Kid TV while it starts leaves the TV connected

Found by reading the code; not seen on a TV. See [kid-tv-button](../features/kid-tv-button.md).

1. **Cancel in the progress strip.** `KidTv.run` leaves kid mode and says *ready*, but only a start that *failed* ends the cast it
   opened. After a Cancel the TV stays connected, and the show may already be playing there without kid mode.
   Cure: end the cast, and only the one this start opened, exactly as the failed start does; a TV that was already casting
   before the start is left as it was. Test: `KidTvTest`, cancel while `play` is still going, with and without a cast before it.
2. **Stop, then Start within 0.8 s.** `KidTv.stop` pauses, waits 800 ms and then ends *the* cast, which by then can be the new
   start's. Not known: whether the show then goes on out loud on the phone. Cure: a new start cancels the end that is still
   waiting, or waits for it. Test: `KidTvTest`, `stop` then `start` with less than 800 ms between.

Both change what a cast does, so they are tried on a real TV before they ship.
