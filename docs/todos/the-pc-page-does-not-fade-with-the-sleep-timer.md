---
title: The PC page does not fade with the sleep timer
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-29
---

# The PC page does not fade with the sleep timer

At the end of the sleep timer the sound fades on the phone and on a device that has a volume. The PC page offers none to the phone, so it plays at full
sound and then stops. Only the log says so ("no fade: casting to …").

**To do:** the page has a volume of its own that a command could turn down and back. Use the one fade (`SleepFade`,
[ADR 166](../adr/0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md)), and put the volume back when the page plays again.
