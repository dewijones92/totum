---
title: A video asked for while a newer sound copy is being fetched is dropped
kind: todo
status: open
area: downloads
priority: low
updated: 2026-12-25
---

# A video asked for while a newer sound copy is being fetched is dropped

Found by reading, while the review of #137 was being answered on 25 December 2026. Rare, and older than #137. Not seen on a device.

A sound copy is on the phone and is being fetched afresh, so the old one stays until the new one lands. A video asked for in that time
meets a job already running: the log says "already fetching" and the ask is gone. A video asked for while a **first** sound is fetched
does follow it ([ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md)).

Left alone on purpose: that code changed several times in one day. If it is done, `Upgrades` has to remember two things for one item, the
sound being fetched and the video wanted after it, because the note of the first ends when it lands. Test:
`AVideoAskedForWhileItsSoundIsFetchedTest`.
