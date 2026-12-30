---
title: Marking an item unplayed resets play progress to zero everywhere
kind: adr
status: accepted
updated: 2026-12-28
---

# 310. Marking an item unplayed resets play progress to zero everywhere

- Status: Accepted (Dewi asked on 27 Dec 2026: *"I also want 'mark as unplayed' to put play progress back to zero please"*)
- Date: 2026-12-27
- Extends: [ADR 193](0193-totums-played-state-is-pushed-to-and-repaired-on-the-account.md), [ADR 283](0283-a-place-reached-on-a-device-comes-back-to-the-phone.md)

## Context

Marking an item unplayed only deleted its local progress row and reconciled YouTube's history. Several paths still left non-zero play progress behind or prevented reaching the action at all:

1. **Partially watched (`PlayState.InProgress`) items had no "Mark as unplayed" menu entry.** `ActionSheet` branched on a single `played: Boolean` (`playState.isPlayed`), so any half-watched item (in lists, Carry on, Queue, or the full player) offered only "Mark as played". Multi-item torrent packs also hardcoded `played = false`.
2. **An active or paused player stayed at its old position and overwrote the reset.** `ProvideItemActions` and `ProvidePlayStates` called `progressByHand.setPlayed(id, false)` without touching `PlaybackController`. While playing, the position ticker wrote the old position straight back into `PlaybackProgressStore`; while paused, resuming or switching away wrote it back too. Simply calling `seekTo(0)` would also trigger `onPositionDiscontinuity` with `Chosen.BY_SEEKING`, turning `PlayState.Unplayed` into `PlayState.InProgress(0, duration)`.
3. **A Pi target holding the item stayed at its old position** and reported newer timestamps back on the next poll, and `PlaceBook.reset` left stale waiting `others[id]` entries behind.
4. **Pending shuffle random starts survived a reset.** `progressByHand` bypassed `RandomStarts`, and `RandomStarts` did not drop its pending start on `setPlayed(id, false)`.
5. **Jellyfin offline resets could be overwritten by older remote progress**, and `JellyfinResumeStore.setPlayed` read `durationMs` after deleting the local row.
6. **YouTube outbox updates queued before the reset survived when the account cache did not hold the item yet**, and `AccountPlaybackProgressStore.setPlayed` deleted the local row before `PlayedByHandReporter` read its duration.

7. **YouTube could bring the old place back.** The phone reads the account's history at most every five minutes, so a reset made soon after watching was not told to YouTube ("the account holds no position"), and the next read brought back the place this phone had itself reported.

## Decision

- **Words.** The action reads **"Mark as unplayed, back to 0:00"** everywhere, and a queue group's reads "↩️ Start again (mark unplayed, back to 0:00)". "Mark as unplayed" alone did not tell the owner of a half-watched item that it goes back to the start.
- **Where.** `PlayedSheetActions` decides the played rows from `PlayState`: `Unplayed` offers "Mark as played", `InProgress` both, `Played` only the reset. They sit right after the queue and playlist rows of the one `ActionSheet`, in sight without scrolling. With several items chosen, the reset is the chip after "Add to queue", shown when any of them is started or played. A pack's menu counts all its files; a book's menu resets the chapters started on this phone (`ArchiveBooks.isChapterOf`).
- **One seam for a mark by hand (`HandPlayedProgressStore`, `AppContainer.progressByHand`).** On `setPlayed(id, false)` it resets the player (`PlaybackController.resetToStart`) and the Pi targets (`TargetsRepository.resetToStart`), then clears the random start, the waiting device place, and the saved and synced progress.
- **The player.** `resetToStart` seeks to 0, keeps a paused item paused, pauses an ended one, cancels the last save if it is still running, and drops the item from the gapless line-up if it was lined up at its old place. `ResetSeekGuard` then leaves out every save of that item that has not left the first five seconds, and for ten seconds any save it could not have played to since the reset. A seek by the listener is always saved.
- **Pi targets.** The item a target is on is sent `SEEK` to 0 with its `itemId`, so a change of track in flight never seeks another item. An item waiting in a target's queue with a place to start at is sent `SEEK` with `itemIds` and no `positionMs`; a Pi that is not yet updated ignores that.
- **Jellyfin.** The length is read before the row goes, and an older place on the server is not taken while the reset waits to be sent.
- **YouTube.** The account is told 0 when it holds a place **or** the item was started here; that report replaces one still waiting. For ten minutes after a reset (`AccountResets`), or while it waits to be sent, an account place no further than what was reached here is old news and is not acted on. A place further than that is somebody watching elsewhere, and still wins.

## Consequences

- YouTube's history never shows less than 10%, so its own site may still show the item as started.
- An item started here is reported at 0 even if YouTube had not yet listed it, which can add it to the history. It was already there or on its way, because playing it reports it.
- Whoever watches the same video elsewhere to a lower place within ten minutes of the reset is not followed.
- A book's menu knows only chapters played on this phone.
