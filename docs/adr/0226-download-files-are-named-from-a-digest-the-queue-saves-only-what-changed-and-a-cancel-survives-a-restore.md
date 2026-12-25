---
title: Download files are named from a digest, the queue saves only what changed, and a cancel survives a restore and holds in Trip mode
kind: adr
status: accepted
updated: 2026-12-11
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

2. **Every queue save rewrote the whole queue.** `RoomQueueStore.save` and `replace` called `dao.replaceAll` (delete every
   row, insert every row) in one transaction. Dewi's queue is about 5,857 rows (the 3 Dec dump), so advancing the cursor
   by one item wrote 12,000 rows (6,000 deletes and 6,000 inserts, counted for a 6,000-row queue).

3. **The cancel memory (ADR 218) did not survive a restore, and Trip mode ignored it.** A backup carried the queue but not
   which downloads you had cancelled, so a restore onto a phone (or a reinstall) let the queue fetch them all again. Trip
   mode decided what to fetch and copy in `planTrip`, which never read `cancelledByUser`, so it re-copied a film you had
   cancelled at home through the same `copyNow` your own "Copy now" uses.

4. **The Pi-to-phone follower re-asked a failed copy on every refresh.** `HomeFollower.wanted` treated `Failed` as "ask
   again", so a copy that kept failing (a full phone, a members-only video) was requested again each time the Pi's job
   list refreshed, for ever. `QueueAutoDownloader` already had the rule that stops this, as a private function.

5. **A finished download could remove a newer download's claim.** `DefaultDownloadManager` released a job's entry in
   `running` with `running.remove(id)` from its completion handler, which runs on its own coroutine some time after the
   job ends. If the item was asked for again in between, the late handler removed the *new* job's entry: a later Cancel
   found nothing to cancel, and `recoverStranded()` saw a running download with no job.

## Decision

### 1. File names come from a SHA-256 of the id; old files keep their old names

- **New files** are named `<first 16 bytes of SHA-256(id) as hex>.media` (and `.upgrade.media`; a file being sent in
  is `<digest>.<uuid>.incoming.part`, one for each sending, since 2026-12-24):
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
    state) both have a record naming it; `DownloadFiles.deleteIfOurs` and the leftover sweep check the other records' paths first, so
    deleting one item keeps the file the other still plays from. The record goes, the file stays, and a `dewidebug` line
    says why. This holds only for files in the download folder: a record that points outside it (the Pi's library files,
    ADR 111) is decided by the `mayDelete` owner check alone, because the first version of this guard also protected
    those and left a torrent's file on disk after its job was deleted while a Jellyfin pointer named the same path
    (`HomeJellyfinDedupeTest`, found by the full gate; `DownloadFilesDoNotCollideTest` now pins it).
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

### 2. A queue save writes only what differs from what is stored, with no schema change

- `RoomQueueStore` holds a mirror of `queue_items` (row ids included), set by `load()` and by every write. `save` and
  `replace` plan a diff against it (`QueueRowDiff`): rows are matched by item id; a row is unchanged, **moved** (only its
  position differs), **updated** (anything else differs) or **inserted**; stored rows with no match are **deleted**. One
  `@Transaction` (`QueueDao.applyChanges`) runs the deletes, the position-only updates, the full updates, then the inserts.
- **The table is identical to the old write.** Positions stay dense (`0..n-1`) and every column is the value the whole-queue
  write would have stored, so nothing that reads the table changes and Room's schema is untouched (no migration, no
  `RollBack.kt`). Row ids are not part of the table's meaning (nothing reads them), so a diff keeps a row's id where the
  old write issued a new one.
- **Duplicates:** an id present twice is matched in order, so two rows of one item stay two rows.
- **Fail closed:** the mirror is cleared before a write and set only after it finishes. A write that throws, or no mirror
  (before `load()`, after a failed write), makes the next save the whole-queue write once, which rebuilds the mirror. The
  store-side refusal to save before a successful `load()` (ADR 56 amendment) is unchanged. A mutex serialises writes.
