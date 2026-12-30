---
title: A second finger may get through where touches are held back
kind: todo
status: open
priority: low
area: ui
updated: 2026-12-30
---

# A second finger may get through where touches are held back

The black screen (`IdleBlackout.kt`) holds touches back until every finger is up. `swallowRestOfGesture` in `HoldState.kt`, which the padlock and
the fading controls use, stops when the first finger lifts. With two fingers down, the second might press what is underneath.

Read in the code on 30 December 2026, not tried. **What it needs:** two fingers on a device, then one rule in `HoldState`. Its
`lateFingersToo` has to keep its meaning.
