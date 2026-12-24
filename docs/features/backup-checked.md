---
title: Backups are test-read weekly
kind: feature
status: built 2026-11-06; tests written (a real Drive location not checked)
area: backup
updated: 2026-12-24
---

# Backups are test-read weekly

> **Status correction (2026-12-12).** This said "tests to follow" and the features index said "tests owed", and the section at the
> bottom said `checkLatest` was untested. `app/src/test/.../backup/drive/DriveBackupCheckTest.kt` has existed since 2026-11-14 and
> covers a good copy, only the newest being read, a corrupt newest, a copy from a newer Totum, no copies, files that are not
> backups, a copy that reads back empty, one that cannot be opened, a folder that cannot be listed, no Drive location, and
> that checking never restores. The Settings row text is held by
> `TheBackupRowSaysHowTheLastCheckWentTest` since 2026-12-24. What no test covers is a real Drive location.

Dewi, 2026-11-06. Weekly (`backup-check`, a [periodic job](periodic-jobs.md)) `DriveBackup.checkLatest` lists the
location's copies, reads the newest (`copies()` order: latest and dailies by modified time) and decodes it with
`BackupCodec.decode`. It **never restores** (`service.restore` is not called).

Outcomes (`BackupCheck`): `Readable(copy, where, bytes)`, `Unreadable(why, where)` (the place could not be listed, no copy found, could not be opened,
read back empty, not a backup, or from a newer Totum), `NotSetUp` (the job is skipped and records nothing).

## What the person sees

- **Settings → Backup:** under the status, "✅ Backup checked 2 days ago", or "❌ Backup could not be read: <why>"
  with "(last good check 3 days ago)" when there was one. Hidden until a check has run, and when Drive backup is off.
- **A failure notifies** ("❌ Backup could not be read", housekeeping channel).

## Diagnostics

`backup` lines: `dewidebug backup check (weekly): <copy> from <where> reads fine [bytes, modified, subscriptions]`, or a
warning with the reason; the `jobs` lines.

## Tests ([the tests index](../tests/_index.md))

Written: `DriveBackupCheckTest`, `checkLatest` against an in-memory `BackupFolder` (good copy, corrupt copy, newer version, empty,
no copies, read throwing, and that it never restores). `TheBackupRowSaysHowTheLastCheckWentTest` (instrumented) for the
row text. Still owed: a device check against a real Drive location.
