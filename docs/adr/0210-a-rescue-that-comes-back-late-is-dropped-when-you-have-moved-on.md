---
title: A rescue that comes back late is dropped when you have moved on
kind: adr
status: accepted
updated: 2026-12-26
---

# 210. A rescue that comes back late is dropped when you have moved on

- Status: Accepted
- Date: 2026-12-04

## Context

Reports 20261203T212039 and 20261203T212046 (`0.1.1026`, a train with very bad signal): *"it weirdly switched to the other
item just now ... without me asking"*.

Case 1. At 18:56 video B stalled at 3 s with nothing buffered. `StallWatchdog` rescued it twice (18:57:44 was the second)
and the re-extraction hung on the bad link. At 19:00:52 he went back to video A and watched it for 31 minutes. At 19:07:59
the hung rescue came back, replayed B, and A ended with `item-end A reason=replaced at=1889836ms`. Case 2 (19:31 to 19:35)
was the same shape: a torrent item's rescue, a return to video C at 19:32:57, and `advance torrent:… stall replay=true`
replacing C at 19:34:55.

The queue already refused a route that something newer had overtaken (`not playing B: something newer started while its
route was decided`), but that guard only covers the window between `becameCurrent` and the end of `decide`. A rescue spends
its slow time earlier, in `replayCurrent`'s `decide` and `refresh`, then calls `play(retry = true)`, which runs
`becameCurrent` afresh: it made the stale item current again, took a new `plays` number so that A's own route in flight
was dropped, and routed B. Nothing asked whether B was still the item the person wanted.

## Decision

- **A rescue is only ever for the item it was started for, and is dropped when a fresh start of a different item arrives.**
  Every rescue already passes through `RescueIntent.keeping` (replay, sound without the picture, SABR, from the disk,
  hand-over to the download). That is the one place the guard lives, so no caller can forget it.
  - `becameCurrent(fresh = true)` already calls `RescueIntent.freshPlay(id)` for every play-now, skip, queue tap, peek,
    cast adoption and mode switch. It now marks each running rescue of a different item as superseded and cancels its
    work, so a hung `refresh` or extraction stops at once instead of ten minutes later.
  - `play(retry = true)` asks `RescueIntent.stillWanted` before it touches `becameCurrent`: false when the rescue was
    superseded, or when the item being played is no longer the rescued one. This covers a rescue whose work could not be
    cancelled, and a hand-over whose `decide` ran before `keeping` began.
  - `replayCurrent(positionMs, expected, askedBy)` takes the item the caller is rescuing. The stall watchdog, the
    data-saver switch and the cast move pass the item they decided about, so a rescue decided for B is dropped before it
    starts if A is already current.
- **A dropped rescue answers `true`**, as `VideoPlaybackLauncher.play` already does for a superseded play: something IS
  playing, only not this. Answering `false` would make the caller treat B as unplayable and skip ahead.
- **Same item, fresh start: the rescue carries on.** Tapping the item that is being rescued is not moving on, and
  `APauseDuringARescueSurvivesItTest` pins that the rescue then keeps the person's later pause (the 2026-10-02 fix in
  `docs/todos/stall-rescue-overrides-a-pause.md`).
- **`playRelatedNext`, the one other late start after a network call, asks the same counter.** It captures
  `PlaybackQueue.plays` before fetching the related list and drops its `playNow` if a play began meanwhile.
- **Logged on every drop:** `dewidebug stall rescue for <B> dropped: <A> is playing now (asked at HH:mm:ss.SSS)`, where
  the first word is who asked (`stall`, `data-saver`, `cast-move`, `replay`) and the time is when the newer start began.
  `dewidebug related-after-queue for <X> dropped: …` for the related fallback.

### Late actions swept, and why each is safe

| Late action | Guarded by |
|---|---|
| Stall rescue, expired-stream replay, repeat-one, data-saver switch, cast move: `replayCurrent` | `keeping` plus the `play(retry)` check |
| Ladder rungs: sound without the picture, SABR, from the disk | `keeping` (cancelled on a fresh start); the launcher's own request counter drops a resolve that a newer play overtook |
| Hand-over of a finished download, immediate and at a break | `keeping`, and the `play(retry)` check that covers the `decide` before it |
| Auto-advance and next-in-queue (`step`) | every attempt is a fresh start; `route` drops an attempt something newer overtook and returns `true`, which ends the loop |
| A direct stream (a torrent's audio) fetching its sidecar subtitles, 1.5 s or 8 s after a timeout, before `playback.play` | `route`'s request token is now passed to `VideoPlaybackLauncher.playStream`, which drops the stream if a newer request arrived while the subtitles were fetched (`dewidebug dropping the stream of …`); found by the orchestrator's review, not by a report |
| Related video after the queue runs out | the `plays` counter, above |
| Gapless crossover | `adoptCrossover` already compares `armedAtPlay` with `plays` |
| `StreamRecovery` retry after a backoff or a wait for the network | its own `generation`, bumped by `freshStarts`, and now the guard in `replayCurrent` too |

## Consequences

- A rescue for B can no longer replace A. On Dewi's phone the cost of a stale rescue was a 31-minute listen cut off by a
  video he had left; now the same hang ends the moment he starts anything else.
- The watchdog's sampling loop is no longer held for ten minutes inside a hung `replay`: a cancelled rescue returns, so the
  next 5-second check can see whether A is stalling.
- A person who stops playback (which is not a fresh start) while a rescue is hung was not covered by this guard. It is
  since 26 December 2026, below.

## Stop always wins (amended 26 December 2026)

Found by reading, in no report. A stop from a headset, a watch or the lock screen is Media3's `stop`: the player goes idle and
keeps `playWhenReady`. To the hold of `RescueIntent` the item still wanted to play, so a rescue that came back after the stop
could start it again. In the app itself every way to stop is a pause, which the hold already kept.

- **A stop is a pause too.** `AStopIsAPauseToo` takes back the wish to play just before the phone's player carries out a stop
  asked through its session. The hold then does the rest: what the rescue brings starts paused, and play goes on from there.
  Stops for a TV or a speaker are left as they were.
- **Nothing starts in place of what was stopped.** When the ladder gives up on an item that was stopped or paused meanwhile,
  `StreamRecovery` no longer moves on to the next one. Before, a paused item whose stream failed for good was answered by the
  next item starting to play. On a TV or a speaker it moves on as before: a cast that failed can look paused.
- Logged: `dewidebug stop asked by … is kept as a pause too` and `dewidebug not moving on from the failed stream: it was
  stopped or paused meanwhile`.
