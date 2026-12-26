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
CastBay. The queue does go on, and the phone does tell, in plain words since then. But there are about 21 s of silence.

The phone knows after 0.1 s that the file is not there, and says so after 1.5 s (three failed requests, `CastFailures`). The queue waits
until CastBay gives up by itself, 21 s after the load. A TV that never gives up was not tried.

The cure: when the phone knows, the queue goes on at once and says why (Claude's choice, 26 Dec 2026; the rule of ADR 201 stays). It waits
for the pull request that sends the original first, because that changes who notices a missing file and when. Then measure again, and give
the journey "an item that is gone" of the real-app test a time limit.