- **Limit, chosen:** dense positions mean a mid-queue insert or removal writes one position-only update per later row (at
  worst the whole queue, one column each). Cursor advance, append, remove-last, no-change and a one-row edit are 0 to 2
  rows. Gapped positions would make the rest one row, but change what the column means: listed in
  `docs/todos/sparse-queue-positions.md`, not built.
- **Proof:** `QueueSavesOnlyWhatChangedTest` runs 40 seeds of 60 random edits (insert, remove, move, replace, shuffle,
  duplicate, clear, append, cursor jumps) and compares the table with the one a whole-queue write produces for the same
  snapshot, ignoring row ids, then reloads it. Row counts for 6,000 rows are in the commit message.

### 3. The cancel memory travels in a backup, and Trip reads it through the same one check

- **Backup:** `Backup.cancelledDownloads: List<String>` (optional, default empty, so an older file reads as none and the
  format version stays 1). `BackupService.Extras.downloads` (the `DownloadManager`) supplies it: `create` writes
  `cancelledByUser`, `restore` calls `rememberCancelled` for each id. Restore is additive like the rest of the backup: the
  phone's own cancels stay, a backup without the list changes nothing, and a blank id is dropped. A change to the memory is
  a backup signal (`changes()`), so Drive backup runs after a cancel. `RestoreSummary.cancelledDownloads` counts them.
