---
title: A backed-up, pinned or Pi-held item carries no description
kind: todo
status: open
area: downloads/data
updated: 2026-12-08
---

# A backed-up, pinned or Pi-held item carries no description

Found while fixing finding 299 ([ADR 218](../adr/0218-a-cancel-is-remembered-and-a-film-the-pi-keeps-is-never-fetched-by-the-queue.md)).

`BackupItem` (`:core:data` `backup/Backup.kt`) has no `description` field, so `PlayableItem.toBackup()` drops it and
`BackupItem.toPlayable()` cannot restore it. Every path that stores an item that way loses it: backup and restore, pins,
Pi job requests and the jobs the phone reads back (`HomeJob.item`), targets' queues. For a Jellyfin film that means the
overview is blank until the item is searched or browsed again; ADR 218 only fixes the search path, where the fresh Jellyfin
item now wins over a stored copy.

Not built because it changes the backup file and the Pi wire format (a new optional field, null by default, so older
phones and Pis keep working), and a description is long text that would travel in every job and backup.

To do: decide whether a description belongs in a backup and a Pi job at all; if so add `description` to `BackupItem`
(optional, default null), map it both ways, and cover a round trip in `YoursMergeJellyfinTest`'s sibling.
