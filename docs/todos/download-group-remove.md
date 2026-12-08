---
title: Remove a whole finished or failed torrent group in one tap
kind: todo
status: open
area: downloads
priority: low
requested: 2026-12-08
updated: 2026-12-08
---

# Remove a whole finished or failed torrent group in one tap

Finding 309 folded the files of one torrent into one row everywhere ([ADR 219](../adr/0219-downloads-show-what-the-pi-is-doing-fold-one-torrent-into-one-row-and-cancel-from-every-place-a-running-download-is-shown.md)),
and a running group cancels as a whole. A finished (phone or Pi) or failed group has no whole-group remove or Try again: the files
inside still have their own. Any delete must go through `LockingDownloadManager` (ADR 75) and keep locked files.

Also open from the same change: a Pi-busy item shown in an ordinary row (not the Downloads page) has Cancel in the sheet and item page
only, because the row's progress ring is phone state.
