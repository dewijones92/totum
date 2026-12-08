---
title: 🔒 A Pi target deck holds its lock while it looks up streams, so Pause, Stop and Next wait behind a slow lookup
kind: todo
area: casting/pi
priority: medium
status: built 2026-12-08 (ADR 225 section 3; JVM tests seen red then green; not seen on a real TV or the Pi)
updated: 2026-12-08
---

# 🔒 A Pi target deck holds its lock while it looks up streams

**Done 2026-12-08, [ADR 225](../adr/0225-wave-e-robustness-the-newest-reply-wins-state-files-are-replaced-whole-and-a-start-cannot-take-a-deck-down.md) section 3.** The rest of this file is the problem as found on 4 Dec; the built design is in the ADR (a generation counter and the lock released around the look-up, not a cancellable job, so a hung look-up is dropped rather than cancelled).

Found by the 4 Dec 2026 read-only review of the Pi server; investigated, not fixed, in the change for
[ADR 213](../adr/0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md).

## What is true in the code

`TargetDeck.reachingFirst` runs its block inside `lock.withLock`, and `startAt` is called from inside that block (a play, a
jump, a next, the pending start, an item ending). `startAt` loops over the queue: for each entry it awaits
`lookUpBesideTheLinkOrNow`, which calls `sounds.streamFor` (a yt-dlp extraction, a Jellyfin lookup, a Pi file lookup), and when
an entry has no stream it records the trouble and moves to the next entry **without releasing the lock**. So:

- one item whose lookup takes 20 s holds the deck's lock for 20 s, and a queue of ten unplayable items holds it for ten lookups;
- every other command for that target (`controlLocked` Pause, Stop, Next, Volume's refresh path, a sleep timer's pause, `ended`,
  `lost`) waits for the lock, so on a slow link Pause and Stop hang for as long as the lookups take;
- `state()` takes no lock, so the phone still sees the target as it was and the screen gives no hint that its Pause is queued.

The early lookup (`beginLookUpBesideTheLink`) starts the first lookup beside the link, which shortens the first wait but not the
pass-over loop.

## What a fix looks like

Resolve outside the lock, then re-check under it:

1. `startAt` takes a generation number (`startGeneration`, bumped by anything that changes what should play: Pause, Stop,
   Next, Previous, Jump, Remove of the current item, a new REPLACE queue, `lost`).
2. The lookup (and the pass-over loop over later entries) runs with the lock released, as a cancellable job kept in a field.
3. Back under the lock, the start applies its result only if the generation is still the one it began with; otherwise it drops
   the result and logs `dewidebug … start of <id> abandoned: generation moved`.
4. Pause, Stop and the other interrupting commands cancel the in-flight lookup job, so a hung extraction stops costing time.

It touches `startAt`, `moveTo`, `resume`, `changeSound`, `remove`, `removeIds`, `endedLocked` and `startPendingLocked`, and the
state the loop writes while it runs (`destination`, `queue.currentIndex`, `problem`) has to move to the apply step. That is a
restructure of the deck's central method, not a small change, so it wants its own plan and its own tests: a lookup that hangs
while Pause is asked (Pause returns at once and nothing plays), a Next during a lookup (the earlier lookup's result is dropped), a
lookup that returns after a Stop (nothing starts).

## Evidence

A one-off test on 4 Dec 2026 (not committed: it asserted the bug): a deck whose stream lookup for the second item never returns,
the first item ending, then `control(PAUSE)` with a 500 ms timeout. Result: the PAUSE did not answer within 500 ms
(`answered = false`), so the claim holds: a control waits behind a stream lookup that is still running.
