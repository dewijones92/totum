---
title: A long MP4 with many runs of chunks is slow to get ready for a TV
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-25
---

# A long MP4 with many runs of chunks is slow to get ready for a TV

`SampleTables.offsets` (`Mp4Video.kt`) looks through all runs of the file's chunk table (`stsc`) again for every chunk. A film with
many of both is read in the square of its length. Both lists are in order, so one walk along them together does it.

Found by reading (25 Dec 2026); no slow film was seen or measured. It is on the way into every cast of an MP4, so it waits for
January. A test with a made-up table of many runs should give the same places as today's code.
