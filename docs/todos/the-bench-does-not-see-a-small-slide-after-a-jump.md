---
title: The receiver bench does not see a small slide after a jump
kind: todo
status: open 2026-12-26
area: casting
priority: low
updated: 2026-12-26
---

# The receiver bench does not see a small slide after a jump

`Bench` in `ReceiverMatrixTest` counts a jump as right as soon as the place is reached, however late. A receiver that says the wanted place,
falls back 5 s and plays up to it again passes. That happened on 26 Dec 2026 with a film whose pieces do not line up; only the times in the
report showed it (13.3 s against 7.9 s for an ordinary film).

**Cure:** the jump and the kept place also write down how long they took and where the clock stood right after the first word of the place, and
the table shows a fall back of more than a second or two.
