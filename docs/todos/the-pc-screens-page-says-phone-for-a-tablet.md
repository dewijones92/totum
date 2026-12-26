---
title: The PC screen's page says "phone" when a tablet is behind it
kind: todo
status: open
priority: low
area: casting
updated: 2026-12-26
---

# The PC screen's page says "phone" when a tablet is behind it

In the app a tablet is called a tablet ([ADR 292](../adr/0292-the-copy-in-your-hand-comes-first-and-says-so.md)). The page a computer opens to
be a screen has its own words ("On your phone", "is the queue on your phone empty?"), and the app answers it with "the queue on the phone is
empty" (`PhoneScreenQueue`).

**What it needs:** the page is told the device's word (`DeviceWord`) with what is playing, and uses it in every sentence. A page served by the
Pi can belong to a phone or a tablet, and an older app does not say which: then it stays "phone".
