---
title: The PC screen is a page the phone serves, found through a Pi bookmark
kind: adr
status: accepted
updated: 2026-12-28
---

# 81. The PC screen is a page the phone serves, found through a Pi bookmark

- Status: Accepted
- Date: 2026-10-23

## Context

Dewi, 2026-10-23: *"we can cast our TV … I want to be able to … watch from my phone on my PC display"* (Edge on
Windows). He asked whether a cast receiver on the Pi should sit in the middle; the answer was that the phone should
keep doing what it does for the TV (ADR 68: relayed video packets, Totum's processed audio, so skip-silence, boost,
SponsorBlock and the queue all carry on) and the Pi should only **find the phone**. A page on the Pi itself cannot play
the stream: it is https and the phone serves plain http on the home network, so the browser blocks it as mixed
content. He chose "the Pi bookmark finds the phone".

## Decision

- **The page lives on the phone.** `CastStreams`' server (port 8765, the one the TV fetches from) also answers
  `/screen` (the receiver page, `core/playback/src/main/assets/screen.html`, Shaka 4.11.0) and `/screen/hello`,
  `/poll`, `/state` (`ScreenLink`). Every call but the page itself needs the phone's screen key (128 random bits,
  kept in prefs `totum_screen`; the page reads it from its `#key=` fragment and sends it in every `/screen/*` call's
  query string, and the Pi keeps it in `screen.json` to redirect to).
- **The page is the remote's ear, not a cast device.** It says hello with its name, the codecs Edge can play
  (`MediaSource.isTypeSupported` probes for AVC, VP9, HEVC, AV1) and its height, then long-polls (20 s) for commands
  (`load`, `play`, `pause`, `seek`, `rate`, `subs`, `stop`) and reports its position every second. It keeps its id in
  `localStorage`, and after a network blip says hello again **with the same id** (the first version took a new one,
  so the phone kept talking to an id nobody listened on).
- **On the phone it is one more player.** `ScreenPlayer` (a `SimpleBasePlayer`) turns the session's commands into the
  page's and its reports back into state, wrapped in `TimeMappedCastPlayer` like the TV's, and `PcScreens` switches the
  session between it and the phone's player exactly as Cast does (`switchTo`). The manifest it hands over is the TV's
  (`CastStreams.urlFor`); the page loads it from its own origin, so the formats follow the screen's codecs
  (`screenProfile`). Captions follow the phone as they do on a TV: the session's track-selection parameters
  (`CaptionPreference`, ADR 78; off stays off since ADR 123) reach `ScreenPlayer`, which sends the language (or off) with every load and on every
  change, and the page selects that text track of the stream.
- **The UI:** a 🖥️ button beside Cast in the player's top bar and on the "📺 Casting to …" card lists the screens
  that have said hello in the last minute, and "Back to the phone".
- **The Pi bookmark:** the phone posts `{"kind":"screen","url":…}` to the crashlog server's open `/ingest` whenever its
  page address changes (`ScreenAnnouncer`; never from an emulator or a test run, whose address would replace the
  phone's). The server keeps the latest only if it is a home or WireGuard address (10/8, 172.16/12, 192.168/16,
  100.64/10) **and** of exactly the shape the phone sends (`http://<ip>:<port>/screen#key=<8–64 of [0-9a-z]>`,
  re-checked when served), and `https://crashlog.333133333.xyz/screen` (Google-gated like the rest of that host)
  answers with a **302 `Location`** to it, never an inline script. No nginx change.

## Consequences

- The phone does the work for the PC as it does for a TV: its Wi-Fi and battery carry the stream, and it must stay on
  the same network (or WireGuard) as the PC.
- Edge needs one click on the page before it may play sound (the page asks for it).
- Anyone on the home network who reads the key from the bookmark could drive the page; the key is per phone and can be
  reset by clearing `totum_screen`.
- `/ingest` is open, so anyone can post a screen address. The first version wrote it into an inline script on the
  Google-gated page, so a planted `</script><script>…` ran with Dewi's session (found by the batch review, fixed the
  same day: strict shape plus a header redirect). What remains: a forged post can still point the bookmark at another
  home-network address's `/screen` page, which would then need its own key.
- Tests: `ScreenLinkTest` (key, hello, long poll, reports), `ScreenCaptionsTest`, `ScreenAnnouncerTest`, `tests/test_screen.py` on the
  server; `tools/cast-bench/screen/screen.sh` drives it end to end (the emulator serves, a headless Edge on Windows
  plays through `adb forward`). Verified 2026-10-23: 1280×720 in Edge, pause and play from the phone, back to the
  phone.

## Amended 2026-10-23 (batch review): the screen's lifecycle and stale reports

