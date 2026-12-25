---
title: A backup keeps the queue without its groups
kind: todo
status: done 2026-12-25 (ADR 281 amended)
area: backup
priority: low
updated: 2026-12-25
---

# A backup keeps the queue without its groups

**Done 2026-12-25** ([ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md), amended): the groups are a section of their own. The day a row was added is still not in a backup.
What follows is how it was found.

Found in the bug hunt of 2026-12-25, beside the restored queue that was lost.

`Backup.queue` is a list of `BackupItem`. It holds each row's item in order, but not the group the row is in, nor the day it was added.
So a queue restored from a backup file is one ungrouped list. The Drive backup leaves the queue out altogether
([ADR 53](../adr/0053-google-drive-backup.md)).

To do: add the group's id and name and the added date to a queue row, optional, so old backups still read and an older app ignores
them. Test: a grouped queue comes back grouped, and an old file comes back as it does today.
