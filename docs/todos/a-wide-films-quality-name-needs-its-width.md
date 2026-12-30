---
title: A very wide film's quality name needs its width
kind: todo
status: open
priority: low
area: downloads
updated: 2026-12-28
---

# A very wide film's quality name needs its width

A film of 1920 × 804 is a 1080p film with its black bars cut away. Totum keeps only the height, so it says "804p"
([ADR 292](../adr/0292-the-copy-in-your-hand-comes-first-and-says-so.md): a name is used only when the height is at most 5% below it).

**What it needs:** `VideoHeightProbe` reads the width already (since 28 December 2026) and drops it. It is stored where the height is: `downloads` in Room (a schema change), the
Pi's store and `HomeJob`, optional both ways. Then the name comes from whichever side is nearer to a known one. Copies made before
keep their height only.
