---
title: An unknown kind of playback is read as a podcast
kind: todo
status: open
priority: low
area: data
updated: 2026-12-26
---

# An unknown kind of playback is read as a podcast

`playHandleFrom` (`:core:domain`, `Playable.kt`) turns a stored word back into how an item plays. Its `else` takes every word it does not
know for a podcast. So an item that a newer app wrote, read by an older one, becomes a podcast that does not play, and is kept as one.
It can happen with a backup from a newer app, and with the queue after going back to an older version.

Playlists shared between devices no longer do this: `toSharedPlayable` takes an item only if its kind is the same when it is written again
([ADR 296](../adr/0296-the-same-playlists-on-every-device-through-the-pi.md)).

**What would cure it:** name `PODCAST` as a case of its own and answer null for a word that is not known. Two things to look at first:

- **Old rows must stay readable.** A podcast's `handle` without a `path=` or `audio=` prefix is a bare path from before there were prefixes.
  Check in the history whether a row can also hold another word for a podcast than `PODCAST`.
- **What each reader does with null.** The queue, history and a restore leave such an item out. For a restore that should be counted and
  said, not silent.