- "📱 Back to this phone" now lets go of the cast streams and the wake and Wi-Fi locks (`stopAll`; the page server stays
  up for the screen). Before, only a Cast session ending released them.
- A Cast session ending while the PC screen plays leaves the screen alone; it used to pull playback back to the phone.
- Each `load` carries a number, the page echoes it in its reports, and `ScreenPlayer` ignores a report about an older
  load (`reportIsCurrent`), so the previous item's "ended" can no longer skip the new one. Tests: `ScreenReportsTest`,
  `ScreenLinkTest`.

## Amended 2026-11-13: the page is shared with the Pi (ADR 170)

The receiver page moved from the phone's assets to `:core:cast`'s resources (`core/cast/src/main/resources/screen.html`,
read with `ScreenPage.bundled()`), and the Pi serves the same bytes at the bare address of its cast port, as the host of
a browser target. The page reads `data-host` to know which host served it. See
[ADR 170](0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md).

## Amended 2026-10-29: Watch here, from the private area (ADR 93)

The page now names what the phone is playing and has a **▶️ Watch here** button that moves playback to it (or plays
the queue's current item when the phone has nothing loaded); a "📱 Dewi's Totum" tile on the private area opens it;
the phone says "🖥️ Ready for your PC" while charging on Wi-Fi. The PC no longer has to be picked on the phone. See
[ADR 93](0093-the-private-area-opens-the-pc-screen-and-watch-here-takes-over.md).


## Amended 2026-11-13: the page has a seek bar, and the screen accepts seeks and next/previous ([ADR 164](0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md))

`ScreenPlayer` did not list seek back, seek forward, next or previous among its commands, so the media session refused
the phone's own back and forward taps while a screen played. It lists them now and steps 10 s back and 30 s forward.
The page gets a seek bar with the time (shown on mouse movement), which asks the phone for a position
(`/screen/seek?key&id&pos`, the same key and hello as the other calls); the phone seeks that screen's own player in the
page's time. A slider was the coordinator's call. Stale reports are counted and logged once per pair of loads, and ten in a
row make the phone send the current load again once.


## Amended 2026-11-20: the announce accepts the tunnel relay's address

A phone on the home tunnel serves its page through the Pi's relay ([ADR 170](0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md):
`CastAddress.relayFor`), so its page address is `https://<home server>/cast/screen#key=…`, which the crash-log server
refused with a `400` every 30 minutes (report 20261120T200136: `diagnostics PC screen address -> crashlog.… HTTP 400`, then
*could not tell the Pi where this phone's PC screen page is*). The phone was right and the server's shape check was too
narrow: it now also accepts `https://<a host in CRASHLOG_SCREEN_RELAY_HOSTS, default totum.333133333.xyz>/cast/screen#key=…`
(exact host, exact path, same key shape), so the bookmark's redirect still cannot be pointed anywhere else.
`tests/test_screen.py` has the accepted and refused cases. The Pi's crash-log container needs a rebuild to take it.


## Amended 2026-11-28: the page takes a home-server link as it is

Away from home the PC screen plays a home-only item from the home server's public cast link ([ADR 182](0182-a-friends-chromecast-fetches-home-items-from-the-home-server-by-a-session-link.md),
amended 2026-11-28). The page used to rewrite every stream address onto its own origin; a `load` that carries `"direct":true` is now used as given,
and every other `load` is rewritten as before. The page is still served by the phone and found through the Pi bookmark.


## Amended 2026-12-08: the relay address was never openable; the page is served under the relay's session path ([ADR 221](0221-the-pc-screen-page-is-served-under-the-relays-session-path.md))

The 2026-11-20 amendment above made the crash-log server accept `https://<home server>/cast/screen#key=…`, and nobody opened it: the Pi's
guard answers `401` to everything for that host except `^/cast/(c/[0-9a-f]{16}/.*)$` (finding 307, report 20261207T105649-8171bc2a). A phone on
the tunnel now announces `https://<home server>/cast/c/<16 hex>/screen#key=…`, `ScreenLink` answers the page and its calls under that
`/c/<session>` prefix, `screen.html` takes its calls' base from its own path, and the crash-log server accepts exactly that shape and refuses the old
one. The sentence "accepts `https://<a host in CRASHLOG_SCREEN_RELAY_HOSTS>/cast/screen#key=…`" above is superseded; the host list is unchanged.

## Amended 2026-12-28: the page says how its buffer is doing, and takes two more commands ([ADR 314](0314-the-picture-follows-what-the-link-carries.md))

`/screen/state` also carries `ahead`, `goal`, `rest`, `kbps`, `height`, `rungs`, `stuck` and `hidden`, and `buffering` is now what the player
says, not `readyState`. An older open tab sends none of them and works as before. New commands: `quality` (the picture's height) and `sound`
(fetch the sound again, and the picture with it).
