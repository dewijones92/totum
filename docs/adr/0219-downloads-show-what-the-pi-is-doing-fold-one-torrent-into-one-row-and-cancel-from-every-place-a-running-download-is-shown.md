---
title: Downloads show what the Pi is doing, fold one torrent into one row, and cancel from every place a running download is shown
kind: adr
status: accepted
updated: 2026-12-08
---

# 219. Downloads show what the Pi is doing, fold one torrent into one row, and cancel from every place a running download is shown

- Status: Accepted
- Date: 2026-12-08
- Builds on: [ADR 75](0075-a-locked-download-is-kept-until-unlocked.md) (one delete seam), [ADR 77](0077-a-download-asks-sound-or-video-and-quality.md),
  [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md) (the same kind of thing looks and behaves the same everywhere),
  [ADR 168](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md) (a retrying Pi job is WAITING with a retry), and the live
  progress strip rule in CLAUDE.md (async work shows itself)

## Context

Batch D, findings 308, 309 and 310 (Dewi's phone, 2026-12-07/08):

- **308.** The Downloads tab said "In progress (0)" while the Pi was downloading. Pi jobs lived only in their own "On the Pi" section,
  so the count and the list a person looks at first knew nothing of them.
- **309.** One whole-audiobook, discography or series torrent filled the lists with ~189 rows, one per file, on the phone and in the
  Pi's list, in progress and done.
- **310.** A running download could be stopped from a few places (the Downloads rows, the operations strip) but not from the rest of
  the places it is shown: its row elsewhere, its item page, its search result, its notification.

## Decision

### One answer to "what is downloading", Pi included

`activeDownloads(phone, home)` (`ui/library/ActiveDownloads.kt`) is the one list: the phone's own downloads plus every Pi job that is
busy (WAITING or DOWNLOADING) and not retrying, minus any item the phone is already downloading itself. A retrying Pi job is a
`RetryRow` beside the phone's retrying rows (`retryRows`). The Pi section of the Downloads page lists only what is no longer in
flight (DONE and FAILED jobs); a busy job is never in both lists. Pi rows are marked with the 🏠 Pi place word and carry the Pi's own
byte progress. `HomeJob.inFlight` (`busy || retrying`) is the single definition.

An item is one row: `runningDownloads(inProgress, failed, home)` is the one function that builds the In progress and Retrying
lists, called by the Downloads page and by the hub summary, and it gives each id to the first list that claims it, in this order:
the phone's own in-progress row, the phone's retrying row, then the Pi's (running or retrying). So an item the phone is
downloading and the Pi is retrying, or the reverse, shows once and counts once in `runningCount`.

The Library hub summary (`downloadsSummary`) counts the same lists, so "running" there equals the page's In progress count, and a
phone download that is retrying counts as running, not failed (it has a retry plan). This changes the hub's number: before, a
retrying phone row was counted as failed on the hub and as retrying on the page.

### One torrent is one row, wherever its files are listed

`DownloadFolds.fold` (`:core:data`) folds entries whose ids are `torrent:<hash>:<index>` into one `Folded.Many` when two or more share
a hash, at the position of the first member; anything else stays `Folded.One`. `TorrentIds.hashOf` (`:core:domain`) is the one place
that reads the hash, now also used by `HomePlay`. The group title is the torrent's cleaned name (the files' `author`), falling back to
the first twelve characters of the hash. The same fold feeds In progress, Retrying, Failed, Finished (on the phone) and the Pi
section, so the rule is stated once and the lists cannot disagree.

The count line is `<kind emoji> finished of total files` (ADR 43). Finished is the distinct files of that hash finished on the phone or on the
Pi, minus any still active; total is the members shown plus finished. Progress is `(finished + sum of the in-flight fractions) /
total`. A group sits under Running if any member is not waiting, otherwise under Waiting. Expanding a group (a saveable `OpenGroups`
list of keys) reveals its files as the ordinary rows. Expand state is per list, so the same torrent can be open in one list and closed
in another.

### Cancel everywhere a running download is shown, through one path

`DownloadCancel` (`downloads/DownloadCancel.kt`, `AppContainer.downloadCancel`) is the only caller of the existing cancel paths:
`DownloadManager.cancel` for the phone and the new `HomeDownloads.cancelRunning` for the Pi. `cancelRunning` cancels only jobs that are
busy, because `HomeDownloads.cancel` also deletes a DONE job at home and a Cancel must never delete a finished copy. A group cancels
the snapshot of the ids it shows. A cancel that stops a busy Pi job is remembered like a phone cancel
([ADR 218](0218-a-cancel-is-remembered-and-a-film-the-pi-keeps-is-never-fetched-by-the-queue.md)): `cancelRunning` records it, so
every route to it (including the strip's own Cancel of a Pi job, which now goes through `cancelRunning` rather than the delete-capable
`HomeDownloads.cancel`) behaves the same. UI code reaches it through `ItemActions.cancelDownloads` / `cancelDownload`,
notifications through `DownloadCancelReceiver`.

