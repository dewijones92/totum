---
title: 🔁 A sound that broke off starts again from its place
kind: todo
status: done 2026-12-25 (ADR 282 amended; not seen on a device)
area: casting/pi
priority: low
updated: 2026-12-25
---

# 🔁 A sound that broke off starts again from its place

When a speaker's sound breaks off for good, the item is not marked as watched and the next one starts
([ADR 282](../adr/0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md)). It could be tried once more
from its place first, or be put back in the queue.

**Done on 25 December 2026** ([ADR 282, "Where it starts the next time"](../adr/0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md)):
the item keeps the place it broke off at and starts there the next time it is played on that device. Nothing starts by itself. A source
that is broken at the same byte every time is tried from there once, and from the beginning after that.
