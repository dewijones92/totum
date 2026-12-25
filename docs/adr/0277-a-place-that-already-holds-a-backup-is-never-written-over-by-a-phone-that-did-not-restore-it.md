---
title: A place that already holds a backup is never written over by a phone that did not restore it
kind: adr
status: accepted
updated: 2026-12-24
---

# 277. A place that already holds a backup is never written over by a phone that did not restore it

- Status: Accepted
- Date: 2026-12-24
- Amends: [ADR 53](0053-google-drive-backup.md) (the Drive backup, its prompt and its merge on restore)
- Source: a read-only bug hunt. Dewi was away, so the choices are Claude's.

## Context

A new phone offers to restore from the other phone's backup. The prompt saved the picked place **before** restoring. Then:

- a file that would not open threw out of a bare `launch`, so the app crashed. The place was already saved, so the prompt did not
  return, and the next change backed the nearly empty phone up over `totum-backup-latest.json`;
- a folder that could not be listed became an empty list, and an empty list means "nothing to restore; back up here", so the good
  backup was replaced at once;
- an empty, unreadable or too new file gave `null`, and nobody was told.

Android makes the second one easy to hit: a folder that is still loading, or that Drive cannot reach, answers with a cursor of no
rows and a flag (`EXTRA_LOADING`, `EXTRA_ERROR`) beside it. Nothing read the flag. Choosing a place in Settings had the same hole.

## Decision

**"Could not look" and "nothing there" are different types.** `SafListing` carries the rows and whether they are all of them. A folder
still loading is asked again for about 7 seconds. `DriveBackup.copies` answers `Listed` or `Unlisted(why)`, a first restore answers
`Restored`, `NothingThere` or `Failed(why)`, and the weekly check says it could not list the folder instead of "no backup copy was
found". Part of a list may find a file, but never proves that one is missing.

**A place is set up only once it is restored or known to be empty.** `DriveBackup.restoreThenUse` saves it after the restore succeeds.
A failed one saves nothing and writes nothing, so automatic backups have nowhere to go and the prompt returns at the next launch.

**A failure says what went wrong and offers three ways on:** try again, choose another folder or file, or start fresh.

**The rule that protects the file sits in the one place that writes.** `BackupLocationStore.isOurs` remembers the places this phone has
restored from or written to. Before the first write to any other place, `DriveBackup` keeps what is there:

- **A folder:** the latest and every daily copy are renamed (`totum-backup-kept-…`), or copied and compared where the provider cannot
  rename. Kept copies are outside the seven-day tidy, are listed last under Restore…, and are never written over. If one cannot be kept,
  nothing is written and the backup says it failed; the next change tries again.
- **One file** that holds something has no room for a second. It is refused, the backup is off, and the person is asked for a folder or a
  new file. After a failed restore it is refused without another read, since a file that will not open cannot be shown to be empty.

Two cases the review found. **Start fresh** always keeps what is there, also in a folder this phone used before: the place stops being its
own first, because the dialog promises it. **Restoring the latest copy from Settings** makes the place this phone's own, as a restore at launch
does. Restoring an older or kept copy does not, since the latest one there has not been brought in.

So Settings, the launch prompt and the automatic backup are all covered by the same few lines, and there is still one backup path.

## Consequences

- A second phone that joins a shared folder from Settings, without restoring, leaves kept copies of what it found. Before, it replaced the
  latest. A phone that restores first, as the prompt offers, leaves none.
- Kept copies stay until someone deletes them in Drive.
- A phone that was already backing up when this arrived counts its current place as its own, so nothing changes for it.
- A brand-new folder that never finishes loading now fails its first backup and says so.

**Alternatives turned down:** restoring an older daily copy by itself when the latest cannot be read (it would bring back an older library
without asking; the kept copies can be restored by hand); keeping a single file's old contents on the phone only (that copy dies with
the phone).
