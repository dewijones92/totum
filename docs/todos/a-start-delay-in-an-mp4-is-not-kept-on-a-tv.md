---
title: A start delay written in an MP4 may not be kept on a TV
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-25
---

# A start delay written in an MP4 may not be kept on a TV

An MP4 can say that its picture starts a little later than its sound: an empty first entry in the edit list. `Mp4Video.editShift`
looks only for the entry that starts the media, so such a delay would be lost, and picture and sound would be apart by that much on a
TV.

Found by reading (25 Dec 2026), and not certain: no such file was tried, and the phone's own player reads the list itself. First make
one with ffmpeg and look; only then change it.
