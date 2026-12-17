---
title: A seek sent before a receiver can take it is held until it can, and a refused seek is not kept as the place
kind: adr
status: accepted
updated: 2026-12-17
---

# 247. A seek sent before a receiver can take it is held until it can, and a refused seek is not kept as the place

- Status: Accepted
- Date: 2026-12-17 (the number is the working number after 246; the orchestrator renumbers if it clashes)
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
   A session counts only when the status carries a `media_session_id` and its `content_id` is the URL being loaded (the
   previous item's session must not take a seek meant for the new one). The held seek is applied once, when a media
   status shows that session, on its own thread (the status callback runs on pychromecast's socket thread, and a seek
   waits for a reply). A newer seek replaces a held one; a new load or a stop clears it. Each step is a `note`:
   `held`, `replaces the held seek`, `applied`, `cleared: <why>`. **A backstop:** a seek held for 15 s while the
   receiver has a media session for a different address is sent anyway, with a note naming both addresses (`sent anyway
   after Ns`). The deck has relied on the receiver reporting the loaded address since 1 Dec 2026, so this should never
   fire; if it does, a silently held seek would otherwise leave every seek unanswered.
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
   newer place alone and says so.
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

## Tests

Seen red against the old code (by reasoning; the builder ran no tests):

- `server/totum-cli/chromecast_helper_test.py` `HeldSeekTest` (9): the old helper sent the seek straight to
  `media.seek`, which with no session raised (`[]` seeks recorded, no `held` note); the ninth pins the 15 s backstop
  (not sent at 14.9 s, sent once at 15.1 s, the note names both addresses). Every test that calls the status listener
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
  so the receiver's first read of 0 had already ended the hold and the older-seek test failed for that reason.
- `:cli` `CastWireTest` (+1): `seekRefused` parsed to null before.
