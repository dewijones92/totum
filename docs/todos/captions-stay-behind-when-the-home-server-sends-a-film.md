---
title: Captions stay behind when the home server sends a film
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-30
---

# Captions stay behind when the home server sends a film

When this phone is not at home and a TV is near it, the home server sends a film to that TV by itself
([ADR 182](../adr/0182-a-friends-chromecast-fetches-home-items-from-the-home-server-by-a-session-link.md)). The request (`CastOutStart`) has no place for captions, so they do not go. Since
[ADR 362](../adr/0362-a-control-shows-what-was-given.md) the captions button says so.

**What it needs:** the languages and the texts in the request, and the server on the Pi has to hand them out with the film. Both sides change, so an
older one on either side must go on working.
