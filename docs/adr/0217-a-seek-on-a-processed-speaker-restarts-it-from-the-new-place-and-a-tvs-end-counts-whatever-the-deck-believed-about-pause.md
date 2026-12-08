---
title: A seek on a processed speaker restarts it from the new place, and a TV's end counts whatever the deck believed about pause
kind: adr
status: accepted
updated: 2026-12-08
---

# 217. A seek on a processed speaker restarts it from the new place, and a TV's end counts whatever the deck believed about pause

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
- **A player's end counts when the deck still holds a loaded item, whatever its `playing` flag says**
  (`TargetDeck.endIsStale`, `holdsItem()`: `queue.current != null && destination != null`, the same test `resume()` uses). The
  end of a deck that believed itself paused but still holds the item is logged and counted as finished (the item is marked
  played and the deck moves on); an end with nothing loaded (`finish()` and `lostLocked()` clear `destination`; a restart
  restores the queue with `destination` null) is still ignored as stale. Every target kind reaches this one function through
  `TargetDecks`' `onEnded`.
- **Logs**: `dewidebug <id>: the player ended <item> (failed=...) while the deck believed it paused, so it was resumed on the
  device itself; counting it as finished [playing=false linked=true held place=Nms]`, and `an end with nothing loaded on the
  target, ignored as stale (failed=...) [playing=false item=... linked=...]`.

## Consequences

- A seek on a soundbar with Skip silences or Boost on costs a restart (a second or two of ffmpeg start-up, and a short gap in
  the sound), as a sound change already does. A seek in an unprocessed file is still done in place.
- The deck's `playing` flag is still the phone's idea of pause; a TV resumed from its own remote is not mirrored back into it
  (todo: sync the flag from the player's reading). The end is now correct regardless.
- Not seen on the real LG bar or a real TV: the fix is proved against a fake mpv socket and a fake player (`MpvPlayerSeekTest`,
  `TargetDeckEndWhilePausedTest`, the seek log in `CastControlTest`). The Pi's own log lines for report 08c7d3e9 were not in the
  evidence (only the phone's), so the real mpv reply to `seek` on a stdin stream is unknown, which is why the piped case
  restarts without relying on it.
