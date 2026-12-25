---
title: A better copy from the Pi that fails for good is asked for again
kind: todo
status: open
area: downloads/home
priority: low
updated: 2026-12-25
---

# A better copy from the Pi that fails for good is asked for again

Found by reading in the bug hunt of 2026-12-25. Not seen on a device. Only with "copy home downloads on Wi-Fi" switched on.

`HomeFollower` copies a video from the Pi over a sound copy on the phone. When that fails for good, the sound copy stays and the row says
"downloaded", as it should. `failedBefore` looks for a **failed** row, so it does not see this one, and the copy is started again at each
read of the job list. An ordinary copy, with nothing on the phone before it, is not affected: its row says failed.

To do: let the gate hear of an upgrade that gave up. Test: a video that fails for good over a sound copy is asked for once.
