---
title: Let a TV in by a code typed on it
kind: todo
status: open
area: casting/pi
priority: low
requested: 2026-12-30
updated: 2026-12-30
---

# Let a TV in by a code typed on it

Letting a TV play from home needs the phone and the TV on one network that lets them talk to each other
([ADR 332](../adr/0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md)). Many guest networks keep them apart: then the phone says so, and
nothing more can be done there.

A way round it: the phone shows a short code, it is typed on the TV, and the TV fetches its key from the home server with it. To decide first: how the TV learns the
home server's address, and how a short code is kept from being guessed.
