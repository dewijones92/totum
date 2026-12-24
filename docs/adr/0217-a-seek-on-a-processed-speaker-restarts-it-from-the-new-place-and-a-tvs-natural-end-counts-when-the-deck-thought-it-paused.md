---
title: A seek on a processed speaker restarts it from the new place, and a TV's natural end counts when the deck thought it paused
kind: adr
status: accepted
updated: 2026-12-24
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
  reply to `seek` is a refusal, and when mpv does not answer and its place, re-read, is not near the target (see the
  amendment on a slow answer below). A play that was paused restarts paused (`--pause`). No second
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
  place was nearly at the item's length**: the player's place now, else the last non-zero place it reported for this item (the
  second amendment below), else the held place, against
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

**Second amendment, 2026-12-08 (report 20261207T202135-08c7d3e9 replayed): the player's last place is remembered.** The
narrowed rule still missed finding 305 itself. After the PAUSE at 19:58 (held place 415 000 ms) the TV was resumed by its
remote and the deck's published place climbed (403 813, 406 268, 408 793 ... of a 1 710 000 ms film); at the end at 20:20 the
receiver read 0, the rule fell back to the held place 415 000 ms, found it nowhere near the length, and held the item. The
deck now remembers the last non-zero place the PLAYER reported on every read it already does (`playerPlace()`, which `state()`,
the pause and the 5 s watch all go through; `notePlayerRead`), for the current item only, and `endIsIgnored` uses the
player's place now, else that remembered place, else the held place. The memory is forgotten on a seek, a load
(`startAt`) and `forgetPlace()` (next, previous, jump), is not written while a load is still holding the asked-for place
(`LoadingPlace`, when a receiver still reads the previous item), and is keyed by item id. A paused deck whose player place
rises by 1 s or more between reads says so once per pause (`the player's place went A -> B while the deck believes it paused,
so the device is playing on its own`). **Not done:** letting the deck's `playing` flag follow the device. `playerPlace()` runs
from `state()` outside the deck's lock and the 5 s watch does not run while paused, so flipping `playing` there is a race and
a larger change; the end is correct without it. `TargetDeckEndWhilePausedTest` replays the 305 sequence (pause at 415 s,
readings climbing to 1 705 000 ms, then 0 and a clean end).

The first version counted every end on a paused deck as finished. That was too wide: a paused mpv that dies, or a paused
Chromecast or DLNA renderer that drops to idle after a long pause, would have started the next item on a device the user had
paused. The bullet above is the narrowed rule: finished only when not failed and the last place was nearly at the length;
otherwise the deck stays paused and held. The limit it accepted, that a receiver reading 0 at the end left only the held
(pause-time) place as evidence, was the reason finding 305 was still open; the second amendment closes it. Where the
deck has no earlier reading of the player at all, the film is still held rather than advanced (the safe side; the user
presses play or next).

## Amendment, 2026-12-08 (batch-end review): a slow answer is not a refusal

The first version treated "mpv gave no reply within 500 ms" as a refusal and started the item again. On a loaded Pi a seek can
succeed and still answer late, so that restarted an item that had already moved, with an audible gap. A timeout is now unknown:
`MpvPlayer.unansweredSeek` re-reads `time-pos` (up to 3 tries, 300 ms apart) and the seek is left alone as soon as the place is
within 3 s of the target (`SEEK_NEAR_MS`; unprocessed plays only, since a piped play always restarts). Only a place that never
comes near, or no answer to the re-read either (a wedged or dead mpv), restarts the item. Each try logs
`mpv gave no answer to the seek to Nms in time, which is not a refusal; re-read its place [try=i/3 place=Nms near=bool
paused=bool]`; a real refusal (`mpv answered "<reason>"`) still restarts at once, unchanged. The re-read can only reassure while
the seek has landed: a seek that takes longer than about 2.5 s in total still restarts. `MpvPlayerSeekTest` has a slow fake
mpv socket (answers the seek after 700 ms, past the 500 ms window): a late success is not restarted, a late seek whose place
never moves is, and an mpv that answers nothing is.

## Consequences

- A seek on a soundbar with Skip silences or Boost on costs a restart (a second or two of ffmpeg start-up, and a short gap in
  the sound), as a sound change already does. A seek in an unprocessed file is still done in place.
- The deck's `playing` flag is still the phone's idea of pause; a TV resumed from its own remote is not mirrored back into it
  (todo: sync the flag from the player's reading). The end is now correct regardless.
- Not seen on the real LG bar or a real TV: the fix is proved against a fake mpv socket and a fake player (`MpvPlayerSeekTest`,
  `TargetDeckEndWhilePausedTest`, the seek log in `CastControlTest`). The Pi's own log lines for report 08c7d3e9 were not in the
  evidence (only the phone's), so the real mpv reply to `seek` on a stdin stream is unknown, which is why the piped case
  restarts without relying on it.

## Amendment 2026-12-24: the deck follows a pause or a resume made on the device itself

The gap named above ("the deck's `playing` flag is still the phone's idea of pause") reached Dewi: a TV paused with its own remote
went on showing as playing in the app for about a minute, then as stalled.

- **A device now says one of three things**: playing, paused, or neither (`CastReading.playsNow`, `TargetPlayer.playsNow`).
  Before, "not playing" covered a pause and buffering alike, so it could not be used.
- **`PauseMirror` (`:core:cast`) is the one rule**, used by the Pi's deck and by the phone's own nearby cast. It follows the device
  both ways, except in the 4 s after Totum asked for something (the answer may be from before), and a pause counts only once the
  device has played since the load, because some read "paused" while they get ready.
- **The deck hears it twice**: at once by `onPlaysNow` (shaped like `onSeekRefused`), and by the 5 s watch, which catches a message
  that was missed or came too early. Nothing is followed while an item is starting, being looked up, waiting or loading.
- **A pause on the device is treated as a pause from the phone**: the place is kept and reported, nothing is called stalled, and
  nothing is sent back to the device. The sleep timer needs no change: it runs on and ends the same way as after a phone pause.
- **An end while paused** still goes through `endIsIgnored`. After a resume on the TV the deck now believes it is playing, so the
  end counts without the remembered place; that stays for devices that cannot say.

| Can say it is paused | Cannot |
|---|---|
| Chromecast, AirPlay, DLNA, Kodi, a Jellyfin app, a browser page | the Bluetooth and wired speakers: `mpv` runs on the Pi and nothing but Totum can pause it |

AirPlay tells a pause from an empty buffer by `playbackBufferEmpty` and `readyToPlay`. Kodi reports speed 0 for a pause only.
**Not verified** on the real TV. Tests: `PauseMirrorTest`, `TargetDeckFollowsTheDeviceTest`, `CastControlTest` (PAUSED and BUFFERING
differ), `CastControlPlayerTest`, `airplay_helper_test.py`.
