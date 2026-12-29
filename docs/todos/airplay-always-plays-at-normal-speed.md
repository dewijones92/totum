---
title: Over AirPlay everything plays at normal speed
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-29
---

# Over AirPlay everything plays at normal speed

`CastControl.rate` does nothing for AirPlay, and since [ADR 351](../adr/0351-a-new-choice-is-heard-on-the-tv-at-once.md) the speed button says so. The protocol has a message with a rate in
it (`setRate`, used here for pause and play with 0 and 1). Whether a device plays at 1.5 when it is told 1.5 is not known.

**To do:** try 1.5 on a real device, and listen whether the pitch stays. When it works, `SendWay.speeds` gets a range for AirPlay, and the clock that is
guessed between two looks has to run at that speed. When it does not, the sound can be made faster on the phone, as silences are cut there now,
but only where no picture is sent.
