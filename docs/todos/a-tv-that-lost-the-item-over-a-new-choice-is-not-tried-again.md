---
title: When sending an item again for a new choice fails, it waits and is not tried once more
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-29
---

# When sending an item again for a new choice fails, it waits and is not tried once more

A new boost, other silences or other captions send the item to the TV again. When the TV refuses it, another way is tried. When the sending fails for
another reason, such as a TV that does not answer for a moment, the item waits on the phone at its place, and somebody has to press play. The queue
does not go on, which is right. But it played well a second before, so one more try by itself would often be enough
([ADR 351](../adr/0351-a-new-choice-is-heard-on-the-tv-at-once.md)). Read in the code on 29 December 2026, not seen on a device.

**To do:** try it once more by itself after a few seconds, from the same place, and only when it was playing. Say on the control that the new choice did
not arrive, as long as it waits.
