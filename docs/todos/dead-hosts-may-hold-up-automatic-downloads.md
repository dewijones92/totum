---
title: Downloads from dead hosts may hold up the automatic ones
kind: todo
status: open
area: downloads
priority: low
updated: 2026-12-25
---

# Downloads from dead hosts may hold up the automatic ones

A suspicion from reading in the bug hunt of 2026-12-25, **not proven**.

The queue's automatic downloads share a fixed number of slots. A host that never answers holds its slot until the attempt times out, and
is then tried again. With eight such downloads, good ones behind them may wait a long time.

First step: a test with eight hosts that do not answer and one that does, measuring how long the good one waits. No fix before that.
