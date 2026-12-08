---
title: Download files are named from a digest, the queue saves only what changed, and a cancel survives a restore and holds in Trip mode
kind: adr
status: accepted
updated: 2026-12-08
---

# 226. Download files are named from a digest, the queue saves only what changed, and a cancel survives a restore and holds in Trip mode

- Status: Accepted
- Date: 2026-12-08
- Builds on: [ADR 75](0075-a-locked-download-is-kept-until-unlocked.md) (every delete goes through the one manager),
  [ADR 218](0218-a-cancel-is-remembered-and-a-film-the-pi-keeps-is-never-fetched-by-the-queue.md) (the cancel memory)
- Dewi, 2026-12-08 (wave E, the scout's pointers; the shape below was chosen by the builder).

## Context

1. **A download's file name could be shared.** `DefaultDownloadManager` named every file from `value.hashCode().toUInt()`
   of the item id, with no check. `String.hashCode()` is 32 bits and two different ids can share one (`"Aa"` and `"BB"` are
   the textbook pair), so two items could be fetched into the same file, and deleting one deleted the other's bytes. On
   Dewi's phone (773 download records in the 3 Dec dump) no two ids collide today, so this was latent, not seen.

## Decision

### 1. File names come from a SHA-256 of the id; old files keep their old names

- **New files** are named `<first 16 bytes of SHA-256(id) as hex>.media` (and `.upgrade.media`, `.incoming.part`):
  32 hex characters, so no two ids share one, and a new name can never equal an old one (old names are at most ten
  decimal digits). `DownloadFileNames` (`:core:data`) is the one place a name is made; it pins the exact digest in a test so
  an update can never rename what it already wrote.
- **Old files are not migrated and not renamed.** The ~509 downloaded files on the phone keep the `<hashCode>.media` name
  they have. Every consumer already reads the path from the record (`DownloadState.Downloaded.localPath`), so playing,
  listing and deleting them is unchanged and nothing has to move. Migrate-on-read was rejected: renaming 509 files at
  start-up (or on first touch) risks a half-renamed state if the process dies, writes a path into every record, and buys
  nothing a record that already holds the path does not give. The rules that follow from keeping them:
  - **A replacement lands at the old copy's own path.** `finalFile(id, held)` returns the held copy's path when it is in
    the downloads folder and is a `.media` file, otherwise the new digest name. An upgrade (sound to video) or an adopted
    file therefore never leaves the old copy orphaned and never moves it.
  - **A file another item's record points at is never deleted.** Two ids that already shared an old file (the latent
    state) both have a record naming it; `deleteIfOurs` and the leftover sweep check the other records' paths first, so
    deleting one item keeps the file the other still plays from. The record goes, the file stays, and a `dewidebug` line
    says why.
  - **A leftover with no record is still cleared.** A delete or cancel sweeps the item's four possible names (digest and
    old, file and upgrade file) with their `.part` and work folders, minus any a record holds.
- A download interrupted by the app dying *across the update* restarts from zero once, because its partial file sits under
  the old name and the restart writes the new one (the old partial is cleared when that item is next deleted or cancelled).
  Not worth a lookup: it is one restart for a download that was already restarting.
- **Notification and request ids built from `hashCode()`** (`LiveNotifier`, `DownloadCancelReceiver`,
  `RunningDownloadNotifications`, `GroupNewsWiring`, `HomeNotifications`) were looked at and left: a clash of
  `LiveNotifier`'s 32-bit request code needs two live videos to share a hash (about one in four billion per pair). The
  16-bit buckets of `DownloadCancelReceiver` (10 of the 773 ids on the 3 Dec dump share a bucket with another) matter only
  while both downloads run at once, and are listed in the todo for a one-line fix with an intent URI.

## Consequences

- **Logs:** the `start` line carries `[file=<name>]`; a record shared between two items and a leftover skipped for the same
  reason each log a `dewidebug` warning, so a report can say whether a delete kept a shared file.
- **At scale:** a delete or cancel now reads the whole record map once (`observeAll().first()`, 773 entries) to know which
  paths other items hold; the bulk delete of 509 items is 509 reads of that map, which is milliseconds.
