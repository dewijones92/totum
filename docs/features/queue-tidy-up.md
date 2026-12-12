---
title: The queue tidies itself
kind: feature
status: built 2026-11-06 (tests written 2026-11-07); frees played downloads from 2026-12-12 (JVM tests green; not seen on a phone)
area: queue
updated: 2026-12-12
---

# The queue tidies itself

Dewi, 2026-11-06: queues of 5,828 and 11,460 items. Weekly (`queue-tidy`, a [periodic job](periodic-jobs.md)), played
talk older than the chosen age leaves the queue, and failed downloads are cleared.

## Rules (`QueueTidy`, `app/.../queue/QueueTidy.kt`)

An entry leaves only when **all** hold: it is talk (never `Listening.MUSIC`), it is not 🔒 locked, it is not the
playing item or in the playing item's group, it is played here (`PlayState.Played` in the local progress store), and
its last saved position is at least the age old. A finished item with no saved date is kept (never guessed old). Items in
progress, unplayed items and music are never touched. The queue is waited for (up to 30 s) to finish loading from disk
first, so the job cannot run against an empty queue.

Failed downloads go through `DownloadManager.clearFailed(why)` (`core/data/.../ClearFailed.kt`), which the Downloads
page's "Clear all" now calls too, so there is one copy of the rule.

## It also frees played downloads (2026-12-12, [ADR 241](../adr/0241-automatic-downloads-pause-under-2-gb-free-the-weekly-tidy-frees-played-downloads-and-the-channel-freshen-works-in-slices.md))

Dewi, 2026-12-12 ("Yes to all"): the tidy also deletes downloads that are **played and no longer in the queue** (the
FINISHED and NOT_QUEUED groups of [downloads clean-up](downloads-cleanup.md), through `finishedAndNotQueued()`), judged with
the items this same run takes out of the queue counted as unqueued. Never music, never 🔒 locked, never anything still
queued (the playing item and its group are queued, so they are safe). There is no age cutoff beyond "played and not queued".

A deleted file cannot come back, so **the delete waits for the Undo window**: the ids and sizes go in the same
`TidyUndoStore` batch as the queue entries, and the one-time `QueueTidyFreeWorker` (`jobs/`, scheduled by `QueueTidyWorker`
for 6 hours later) runs `QueueTidy.commitFrees`. It waits for the queue to load, judges every planned item again (queued
since, locked since, no longer played, file gone: kept and logged), and deletes through `DownloadManager.delete`, so through
`LockingDownloadManager` (ADR 75; a locked item is refused there too). **Undo** puts the queue entries back and keeps the
downloads (the toast says "↩️ Put 2 played items back in the queue, 3 played downloads kept"); **swiping the notification
away** ends the Undo but not the free. The Undo button now also shows when only downloads are planned. The tidy switch covers
it (off means nothing planned, and a planned free is dropped if the switch goes off first); the Settings summary says so.
The free is **phone only**: `QueueTidy` calls `deleteOnThisPhoneOnly`, so `DeletesAtHomeToo` leaves the Pi's copy (how other
devices and targets play the item) alone, and each freed line logs `home=kept`; a delete by hand still removes both.

Logs: a planning line per run (`downloaded`, `played`, how many and how many bytes will be freed, kept for being queued, locked
or music), up to 50 `will free <id> (size)` lines, at commit one `frees <id> (size): played and no longer in the queue` per
deletion (with `home=kept`), `keeps <id>` per item kept, and `freed N download(s) of M planned, total X`. The `tidy` done line carries the
planned count and bytes.

## What the person sees

- **Settings → Queue:** "Tidy the queue each week" (on by default) and "Tidy played talk older than" 7 / 14 / 30 /
  60 days (14 by default), with the last run under the switch: "✅ Queue tidied 2 days ago: 12 played items left the
  queue, 3 failed downloads cleared" (or "nothing to tidy", or "❌ The last tidy-up failed: …"). Both rows are in the
  Settings registry (`TIDY_QUEUE`, `TIDY_AGE`).
- **A notification** ("🧹 Queue tidied", housekeeping channel) when something moved, with **↩️ Undo** (2026-11-06).
  The tidied entries and the slots they left are kept in `queue-tidy-undo.json` (`TidyUndoStore`, entries as
  `SpeakerEntry`, the app's existing serialisable queue entry) for 6 hours, because the weekly worker's process is usually
  gone by the time you tap. Undo (`QueueTidyUndoReceiver` → `QueueTidy.undo`, waits for the queue to load) puts each
  entry back at its old slot with `PlaybackQueue.restoreAt`, cancels the notice and says how many came back; swiping the
  notice away, or the six hours passing, forgets the batch. Failed downloads that were cleared are not brought back (they were
  only records of failures).
- Items that "leave the queue for History": played items are recorded in History when they are played, so nothing is
  re-recorded here (that would reorder History by the tidy time). History keeps the latest 50 plays, so most items this
  old are already past it.

## Diagnostics

`tidy` lines: one summary per run (queued, finished, leaving, too recent, undated, and the kept-because counts:
music, locked, playing now, playing group, not finished), up to 50 leaving titles, and the result; `download` line
`clear failed (queue tidy-up, weekly): N failed download(s) forgotten`; the `jobs` lines.

## Tests (Batch A testing stretch, part A, 2026-11-07)

`QueueTidyTest` (13: age boundary exactly at the cut-off and a moment newer, undated kept, music, locked, in progress,
unplayed, the playing item and its group kept, failed downloads cleared and counted, undo into the old slots, undo twice,
an item queued again since, a run that tidies nothing keeping an earlier batch, forgetting the undo, every
`tidyKeepReason` and their order), `TidyUndoStoreTest` (8: taken once, the window boundary, a late take forgetting the
batch, a newer batch replacing, the file round trip, a dismissed batch, an unreadable file), and the notice's words in
`BatchAWordsTest` (instrumented). Seen failing with the cut-off comparison, the canonical window and the undo window
each changed.

Added 2026-12-12 (wave F pack F7), `QueueTidyTest` (+7: the delete waits for the window and then happens once; a played
download outside the queue is freed with nothing leaving the queue; locked, music, playing-group, queued and unplayed
downloads survive; undo keeps the downloads; a swipe ends the undo but not the free; every plan is judged again at commit;
the log lines), `TidyUndoStoreTest` (+6: due only after the window, an undo takes the frees with it, dismissal, the file
round trip, an old file still reads), `DownloadCleanupTest` (+2: `finishedAndNotQueued`). The `QueueTidyTest` cases were seen
failing against a stub that planned nothing; `TidyUndoStoreTest` was written after its code, so it was not seen red.

Still owed: the worker (`QueueTidyWorker`, WorkManager) and `QueueTidyFreeWorker` with the setting off and with an unloaded queue,
`QueueTidyUndoReceiver`, the Settings rows.
