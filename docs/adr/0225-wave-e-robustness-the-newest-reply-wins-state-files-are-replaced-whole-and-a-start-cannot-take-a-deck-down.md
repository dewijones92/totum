---
title: Wave E robustness pack: the newest reply wins, state files are replaced whole, a deck's lock is not held across a lookup, a start that throws is a visible problem, and the crash-log server's tests run in CI
kind: adr
status: accepted
updated: 2026-12-08
---

# 225. Wave E robustness pack

- Status: Accepted (JVM-proved; none of it seen on a real TV or the real Pi)
- Date: 2026-12-08
- Amends: [ADR 213](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)
  (its two "Not done" items, `decoders.json` and the deck lock held across stream lookups, are done here, and
  `startGuarded` now covers every start)

## Context

A scout's list of robustness faults in the phone's targets code and the Pi server (8 Dec 2026), each checked against the
code before it was taken up. Six items; each has its section below.

## 1. The newest request wins, in the phone's list of targets

`TargetsRepository.refresh` set the list on every `Ok` with no check, so a slow `GET /targets` that was sent first and
answered last overwrote a newer reading. The same hole sat between a poll and a command: a poll sent before a Pause, answered
after the Pause's own answer, put the old "playing" back for up to two seconds.

- **`RequestOrder` (`app/.../targets/RequestOrder.kt`) numbers every request when it is sent** (`issue()`), a poll, a queue
  request and a control alike, and admits a reply only if no reply to a newer request has been applied first. Two rules:
  a whole-list read is dropped when a newer whole-list read has already been applied (a dropped failed read counts as no
  failure and a dropped good read as no success, so a stale failure cannot raise "home devices unreachable"), and
  a target's state is kept as it is when a reply to a newer request for that target has already been applied (a poll keeps
  the newer command answer for that target and takes the rest; a command answer older than an applied one is not shown).
- The caller still gets its own answer back (a queue request's `HomeAnswer` is the Pi's reply, used by `settle`); only what
  the list shows is guarded.
- Sequence is the order requests were SENT from this phone, not the order the Pi handled them, so a reply that is dropped for
  being older is replaced by the next poll two seconds later at the latest.
- Logs, `dewidebug`, `[targets]`: `read #N (why) answered after a newer read had already been applied, so it is dropped`,
  `read #N (why): keeping <id> as it is ...` and `<id>: an answer to request #N arrived after a newer one for it ...`, each
  with the played/starting/at values of both sides.
- `PhoneFileSharing.prepared` moved the phone-file preparation out of `TargetsRepository` into `PhoneFileSharing.kt`, because
  the class was at detekt's `LargeClass` limit; behaviour is unchanged.

## 2. State files on the Pi are replaced whole

`HomeDownloads` wrote `decoders.json` with `File.writeText` and `YouTubeOwnership` wrote `youtube-owner.json` the same way, so
a crash mid-write left a half file. Both now use `writeTextReplacing` (`:lib:common`, ADR 213). The owner record uses
`durable = true`, because a missing or unreadable owner file lets another phone claim the Pi's YouTube sign-in. Every other
`writeText` under `cli/src/main` was read and left: `AskServer` (`--out` for a one-off report), `AskStateCheck` (a developer
tool's output), `SubtitleSidecars` (a derived sidecar that is rebuilt), `WebOsPairing` (a short-lived marker) and
`OwnerOnlyFile` (already a staged file moved over the target, `rw-------`); `UsageLog` and `PlayJournalKeeper` append.

## 3. A deck's lock is not held across a stream look-up

`TargetDeck.startAt` awaited `sounds.streamFor` inside `reachingFirst`'s lock, so a slow extraction (and each unplayable item in
a pass-over run) held every other control on that deck: Pause, Stop and Jump hung for as long as the look-up took. The
4 Dec test of that claim is in `docs/todos/deck-lock-held-across-lookups.md`.

- **The lock is released around the look-up only** (`lookUpWithTheDeckUnlocked`), and taken again (non-cancellably) before
  anything is written. A generation counter (`startGeneration`) is bumped by every start of a look-up and by
  `supersedeStart`, which Pause, Stop and every `finish`, a lost link, a link found gone, a move (Next, Previous, Jump)
  and an accepted run that starts call. A look-up that comes back under an older generation is dropped (`the look-up of <id>
  came back after Nms but was superseded meanwhile ... dropped, nothing is played from it`), whether it found a stream or threw,
  so a stale failure cannot put a problem on a deck that has moved on. `resolving` names the look-up in flight.
- **Newest wins, as before.** A Jump during a look-up starts its own look-up and the earlier one is dropped; a Pause during
  one stops the player, puts the place on the item that was about to start (so Play starts it from 0) and hands the link
  back, because the next item never loaded and the old one is dead; a Stop leaves nothing playing.
- **Controls that do not change what plays do not supersede it.** Repeat, captions, seek, volume and sleep arming are answered
  at once and the start goes on. A sound change during a look-up only records the sound (the item about to start takes it: it
  is read after the look-up) instead of restarting the old, ended item. Removing the item being looked up carries on with
  whatever now sits in its place; an item that moved is found again by id.
- **Things that read a deck mid-look-up leave it alone.** An end event while a look-up runs is the old item's again and is
  ignored (it would otherwise advance a second time); the 30 s progress tick, the stall watch and a move's progress report skip
  while `resolving` is set, so the dead item's position is not reported as progress or judged a stall.
- Cost of the design: a look-up that never returns keeps its coroutine until the caller gives up, and `resolving` stays set
  until it is superseded; Pause, Stop, Jump and a new run all clear it. Cancelling a hung extraction is not done.
- Tests: `TargetDeckLookupLockTest` (6), each answering within 2 s while a look-up is held, seen red at the "did not answer
  within 2000ms: it is waiting behind the look-up" assertion before the change.

## 4. Every start goes through `startGuarded`

ADR 213 guarded the pending-start and item-ended paths only. A Next, a Play from the saved place, a sound change, and the
removal of the playing item (by index or by id) called `startAt` directly, so a throw from a stream lookup left the control
failing with a 500 and the deck half moved (place forgotten, `playing` still true). All five now call `startGuarded`
(`TargetDeckGuardedStartTest`, one test per path, seen red at "the control threw out of the deck").

`startGuarded`'s catch now also stops the player and clears the loading hold, because a start that threw before
`player.play` leaves the device playing the item the deck is about to call stopped (the same as the pass-over loop, which
stops the player when every later item is unplayable). The warning names the item, whether it was playing and the queue
position, and the problem shown is `COULD_NOT_PLAY` naming the item whose start failed.
