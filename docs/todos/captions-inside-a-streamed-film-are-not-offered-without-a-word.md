---
title: Captions inside a streamed film are not offered, and the screen does not say so
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-30
---

# Captions inside a streamed film are not offered, and the screen does not say so

A film can have captions inside its own file. When the whole file is on this phone, they are taken out and offered on a TV
([ADR 362](../adr/0362-a-control-shows-what-was-given.md)). When the film is only streamed, all of it would have to be read for that, so they are not
offered. Only a line in the log says so. On the screen it looks like a film without captions.

**What it needs, first:** the captions button says that this film has captions inside, that they need the whole film, and that a download has them.
For most files the part that is read before the start should name the tracks already; check that first. It takes a reason of its own in `Unavailable`,
and an older Totum reads that as "unknown".

**Later, perhaps:** the words can be taken out piece by piece while the film is sent, for a device that is given pieces.
