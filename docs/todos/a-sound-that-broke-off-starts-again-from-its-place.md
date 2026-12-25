---
title: 🔁 A sound that broke off starts again from its place
kind: todo
status: open
area: casting/pi
priority: low
updated: 2026-12-25
---

# 🔁 A sound that broke off starts again from its place

When a speaker's sound breaks off for good, the item is not marked as watched and the next one starts
([ADR 282](../adr/0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md)). It could be tried once more
from its place first, or be put back in the queue.

It touches `TargetDeck`, which was being changed by other work when this was written, and it needs a rule for a source that is broken
at the same byte every time.
