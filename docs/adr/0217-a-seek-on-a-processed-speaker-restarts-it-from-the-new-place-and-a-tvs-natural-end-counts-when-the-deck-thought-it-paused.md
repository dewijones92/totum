---
title: A seek on a processed speaker restarts it from the new place, and a TV's natural end counts when the deck thought it paused
kind: adr
status: accepted
updated: 2026-12-08
---

# 217. A seek on a processed speaker restarts it from the new place, and a TV's natural end counts when the deck thought it paused

- Status: Accepted
- Date: 2026-12-08

## Context

Two phone reports from 2026-12-07 (findings 297, 298 and 305).

**Seek on the LG soundbar was ignored (297, 298).** The bar plays through the Pi's mpv over Bluetooth. With Skip silences or
Boost on (`SoundSettings.changesSound`), the Pi decodes with ffmpeg to raw 48 kHz stereo and pipes it into mpv's stdin, so mpv
is reading a pipe it cannot seek in. The seek control was answered, `MpvPlayer.seek` sent `seek <s> absolute` over mpv's IPC,
mpv did nothing, and the reply was never read, so nothing was logged and the place on the phone did not move. A sibling shape:
on a plain (unprocessed) play `--start` makes mpv's `time-pos` already include the start, and `positionMs()` added the start
again.

**A TV finished an item that was never marked played (305).** The phone paused, the TV remote resumed the film, and the film
ran to its end. `TargetDeck.endedLocked` returned at once when its own `playing` flag was false ("an end with nothing playing,
ignored"), so the end of a film the deck still held was dropped as stale: not counted as finished, not advanced.

## Decision

- **A seek on a speaker restarts the play through the shared restart path** (`MpvPlayer.seek` calls the one `launch(request,
  startPaused)` that `changeSound` and `ChromecastPlayer.stepPictureDown` already use, with `request.copy(startAtMs = ...)`).
  It does this when the input is a pipe (always for a processed item), when mpv says the file is not `seekable`, when mpv's
  reply to `seek` is a refusal, and when mpv does not answer. A play that was paused restarts paused (`--pause`). No second
  copy of the restart exists.
- **mpv's IPC reply is read** (`MpvIpc`, one small client: `exchange`, `property`, `set`). The reply is
  `{"data":...,"request_id":0,"error":"success"|<reason>}`; any other `error` is logged with the property, the value and the
  reason (`dewidebug <id>: mpv did not take <name>=<value> [...]`), for `seek`, `pause` and `volume`. A seek logs which way it
  went: `mpv took the seek to Nms [piped=false paused=...]`, or `seek to Nms is not something mpv can do in place (<reason>),
  so ...` followed by the restart.
- **The reported place follows the seek.** After a restart the pipeline's start offset is the new place (`offsetMs = startAtMs`
  for a piped play, 0 for an unprocessed one, since mpv's own `time-pos` already includes `--start`), so `positionMs()` no
  longer double-counts the start.
- **The Chromecast helper's seek logs what it did**: `PyCastControl.seek` logs `sent=` and warns when no helper is running so
  the device was never asked. Kodi, Jellyfin, DLNA and AirPlay already logged their refusals.
- **A player's natural end counts when the deck still holds a loaded item, even if the deck believed it paused**
  (`TargetDeck.endIsIgnored`, `holdsItem()`: `queue.current != null && destination != null`, the same test `resume()` uses).
  A deck that believed itself paused treats an end as the item finishing only when it is **not failed and the player's last
  place was nearly at the item's length**: the last non-zero place the player reported (else the held place) against
  `player.durationMs`, or the item's own length, by `isNearlyFinished` in `:core:domain` (the threshold the app already uses
  for "finished": within the lesser of 15 s and 10% of the length). Then the item is marked played and the deck moves on.
  Anything else on a paused deck is not an end: a player that dies (mpv's sink lost or crash, `failed=true`), a clean end
  mid-item (a Chromecast or DLNA renderer that drops to idle after a long pause), a live item or an unknown length. The deck
  stays paused with the item held, nothing is reported finished and nothing is started, and a failed end sets the "couldn't
  play" problem (`couldNotPlay()`, shared with `endedLocked`). An end with nothing loaded (`finish()` and `lostLocked()`
  clear `destination`; a restart restores the queue with `destination` null) is still ignored as stale. Every target kind
  reaches this one function through `TargetDecks`' `onEnded`.
- **Logs**: `dewidebug <id>: the player ended <item> at its end while the deck believed it paused, so it was resumed on the
  device itself; counting it as finished [playing=false linked=true failed=false lastPlace=Nms length=Nms nearlyFinished=true
  heldPlace=Nms]`; `... but it was not at the end of the item or it failed, so it is not finished and nothing advances; the
  deck stays paused with the item held [same inputs]` (a warning); and `an end with nothing loaded on the target, ignored as
  stale (failed=...) [playing=false item=... linked=...]`.

## Amendment, 2026-12-08 (orchestrator review of the first commit)

The first version counted every end on a paused deck as finished. That was too wide: a paused mpv that dies, or a paused
Chromecast or DLNA renderer that drops to idle after a long pause, would have started the next item on a device the user had
paused. The bullet above is the narrowed rule: finished only when not failed and the last place was nearly at the length;
otherwise the deck stays paused and held. The limit it accepts: a receiver that reads 0 and has no earlier place from the
player leaves the held place as the only evidence, and a held place from before the phone paused is mid-item, so such a film
that really ended is held rather than advanced (the safe side; the user presses play or next).

## Consequences

- A seek on a soundbar with Skip silences or Boost on costs a restart (a second or two of ffmpeg start-up, and a short gap in
  the sound), as a sound change already does. A seek in an unprocessed file is still done in place.
- The deck's `playing` flag is still the phone's idea of pause; a TV resumed from its own remote is not mirrored back into it
  (todo: sync the flag from the player's reading). The end is now correct regardless.
- Not seen on the real LG bar or a real TV: the fix is proved against a fake mpv socket and a fake player (`MpvPlayerSeekTest`,
  `TargetDeckEndWhilePausedTest`, the seek log in `CastControlTest`). The Pi's own log lines for report 08c7d3e9 were not in the
  evidence (only the phone's), so the real mpv reply to `seek` on a stdin stream is unknown, which is why the piped case
  restarts without relying on it.
