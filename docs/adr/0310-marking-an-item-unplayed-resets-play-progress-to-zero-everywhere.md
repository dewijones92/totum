---
title: Marking an item unplayed resets play progress to zero everywhere
kind: adr
status: accepted
updated: 2026-12-27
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

## Decision

- **UI (`PlayedSheetActions`).** `ActionSheet` decides its played rows from `PlayState` (or a collection of `PlayState`s for packs): `Unplayed` offers "Mark as played"; `InProgress` offers both "Mark as played" and "Mark as unplayed"; `Played` offers "Mark as unplayed".
- **One hand-played seam (`HandPlayedProgressStore`).** `AppContainer.progressByHand` wraps `randomStarts` and, on `setPlayed(id, false)`, resets the active player (`PlaybackController.resetToStart`), seeks any Pi target currently holding the item to `0` (`TargetsRepository.resetToStart`), clears any pending `RandomStarts` entry, and clears local and synced progress.
- **Reset seek guard (`ResetSeekGuard`).** `Media3PlaybackController.resetToStart` cancels any pending save job for the item, arms `ResetSeekGuard`, pauses an ended player so it does not auto-restart unasked, seeks to `0`, and suppresses the resulting `Chosen.BY_SEEKING` save when the seek lands near `0` so the row remains `PlayState.Unplayed`.
- **Pi targets (`TargetDeck`, `PlaceBook`).** `TargetsRepository.resetToStart` sends `TargetAction.SEEK` with `positionMs = 0` and `itemId` for any target whose current item matches. `TargetDeck` honours `itemId` on `SEEK` so a track change in flight never seeks another item and a `0` seek still clears `brokenOff` and `startPlaces` for the named item. `PlaceBook.reset` also clears any waiting `others[id]` entry.
- **Jellyfin and YouTube sync.** `JellyfinResumeStore` captures `durationMs` before deleting locally and refuses to adopt an older remote position while a newer unsent update waits (removing the stale unsent update only if remote is genuinely newer). `AccountPlaybackProgressStore` captures local `durationMs` before deletion and passes it to `PlayedByHandReporter`, which drops any stale pending outbox entry when the account holds no position for the video.

## Consequences

- Every surface that shows a partially watched or finished item offers "Mark as unplayed" in one tap.
- Marking an item unplayed resets saved progress, active phone/cast/Pi playback, pending random starts, waiting device places, and outbound sync queues cleanly back to zero / `PlayState.Unplayed`.
