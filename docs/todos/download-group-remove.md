---
title: Remove a whole finished or failed torrent group in one tap
kind: todo
status: open
area: downloads
priority: low
requested: 2026-12-08
updated: 2026-12-25
---

# Remove a whole finished or failed torrent group in one tap

Finding 309 folded the files of one torrent into one row everywhere ([ADR 219](../adr/0219-downloads-show-what-the-pi-is-doing-fold-one-torrent-into-one-row-and-cancel-from-every-place-a-running-download-is-shown.md)),
and a running group cancels as a whole. A failed group can be tried again as a whole since 2026-12-25 ([ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md), amended). A finished
(phone or Pi) or failed group still has no whole-group remove: the files inside have their own.

**Waits for Dewi**, because removing a whole series from the Pi cannot be undone. If it is built:

- It goes through `LockingDownloadManager` (ADR 75) and keeps locked files, and says how many it kept.
- It asks first, with the number of files, and says when the copies on the Pi go too.
- On the phone it offers Undo, as one delete does.
- Clearing a failed phone copy never touches the Pi's file (ADR 281).

Also open from the same change: a Pi-busy item shown in an ordinary row (not the Downloads page) has Cancel in the sheet and item page
only, because the row's progress ring is phone state.
