---
title: A seek sent before a receiver can take it is held until it can, and a refused seek is not kept as the place
kind: adr
status: accepted
updated: 2026-12-17
---

# 247. A seek sent before a receiver can take it is held until it can, and a refused seek is not kept as the place

- Status: Accepted
- Date: 2026-12-17
- Extends: [ADR 213](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)
  (its 2026-12-04 amendment: while an item loads the place is the asked-for one, and a seek during the load replaces it),
  [ADR 174](0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md) (DLNA and AirPlay are controls behind
  the one cast player; a start place is sought once the renderer plays), [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)
  (the Chromecast helper is the Pi's cast transport), [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md)
  (targets and their decks)
- Source: phone report 20261213T161809 (v0.1.1079)

## Context

A film was sent to the Chromecast and the phone sought to 17:00 while the receiver was still loading. The helper's log
had pychromecast's `SEEK command requested but no session is active.`, then `Failed to execute seek 1020.285.`. The seek
was dropped: pychromecast 14 sends a media command only when the media status carries a `media_session_id`, and the
receiver has none until the load has been taken. The deck had already set its place to 1 020 285 ms and, because the
load was holding the asked-for place (ADR 213 amendment), kept reporting it while the TV played from 0 for about 45 s.
The phone showed 17:00; the TV showed the start.

The same shape exists on the other cast controls:

- **AirPlay** (`airplay_helper.py`): a seek before pyatv's playback connection exists (legacy route) did nothing at all,
  and on the video v2 route a seek before the item's uuid arrived was noted (`seek skipped`) and dropped.
- **DLNA, Kodi and a Jellyfin client** (`RendererWatch`): a seek was sent at once; a renderer still loading may ignore
  or refuse it, and the load's own start-place seek, applied at the first playing poll, then overrode the user's seek.

## Decision

1. **The Chromecast helper holds a seek that arrives before a media session** (`HeldSeek` in `chromecast_helper.py`).
   A session counts only when the status carries a `media_session_id` that differs from the one the status carried when
   the load was sent, and its `content_id` is the URL being loaded (the previous item's session must not take a seek
   meant for the new one). The session id is the check that matters for a reload of the same address: pychromecast's
   `MediaStatus.update` keeps `media_session_id` and `content_id` across a stop (an empty `status: []` changes neither),
   so loading U, stopping and loading U again leaves the old session id and the same address in the status, and a seek
   during the second load went to the old session, where the receiver drops it without a word. That reaches every raw
   address reused verbatim (an item played as it comes or given as it is, muxed streams, stills). The load notes the
   stale id (`loading <url>: a seek waits for a media session other than <id>`). The held seek is applied once, when a
   media status shows a new session, on its own thread (the status callback runs on pychromecast's socket thread, and a
   seek waits for a reply). A newer seek replaces a held one; a new load or a stop clears it. **Order:** a seek that goes
   straight to the receiver drops a held one (`held seek to <ms>ms dropped`), and every send checks, under one sending
   lock, that no newer seek, load or stop came after it was taken (`seek to <ms>ms not sent (...): a newer seek, load or
   stop came after it`), so a held seek a status thread has already taken can never land after a newer one. Each step
   is a `note`: `held`, `replaces the held seek`, `applied`, `cleared: <why>`. **A backstop:** a seek held for 15 s
   while the receiver has a media session that is still the stale one, or is for another address, is sent anyway, with
   a note saying which (`sent anyway after Ns: the receiver has only media session <id>, the stale one from before this
   load of <url>`, or `... media session <id> for <address>, not the address loaded (<url>)`). Neither should last 15 s
   (a receiver takes a load in a second or two, and the deck has relied on the receiver reporting the loaded address
   since 1 Dec 2026); if one does, a silently held seek would otherwise leave every seek unanswered. Once the backstop
   has fired against the stale session, that session is trusted for the rest of the load (`media session <id> is
   trusted for <url> from now on`), so a receiver that keeps its id across a load costs one 15 s wait per load, not one
   per seek; the next load records the stale id again.
2. **The load's `current_time` stays the deck's start place.** A held seek is one sent after the load, and a new load
   clears it, so it can never ride on that load.
3. **A seek the receiver refuses is a `seekRefused` event**, with the place and the reason, instead of a generic
   `error`. The cli parses it (`CastEvent.SeekRefused`), and `CastControl.onSeekRefused` carries it through
   `FirstReachableControl` and `ChromecastPlayer` (which maps the TV's place back to the source's for the seek it sent)
   to `TargetDecks`, which calls `TargetDeck.seekRefused`.
4. **The deck does not keep a refused seek as its place.** `TargetDeck.seekRefused` lets go of the loading place,
   forgets the player's last reading and takes the receiver's own reading as the place, logging both
   (`the receiver did not take the seek to <ms>ms (<why>); the place follows what the receiver reports again
   [heldPlace=… receiverSays=… wasLoading=…]`). A refusal of an older seek (the deck has sought again since) leaves the
   newer place alone and says so. The last seek asked is forgotten on every load, stop, queue sent that starts a new
   run, and forgotten place (a move to another item, the current item removed), and when a start throws, the link is
   gone or the connection is lost, so a refusal that arrives late for the same place cannot move a place that a later
   load set (`the seek to <ms>ms is no longer the last one asked (<why>)`). A queue that only adds (Add, Play next, with
   something loaded) does not forget it: nothing is loaded, the seek asked is still the one in flight, and its refusal
   must still move the place. The first version forgot it on every queue sent, which brought the original bug back
   for a seek during a load followed by an Add.
5. **AirPlay holds the same way.** `PyatvDevice.scrub` says whether it sent the seek; `Player` holds one it could not
   send, applies it at the first poll that shows the receiver playing or paused, replaces it with a newer one and clears
   it on a new load or a stop. A held seek that then throws is a `seekRefused` event.
6. **`RendererWatch` holds a seek until the renderer has played** since the load (`RendererWatch.seek`, used by
   `DlnaControl`, `KodiControl` and `JellyfinClientTarget`). The held seek replaces the load's start place, so the
   user's seek wins, and is applied at the first playing or paused poll; a pending start of 0 is now "no seek" (null)
   rather than a 0 that meant the same.

## Deploy order

All of it is inside the Pi image: `chromecast_helper.py`, `airplay_helper.py` and the cli ship together, so the new
`seekRefused` event never meets an older reader. The phone's wire is unchanged.

## Consequences

- A seek during a TV load lands once the receiver can take it, on Chromecast, AirPlay, DLNA, Kodi and a Jellyfin client.
- If a seek is still refused, the phone's place follows the TV within one poll instead of showing a place the TV is not at.
- A report can say which happened: `held`, `applied`, `cleared`, `seekRefused` and the deck's `did not take the seek`
  line each name the place.
- The Chromecast helper's command thread can wait for a held seek already being sent before it sends a newer one (the
  sending lock); pychromecast bounds each seek's wait for a reply, so the longest this delays a command is one seek's
  timeout.

