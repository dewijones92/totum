---
title: The sound in pieces is always made anew
kind: todo
status: open
area: casting
priority: high
updated: 2026-12-30
---

# The sound in pieces is always made anew

A film that goes to a TV in pieces has its picture copied, but its sound is always decoded and made into AAC in stereo (`ProcessedAudio`,
`AudioTranscode`), also when the TV could take it as it is. So a film whose AAC or surround sound a TV plays loses a little of it, or the
surround, only because captions are on ([ADR 361](../adr/0361-the-captions-go-with-the-item.md)): over AirPlay, and on a DLNA device that says that it reads no subtitle files. Seen in the code, not
measured.

"The original first" is the rule of the ladder, and here the sound breaks it. So this comes right after the queue without gaps and the boost on the original.

**To do:** copy the sound into the pieces when it is AAC, or a kind that the device says it plays, and neither the boost nor the skipping of silences
changes it. The pieces of picture and sound must keep one timeline, and a boost pressed while it plays goes over to sound that is made. Then "What is
happening" says that the sound is repackaged, not converted. Look at CastBay and Kodi in the receiver matrix.
