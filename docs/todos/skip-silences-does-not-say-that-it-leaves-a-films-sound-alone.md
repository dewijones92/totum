---
title: Skip silences does not say that it leaves the sound of a film alone
kind: todo
status: open
area: casting
priority: low
updated: 2026-12-29
---

# Skip silences does not say that it leaves the sound of a film alone

When a device refuses the picture of a film, it gets the sound alone, and the silences of a film are never cut (`CastItem.neverCut`). Skip silences is lit up
all the same and says nothing. Beside a picture and with an original it does say so
([ADR 351](../adr/0351-a-new-choice-is-heard-on-the-tv-at-once.md)).

**To do:** the server knows it when it opens the item. Let it tell the card (`Without(Extra.SILENCE_SKIPPING, …)`), and let `Sending.unavailable` read that.