### Gaps this leaves

- **DLNA, Kodi and a Jellyfin client hold a seek but never report `seekRefused`.** Their controls do not set
  `onSeekRefused`, so a seek the renderer refuses after the hold still leaves the deck's place where the seek put it
  until the loading hold ends (the receiver reaches it or 2 minutes of playing pass).
- **A renderer that never reports PLAYING or PAUSED never gets a held seek.** `RendererWatch` applies it at the first
  playing or paused poll; one that stays `TRANSITIONING` or reports a state it maps to `OTHER` keeps it held until the
  next load replaces it, and the seek is never sent.
- **The phone's own AirPlay cast-out still drops a seek sent before it has loaded.** `AirPlayControl.seek`
  (`core/cast`, used by the phone's `NearbyCastSession`) returns at once when not loaded and skips a v2 seek with no
  item uuid; this ADR covers the Pi's `airplay_helper.py` only.
- **The hold is written three times**: in Python for the Chromecast helper, in Python for the AirPlay helper, and in
  Kotlin in `RendererWatch`. They run in different processes and languages (two Python helpers the cli starts per
  device, and the cli's own JVM), and they answer "can the receiver take it?" differently: a Chromecast media session
  id behind a lock between pychromecast's socket thread and the command thread, pyatv's `scrub` result on one asyncio
  loop, and a renderer's polled transport state. A shared Python module for the two helpers was weighed and left out:
  what they share is a held position and three log lines, and a third file would join each helper in the Pi image's
  `COPY` list and its import path, which only a Docker build proves.

## Tests

Seen red against the old code (by reasoning; the builder ran no tests):

- `server/totum-cli/chromecast_helper_test.py` `HeldSeekTest` (16; the last two added after the second review: once
  the backstop has fired against the stale session, the next seek on that load goes straight through with one
  `sent anyway` note in all, and a new load waits for a new session again): the old helper sent the seek straight to
  `media.seek`, which with no session raised (`[]` seeks recorded, no `held` note); the ninth pins the 15 s backstop
  (not sent at 14.9 s, sent once at 15.1 s, the note names both addresses). Added after the local review: a reload of
  the same address whose status still carries the old session id holds the seek until a new id arrives, and a seek
  after the new id goes straight through (the first version sent it to the old session at once); the backstop against
  the stale session says it was the stale one; a seek sent straight away drops a held one, so a later status sends
  nothing more (the first version sent the older seek after the newer); and a held seek a status had already taken,
  run after a newer seek went out, is not sent (deterministic: the test holds the status thread's work and runs it
  after the newer seek; the sending lock's other half, an older seek already inside `media.seek`, is not tested). Every test that calls the status listener
  gets its own `TRACKS` and `SEEKS` (`fresh_listener_state`): the first version's listener test left `TRACKS.last` set,
  so the next `StatusPositionTest` printed a `tracks` line as well and failed with "Extra data".
- `server/totum-cli/airplay_helper_test.py` `SeekBeforeReadyTest` (3): the old `Player` scrubbed once while not ready
  and never again.
- `:core:cast` `DlnaControlTest` (+2): the old seek went to the renderer while it was `TRANSITIONING`, and the start
  place's seek overrode it at the first playing poll (`0:02:05`, not `0:17:00`).
- `:cli` `TargetDeckLoadingPlaceTest` (+2): there was no `seekRefused`; the deck kept 1 020 285 ms. Each test runs
  the same sequence without the refusal as a control (the refused seek: the hold keeps 1 020 285 ms without it, 15 779
  ms with it; the older seek's refusal: the same answer either way). The receiver is unreadable from the start of the
  load, as a Chromecast with no media session is; a first version made it unreadable only after the load had begun,
  so the receiver's first read of 0 had already ended the hold and the older-seek test failed for that reason. A third
  (added after the local review): a refusal that arrives after the same item was loaded again from 300 000 ms leaves
  that place (the first version still matched the old seek and let the receiver's 15 779 ms stand), against a control
  without the reload where the refusal does move the place. A fourth (added after the second review): a seek during
  the load, then an Add at the end or a Play next, then the refusal: the refusal still moves the place to the
  receiver's 15 779 ms, against a control with nothing added (the version that forgot on every queue sent left
  1 020 285 ms). The forgotten-place call has no test of its own: every path through it then loads or stops, and both
  already forget, so it guards a future path rather than changing today's behaviour. A stop is not tested on its own: after a stop the deck
  reads the receiver directly, so the place it shows is the same either way.
- `:cli` `CastWireTest` (+1): `seekRefused` parsed to null before.

## Update 2026-12-24: the deck seeks by itself

A skip of a SponsorBlock segment goes through the deck's own seek, so a refused one is handled as here. After any seek the deck
does not judge segments from the old place for up to 15 s; see [ADR 259](0259-one-decider-skips-sponsorblock-segments-with-two-callers-the-phones-player-and-the-pis-deck.md).
