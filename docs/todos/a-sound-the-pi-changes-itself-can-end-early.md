---
title: A sound the Pi changes itself can end early and count as finished
kind: todo
status: open
area: casting/pi
priority: medium
updated: 2026-12-25
---

# A sound the Pi changes itself can end early and count as finished

Found by reading in the bug hunt of 2026-12-25. Not seen on a device.

With skip silence or a boost, the Pi plays a sound through ffmpeg (`ProcessedSound` in `:cli`) and sends the result to
the speaker. When the connection to the source breaks halfway, ffmpeg may end as if the file had ended. The item then counts as
finished, and the queue moves on.

**First step, before any fix:** a CI test on the Pi's kind of chip that cuts the input halfway and shows ffmpeg's exit code and its
output. Casting shares the command, so a fix reaches that too.