`cancelEverything(where, scope)` takes a scope: `EVERYTHING` (phone and Pi, used by the Downloads page's Cancel all) or `PHONE_ONLY`
(used by the phone notifications' Cancel all, which only ever listed phone downloads, so it must not stop Pi jobs the notice never
showed). The scope is logged. A group cancel logs one summary line from the download manager (how many were running, how many had
nothing running) instead of one "nothing was running" line per member (`DownloadManager.cancelAll`).

Where a running download is shown, and what Cancel does there:

| Place | Cancel |
|---|---|
| Downloads page, running rows | already had one; now also on Pi rows |
| Downloads page, waiting rows | already had one |
| Downloads page, retrying rows | new |
| Downloads page, a group card | new: cancels every file shown in the group |
| Downloads page, "On the Pi" section | DONE and FAILED jobs are removed at home; a row that has become busy is stopped through `DownloadCancel` ("a Pi row on the Downloads page", `HomeSection.removeOrStop`) |
| Operations strip | Cancel and Cancel all as before; the strip's cancel of an episode batch now goes through `DownloadCancel` (phone and Pi, remembered), and the strip's cancel of a Pi job's own bar through `cancelRunning` |
| A row's progress ring | new: tap to cancel (a Pi-busy item shown in an ordinary row has it in the sheet and item page only, since the ring is phone state) |
| Item long-press sheet | new |
| Item page | new |
| Torrent search result chip | new: cancels the whole torrent's running files |
| Download notifications | new: per download (phone notices, and the Pi "started" notice for its job: phone and Pi), and "Cancel all" on the summary and on the holding notice, which is `PHONE_ONLY` |

A "started" notice's Cancel is a logged no-op once its job has finished.

### Seams reused, and the new ones

Reused: `DownloadManager.cancel` (phone cancel), `HomeDownloads` and its job list (the Pi), `MediaItemRow` / `MediaItemSheet` /
`ItemActions` (rows, sheet and item page get Cancel through the existing actions interface), `CopyOffers` (the item page and sheet
decide whether Cancel is offered), `rowCard`, `StorageSummary`, the `Transfer` words (`transferWords`), `Diag`, and the
notification builders. New, each the only one of its kind: `DownloadFolds` (the one grouping function, called only by the one
`foldedRows` list helper, which also draws the one `DownloadGroupCard`; the active list's richer card wraps the same card),
`DownloadCancel` (the one cancel path; `LibraryViewModel.cancel` and `cancelAll` were removed as a second one, and their tests moved
to `DownloadCancelTest`), `runningDownloads` (the one builder of the running lists, shared by the page and the hub),
`CancelScope`, `DownloadManager.cancelAll` / `rememberCancelled`, `TorrentIds.hashOf` (the one reader of a torrent id's hash, replacing a copy in `HomePlay`) and
`HomeDownloads.cancelRunning` (Cancel that cannot delete a finished Pi copy, which the existing `cancel` can).

## Consequences

- Dewi's 189-row torrent is one row with a count on every list; the Pi's work is visible where he looks first.
- There is no group-level remove for finished or failed groups yet (the rows inside still have their own).
- The hub summary's "failed" excludes retrying phone downloads (a deliberate consistency change, above).
- Logged with `dewidebug` prefixes: each cancel (where it came from, how many ids, how many were running), group open/close, and the
  Pi-section split of in-flight versus finished jobs.
- Batch D review follow-up (8 Dec 2026): the phone notifications' Cancel all no longer stops Pi jobs; the Pi rows, the episode batch's
  strip Cancel and the Pi job's strip Cancel use the one path; a cancel of a busy Pi job is remembered; a group cancel logs one line;
  an item shows once across the running lists.
- Tests: `DownloadFoldsTest`, `TorrentIdsTest` (JVM, outside `:app`); `ActiveDownloadsTest`, `DownloadCancelTest`, `CopyOffersTest`,
  `HomeSectionCancelTest`, `CancelMemoryAcrossQueueAndHomeTest`, `EpisodeBatchProgressTest`, `TorrentAtHomeTest` (`:app` JVM); `DownloadGroupCardTest`, `HomeJobsScreenTest`, `DownloadRowStatesTest`, `RetryClockScreensTest` (instrumented).

## 2026-12-08 amendment: a group card's emoji follows its files' kind

Every torrent group card wore a fixed 📚 whatever it held. `KindEmoji` (`:core:domain`) is now the one kind-to-emoji
table (🎵 music, 🎧 audiobook, 📺 video, 🔴 live, ⏺️ was live, 📱 short, 🎙️ podcast); `DownloadFolds.fold` takes a
`kindOf` and puts `KindEmoji.ofGroup` on `Folded.Many.emoji`: the kind the files share, or 📚 when they differ or the kind is
unknown. The group strings take the emoji as an argument instead of writing one; the `item_kind_*` strings (the item page's
Kind fact) already began with the same glyphs, and a test pins them to `KindEmoji` so the two cannot drift. A stored torrent
item's kind is whatever it was added as (STANDARD unless added as music or an audiobook), so a film or a season is 📺.
Tests: `KindEmojiTest`, `DownloadFoldsTest`, `DownloadGroupStringsTest` (red first: the strings wrote 📚).
