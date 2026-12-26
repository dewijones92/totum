---
title: A file that is gone holds the queue up for 20 seconds on a TV
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-26
---

# A file that is gone holds the queue up for 20 seconds on a TV

Seen in the real-app test (ADR 301), 2026-12-26: the middle one of three songs was deleted from the phone while the first one played on
CastBay. The queue does go on, and the phone does tell. Two things are poor:

1. **About 21 s of silence.** The phone knows after 0.1 s that the file is not there, and says so after 1.5 s (three failed
   requests, `CastFailures`). The queue waits until CastBay gives up by itself, 21 s after the load. A TV that never gives up was not tried.
2. **The words.** The phone shows the exception as it is, with the path: `java.io.FileNotFoundException: /storage/…: open failed: ENOENT`.
   A person needs "this file is not on this phone any more".

A cure for the first: look whether the file is there before the TV is given anything, as a phone that plays it itself would find
out at once. It changes when the queue moves on, so it waits for Dewi.
