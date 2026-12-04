---
title: An unreadable saved file is kept aside and never overwritten, saves are atomic, and a throwing player callback cannot take the Pi server down
kind: adr
status: accepted
updated: 2026-12-04
---

# 213. An unreadable saved file is kept aside and never overwritten, saves are atomic, and a throwing player callback cannot take the Pi server down

- Status: Accepted
- Date: 2026-12-04
- Amends: [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (what a target deck does when
  its saved queue or a start fails), [ADR 168](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md)
  (the Pi's download list)

## Context

A read-only review of the Pi server and its stores (4 Dec 2026) found four faults that each lose something quietly,
and the orchestrator confirmed the first two in the code:

- `JsonDownloadStore.load` read an unreadable `downloads.json` as an empty list, logged "starting empty", and the first
  new job then wrote `[]` over the old file. On the Pi that file holds every home download job (33 on 4 Dec).
  `DeckStore.restore` had the same shape for a target's saved queue.
- `TargetDeck.endedLocked` ended with a bare `startAt(next)`, while `startPendingLocked` wrapped the same call in a
  catch-and-warn. `TargetDecks` ran `scope.launch { deck.ended(...) }` in the plain `coroutineScope` of `serveAsk`, so
  one throw from a stream lookup cancelled that scope: downloads, targets and file serving all stopped. The look-ahead
  `scope.launch { sounds.urlFor(...) }` and `deck.lost` were in the same position.
- `FileTokenStore.save` rewrote the YouTube token file in place with `writeText`, so a crash mid-write left a file that
  cannot be parsed and the Pi lost its sign-in.
- Changing the sound on a target restarted the item from `positionMs ?: 0` while `state()` reports `placeMs` when the
  player cannot say where it is.

## Decision

- **One shared helper, `ReplaceFile.kt` in `:lib:common`.**
  - `File.writeTextReplacing(text, ownerOnly)` writes `<name>.next`, forces it to disk, then moves it over the target with
    an atomic move (a plain replacing move only where the file system has none), and removes the temp file when anything
    fails. `ownerOnly` creates the temp file `rw-------`, so a token file keeps its mode across a save. Every store that
    already used the helper gets the durability for nothing.
  - `File.keepAsideUnreadable(tag, why)` copies a file that could not be read to `<name>.unreadable-<UTC timestamp>`
    (never overwriting an earlier copy: a clash takes a `-1`, `-2` suffix) and logs it with `dewidebug`. A file whose bytes
    are already kept aside is not copied again, so a corrupt file opened on every restart leaves one copy.
- **The download list is read row by row** (`salvageRows`, `:core:data`). A row that cannot be decoded is dropped and
  logged with its index and the reason; the rest load. Whenever anything was dropped, or the whole file could not be read,
  the original is kept aside before the next write can replace it. A list that is not a JSON array is the whole-file case.
- `DeckStore.restore` keeps an unreadable saved queue aside the same way. It does not salvage entries one by one: a queue
  is one object and a half-restored queue (the wrong current index) is worse than an empty one with the original kept.
- `FileTokenStore.save` uses the helper with `ownerOnly`. Its read failure is logged by class name only: a
  serialization message quotes the input, which here is the token.
- **Player callbacks run in a guarded scope.** `TargetDecks` makes one child scope of the server's with its own
  `SupervisorJob` and a `CoroutineExceptionHandler` that logs `dewidebug … threw and was caught`. `onEnded`, `onLost`, the
  look-ahead and the decks' own sleep and early-lookup work run in it. Cancelling the server still cancels it.
- **One guarded start.** `TargetDeck.startGuarded` is the catch-and-warn that `startPendingLocked` had: on a throw it logs,
  sets the "couldn't play" problem and stops the deck playing; `CancellationException` is rethrown, never caught. The
  pending-start path and the item-ended path both use it.
- The position a deck restarts from, on a sound change, is the same `positionNow()` that `state()` reports.

## Amendment, 2026-12-04: while an item loads, the place is the one it was asked to start from

Report 20261204T204927 (finding 291, Pi 0.1.1036, a downloaded film on the LG TV over Chromecast). Playing at 118 s, Dewi
tapped Boost: `sound -> boost=OFF, current item restarts at 117997ms`, a new load `from=117997ms`. About ten seconds later,
with the TV still loading (`picture judge says WAITING ... positionMs=0`), he tapped Boost again: `current item restarts at
0ms`, a load `from=0ms`, and the film began again from the start.

The cause is in the line this ADR left in place: `positionNow()` was `player.positionMs ?: placeMs`, and a Chromecast that has
been sent a new load answers `0` (not `null`) until the new session runs, so "the player cannot say where it is" was never the
case; it said 0. Every reader of the player's position had the same blind spot, not only the sound change:

- `captureThePlace()` (pause, a lost connection, a stop, the 5-second `tick()` and so the saved place in `target-<id>.json`)
  overwrote the held place with 0, so a tick during a load lost the place for a restart of the Pi too;
- `reportProgress()` used `player.positionMs ?: 0`, so a pause or a tick during a load sent `at=0ms` to the YouTube history of
  an item the owner had queued;
- `state().positionMs` told the phone 0, and the phone's seek buttons work from what `state()` says (`RemoteQueue`,
  `TargetNowPlayingBar`: `positionMs + delta`), so a "forward 30 s" during a load seeked to 30 s;
- `ChromecastPlayer.stepPictureDown()` restarted the picture from `positionMs ?: startAtMs`, so a stalled load that stepped
  down was restarted from 0.

Decision:

- **One place decides, in the deck: `LoadingPlace` (`cli/.../targets/LoadingPlace.kt`).** `TargetDeck.startAt` calls
  `begin(startAtMs)` after every `player.play`, and every read of the player's position goes through
  `TargetDeck.playerPlace()` = `loadingPlace.place(player.positionMs, playing)`: `positionNow()` (so `state()`, a sound change and
  the saved place), `captureThePlace()`, `reportProgress()` and the sleep timer's view of the playing item. It works the same
  for every `TargetPlayer` (Chromecast, Kodi, DLNA, the Pi's mpv, a browser, Jellyfin); no player carries its own copy.
- **While it loads, the place is the asked-for one.** The receiver is believed again once it reports a position within 5 s
  before the asked-for one or later; a reading of 0 or unreadable never counts as having arrived unless the asked-for place is
  itself 0 (so a load at 3 s still holds 3 s against a 0). A paused deck holds the asked-for place for as long as it is
  paused. A deck that is playing believes the receiver again after 2 minutes, with a warning, so a receiver that ignores the
  start offset cannot freeze the place for ever. A seek while it loads becomes the new asked-for place. A stop, a lost
  connection, a link that is gone, a removed current item and a move to another item end the hold.
- **A reload the deck did not ask for is still a load.** `TargetPlayer.stepPictureDown(fromMs)` is given the deck's place (the
  one above), and the deck begins a load from it after a step-down.
- **Logs** (all `dewidebug`, `[targets]`): `loading from <ms>ms (<why>) [receiver says <ms>ms right now]`, once per load
  `position while loading: using the asked-for <ms>ms, the receiver says <ms>ms (not started) [waited=<ms>ms]`, and
  `no longer loading from <ms>ms (<why>) [asked-for place used N time(s) while it loaded]`, which counts the reads instead of
  logging each one; a warning when the 2-minute hold gives up; the Chromecast's step-down line names the deck's place next to
  the receiver's.
- The phone does not keep a place of its own for a target item (it shows `state().positionMs` and sends seeks), so nothing on
  the phone needed to change; the fix on the Pi is what stops it showing and seeking from 0.

Not done: a receiver that ignores the start offset and plays from 0 shows the asked-for place for up to 2 minutes of playing
before its own word is believed; recognising that from the position moving was left out because `CastReading.positionAt`
extrapolates with the clock whenever a reading says `playing`, so a moving position alone cannot tell a running receiver from
a stale reading (not checked against a real receiver). Not seen on the real LG: the unit tests use a player double that
answers 0 until it starts, which is what the report's log shows the Chromecast doing.

## Consequences

- A corrupt or incompatible download list costs one row, or at worst a kept-aside copy to read by hand, instead of every
  download. The Pi's list can be recovered from `downloads.json.unreadable-*` next to it; nothing deletes those copies.
- A throwing stream lookup at the end of a TV item shows "couldn't play" on that target and leaves the server running.
- The Pi's token file is replaced whole or not at all, and keeps `rw-------`.
- Disk use: one extra file per distinct unreadable content. They are small and only appear after a fault.
- Not done here: `HomeDownloads`' `decoders.json` write still uses `writeText` (another builder was editing that file);
  `startAt` still holds the deck lock across stream lookups, so Pause, Stop and Next wait behind a slow lookup. The
  second is described in `docs/todos/deck-lock-held-across-lookups.md`.
