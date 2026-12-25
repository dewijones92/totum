---
title: 🗑️ Before a torrent's film plays as sound only, a piece of the whole film is fetched and never used
kind: todo
status: open
priority: low
area: playback/performance
updated: 2026-12-25
---

# 🗑️ Before a torrent's film plays as sound only, a piece of the whole film is fetched and never used

Seen on 25 December 2026 in an emulator test for [ADR 287](../adr/0287-a-films-sound-that-runs-out-of-room-on-the-pi-goes-on-from-the-film.md),
against a stand-in server. An older behaviour, not a result of that decision.

The next item in the queue is warmed up through `preloadableUrl()` (`PreloadUrl.kt`). A playlist address cannot be warmed up, so for a
film whose sound-only stream is a playlist it takes `mediaUrl` instead, which is the whole film. In Listen mode the film is then played
from the playlist, and what was fetched is thrown away. It is the first 30 seconds, by the sizes in ADR 287 some
7 MB, and on Wi-Fi only (`nominatePreload`).

**To do:** warm up only the address that the play will use, and nothing when that is a playlist. Measure first how much is fetched.
