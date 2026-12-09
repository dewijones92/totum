---
title: Two quick sound changes on a device make two reloads
kind: todo
status: not built, judged not clean enough (2026-12-09, wave E pack G); cheaper option noted
area: casting/pi
priority: low
requested: 2026-12-08
updated: 2026-12-09
---

# Two quick sound changes on a device make two reloads

Dewi's report of 8 Dec 2026 (19:39 on the LG): two sound changes a moment apart each reloaded the stream from the same place, and
the second one took more than 10 s to start. The step-down it caused was the real fault and is fixed at the source
([ADR 225](../adr/0225-wave-e-robustness-the-newest-reply-wins-state-files-are-replaced-whole-and-a-start-cannot-take-a-deck-down.md)
section 10). What remains is the second reload itself.

## What was asked, and why it is not built

Dewi's brief (9 Dec 2026): coalesce the two into one reload with a short settle (300 to 500 ms), but only if that is clean and
testable on a virtual clock; otherwise write the reason down and skip. It was not clean, so it is skipped:

- **`TargetDeck.changeSound` reloads at once, and 18 test calls rely on it** (`TargetAction.SOUND` in seven `:cli` deck test classes:
  `TargetDeckTest`, `TargetDeckLoadingPlaceTest`, `TargetDeckLookupLockTest`, `TargetDeckResilienceTest`,
  `TargetDeckPictureStepDownTest`, `TargetDeckGuardedStartTest`, `TargetDeckPausedEditsTest`). All seven classes are `runBlocking` tests on
  the real clock (none uses `runTest`), and they assert the new `PlayRequest` straight after the control. A settle delay turns each into a
  real wait or a rewrite onto the virtual clock, and `TargetDeckLoadingPlaceTest` pins "two changes, two reloads, the second reading the first's asked-for place" on purpose.
- **A pending reload is a new state every other control must honour.** The deck already has two (`pending` and `resolving`); a third
  must be cancelled or kept by Pause, Stop, Next, Previous, Jump, Remove, Seek (the place read at the change or at the reload?), a
  natural end, a lost link, and a save and restore (the saved sound against `loadedSound`). Each is a case to get wrong on a TV.
- **Every sound change would be 300 to 500 ms later**, including the usual single tap, to save one reload on a rare double tap.
- **The part that hurt is already fixed.** The wrong 720p step-down was the harm; the second reload now only costs a slow start.

## The cheaper option, if it is still wanted

Debounce on the phone, where the tile is: the sound tile's two taps inside about 400 ms send one `SOUND` control carrying the last
choice. No deck state, no change to what the deck pins, testable on the phone's virtual clock in `PlayerActionsTest`. The cost is the
same short delay on the phone's tile, and it covers a phone only (a second phone changing sound at the same moment still reloads twice).

## Where it is recorded

ADR 225 section 11; `docs/decisions.md` (the 9 Dec 2026 row for pack G).
