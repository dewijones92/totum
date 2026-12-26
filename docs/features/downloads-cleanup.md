---
title: Downloads clean-up suggestions
kind: feature
status: built 2026-10-13; on main since then and in every release from v0.1.606; whether Dewi has used it on his phone is not recorded here
area: downloads
updated: 2026-12-26
---

# Downloads clean-up suggestions

> **Status correction (2026-12-12).** This said "not yet on the phone", which was true on the day it was written and had not been
> revisited in two months. The feature commit (`f82148596`, 2026-10-13) is contained in release tags from `v0.1.606`, and
> `CleanupCards.kt` is on `main` today (last touched 2026-12-03). The docs cannot say whether it
> has been seen on the phone, so the status now says that instead of a claim.

Under the storage line in Library's Downloads, **Suggested clean-up** shows a card per group that has
anything in it: `🧹 Free 2.3 GB · 14 not opened in 30 days`, then finished, over 500 MB, and not in the
queue. A card opens the list with every file ticked; untick what to keep and press `Delete N · X`.
Deleted items leave the queue too. Both pillars, one rule. Decision and reasons:
[ADR 31](../adr/0031-downloads-suggest-groups-to-delete.md).

The weekly [queue tidy](queue-tidy-up.md) now applies the overlap of the finished and not-in-the-queue groups on its own (2026-12-12,
[ADR 241](../adr/0241-automatic-downloads-pause-under-2-gb-free-the-weekly-tidy-frees-played-downloads-and-the-channel-freshen-works-in-slices.md)),
6 hours after its notification so that Undo is real.

## Seam

- `core/domain/…/DownloadCleanup.kt`: `suggestCleanup` (the rule), `CleanupCandidate`, `CleanupRules`
  (30 days, 500 MB of a million bytes), `finishedAndNotQueued()` (the overlap the weekly tidy frees) and `asCleanupCandidate` (the one mapping
  from a download, used by the Library and the tidy).
- Dates on the download row (`DownloadEntity.downloadedAtEpochMs`, `openedAtEpochMs`, database v27),
  surfaced on `DownloadedMedia`; `DownloadManager.noteOpened`, called from the controller's `onPlay` in
  `AppContainer`.
- `app/…/ui/library/LibraryViewModel.kt`: `cleanup` (downloads × play states × queue) and
  `deleteSuggested`, which takes each matching entry out with `PlaybackQueue.remove`.
- `app/…/ui/library/CleanupCards.kt`: the cards and the review dialog, placed by `LibraryContent`.

## Logs

`[library] clean-up suggestions from N download(s): NOT_OPENED=3/1.2 GB, …` whenever the groups change;
`clean-up BIG opened`, `… ticked, … kept`, and `clean-up BIG: deleting N file(s), X, M taken out of the
queue: <id> (size, downloaded=…, opened=…)`. `[download] opened <id>` when a play starts on a downloaded
item.

## Tests

- `DownloadCleanupTest` (JVM): each group, the 30-day and 500 MB boundaries, a re-download judged from
  its new date, undated files never unopened, a file in several groups, largest first, nothing → nothing.
- `CleanupSuggestionsTest` (JVM): groups from files, play states and queue together; delete removes the
  files and their queue entries; unticked files untouched.
- `CleanupCardsTest` (instrumented): card text, review starts all ticked, untick then delete, nothing
  ticked cannot delete, no suggestions no cards.
- `DownloadDatesTest` (instrumented, `:core:database`): dated on finishing, kept on rewrite with its open,
  a re-download re-dated, an open of nothing is a no-op, the v26→v27 migration dates existing rows.

## A better copy has its own date (2026-12-25, [ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md))

A video that takes its sound copy's place, or a sharper copy that takes a softer one's, is often saved under the same file name. It
kept the old copy's date, so clean-up could suggest it on the day it was fetched. The date is now kept only for the same copy: the
same file, sound or video as before, and the same picture height. A height that was unknown and is learned later is still the same
copy. Tests: `DownloadDatesTest` (2 new).