- **Trip:** the one check is membership of `DownloadManager.cancelledByUser`, which `HomeFollower` and
  `QueueAutoDownloader` already use. `TripPorts.cancelled` hands the set to `TripInputs.cancelled`, and
  `givenUpReason` (the one place `planTrip` decides an item or a Pi file is not asked for) returns "you cancelled its
  download…" first, so it covers a fetch, a queued item copied from the Pi and the other Pi files in one rule, and the
  reason is logged once per item through the existing `trip: not fetching` line. An explicit Copy now is not a Trip pass
  and still copies (it clears the memory through `HomeDownloads.copyNow`'s own path, as before).
- **Scope note, for Dewi:** the brief named Trip's Pi copies (`copyNow`). The same rule also stops Trip fetching a
  *queue* item you cancelled on the phone, because that is what the queue's own auto-download does with it and a second
  rule for Trip would be the inconsistency CLAUDE.md warns about. If you want Trip to fetch those anyway, it is one
  condition in `givenUpReason`.

### 4. The Pi follower uses the queue's failed-copy rule, from one shared class

- `FailedAskGate` (`app/.../downloads`) is the one place "should a Failed copy be asked for again by itself?" is decided,
  taken out of `QueueAutoDownloader.failureSkip` (which now calls it) and used by `HomeFollower` as the last filter before
  a copy starts, so a copy that another rule declines is not counted as asked. Permanent failures (`isPermanent`) are never
  asked again; any other failure is asked once per session per gate. Each follower owns its own gate, so the session
  allowance is per follower, and it is not persisted (a new launch deserves one fresh try, as before).
- **Out of space:** the coordinator's wording allowed "only when free space has changed enough (or once per session)". The
  once-per-session rule is what is built: it already stops the loop, and a free-space trigger needs a new port and a
  threshold nobody has chosen. A full phone is therefore re-asked on the next launch, or by Copy now.
- **Logs:** `dewidebug "<title>": ready at home but not copied to the phone by itself (<label>): <why>; Copy now still
  copies it`, once per item and reason.

### 5. A job releases only its own claim

- The completion handler uses `running.remove(media.id, job)`, which removes the entry only while it still holds this job.

### 6. A download's origin travels with its call, so a hand tap cannot take an automatic mark

- Found and seen red first: `markAutomatic`/`markWifiOnly` left a mark in `DefaultDownloadManager.marked` that the next
  `start` for that id removed, whoever called. The automatic callers marked and then called `download` as two steps, and
  `start` first awaits `store.get`, so a hand tap that reached the lock inside that window was recorded as `WIFI_ONLY` or
  `AUTOMATIC` (`expected:<HAND> but was:<WIFI_ONLY>` in `AHandTapKeepsItsOwnOriginTest`).
- Fixed (Dewi's go, wave E): the origin is a coroutine-context element, `DownloadOriginMark`, set with
  `withDownloadOrigin(origin) { download(...) }` and read by `start` through `currentDownloadOrigin()` (default `HAND`).
  `QueueAutoDownloader` (`AUTOMATIC`), `HomeFollower`, `HomeDownloads.copyNow` and `EpisodeDownloads` (`WIFI_ONLY`, or `HAND`
  when not asked for Wi-Fi) wrap their own call; `resumeOrFail` re-asks under the persisted origin. `markAutomatic`,
  `markWifiOnly` and the `marked` map are gone, so there is one way to say it and nothing to take by another caller.
  `LockingDownloadManager` and `PendingDownloadDeletes` delegate in the same coroutine, so the element reaches `start`
  unchanged. A call that finds the item already fetching is answered "already fetching" and its origin is dropped with it.
- Log: `dewidebug "<title>": starting with origin=<origin>, from the asking call`.

### 7. A finished download records the copy that actually landed (9 Dec 2026, wave E pack G)

- Found by builder F and left open ("a second persisted field"); built on Dewi's go of 9 Dec 2026. `JsonDownloadStore` kept one
  `audioOnly` per row, the one **asked for**, so a Downloaded state read what was asked for rather than what was on disk
  (`the request overrode the copy that landed expected:<false> but was:<true>`). Every reader of a Pi job's Downloaded state was
  wrong whenever the two differed.
- Now `Row` carries a second, nullable `landedAudioOnly`, written from `DownloadState.Downloaded.audioOnly` on `put` and read by
  `Row.state()` for a Downloaded row (a full copy's `height` is read only when the copy that landed is not sound). The asked-for
  `audioOnly` stays as it was and is what `request()` returns, so a retry, a resume and `HomeJellyfinDedupeTest` (which records
  "what was asked for, sound only included" on purpose for a Pi pointer at a library file) are unchanged and unedited.
- **Old files:** a row with no `landedAudioOnly` key reads it as the asked-for flag, which is what every old row meant, so nothing
  already on the Pi changes meaning. Only a row written after this change carries the key, and only a Downloaded row (`null`
  otherwise, so it is not encoded).
- **The phone's `RoomDownloadStore`** already stored the landed value in its one column, so it needed nothing. In
  `DefaultDownloadManager` the upgrade path's log word ("the sound copy is kept") now comes from the kept copy's own flag rather
  than the request's; the flag it writes back with the kept copy stays the asked-for one.
- Log: `dewidebug <id> landed as a <sound|full> copy though a <sound|full> copy was asked for; the copy that landed is what it
  reads as`, once per such write.
- Tests: `JsonDownloadStoreTest` (4 new: a film that landed from a sound request reads as full while `request()` keeps what was
  asked for; a sound copy that landed from a request for the picture reads as sound; a file written before the field reads as it
  always did; an unfinished row records no landed copy). Red at `the request overrode the copy that landed expected:<false> but
  was:<true>`, `a sound copy that landed from a request for the picture reads as sound expected:<true> but was:<false>` and, for
  the old-file test, the written row had no `landedAudioOnly` key (the test asserts the key is there before removing it); the
  unfinished-row test passes before and after by design (it guards the key not being written).

### 8. `load()` reads the table under the write lock (pack H, 11 Dec 2026)

- Found by the end-of-batch review: `load()` read `dao.all()` and only then took the write lock to set the mirror, and
  `BackupService` calls it at runtime. A save that landed between the two left the mirror older than the table, so the next
  diff deleted rows it believed were stored and inserted ones that already were.
- Seen red: with a save landing between the read and the assignment, the table after the next save was `[q1]` where
  `[q0, q1, q2]` was expected (`RoomQueueStoreTest`, through a `FakeQueueDao.afterRead` hook).
- Now the read and the assignment are one step inside `writing.withLock`, so a save waits for the read and the mirror is what the
  table held when the lock was released. Logged: `dewidebug queue read under the write lock: N rows, now the copy this store diffs against`.

## Consequences

- **Logs:** the `start` line carries `[file=<name>]`; a record shared between two items and a leftover skipped for the same
  reason each log a `dewidebug` warning, so a report can say whether a delete kept a shared file.
- **At scale:** a delete or cancel now reads the whole record map once (`observeAll().first()`, 773 entries) to know which
  paths other items hold; the bulk delete of 509 items is 509 reads of that map, which is milliseconds.
