---
title: A new home-server address reaches everything only after a restart
kind: todo
status: open
area: home-server
priority: medium
updated: 2026-12-25
---

# A new home-server address reaches everything only after a restart

The address in Settings → Home server is read when a part of the app is first used, and kept: torrent search and playback, Jellyfin,
Ask, the devices on the Pi and downloads at home. After changing it, or after a restore that brings one, those that were already used
go on asking the old server until Totum is restarted. Nothing says so.

Found by reading (25 Dec 2026). Either each reads the address at every call, as the report sender does, or Settings says that a restart
is needed. The first is better and touches several clients (`AppContainer`), so it waits for January.
