---
title: DLNA and AirPlay devices are two more controls behind the one cast player, fed one more route of the one stream server
in_short: How a DLNA or an AirPlay device is played to, and how to add one more protocol
kind: adr
status: accepted
updated: 2026-12-25
---

# 174. DLNA and AirPlay are more controls behind the one cast player

- Status: Accepted
- Date: 2026-11-14
- Builds on: [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (targets),
  [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) (one casting brain),
  [ADR 170](0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md) (a browser as a `CastControl`),
  [ADR 166](0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md) (the fade)
- Backlog item: [cast-to-airplay-and-dlna](../todos/cast-to-airplay-and-dlna.md)

## Context

Dewi, 2026-11-14: *"the DLNA and AirPlay I want similar experience to the Chromecast if possible … DRY"*, and, before bed,
*"please try to keep DRY and ONE BRAIN"*. Two real devices turned up while this was built, both probed read-only from
the laptop:

- **The LG OLED65C24LA** (already `LG TV` in `TOTUM_CAST_TARGETS`) is an AirPlay 2 receiver on port 7000. `GET /info`
  answers a plist (`AirPlay;3.5.0.244`, webOS, `playbackCapabilities.supportsUIForAudioOnlyContent = False`), and pyatv's
  unicast scan reports the service with `PairingRequirement.Mandatory`. Its DLNA is unconfirmed (no SSDP reply).
- **Kodi 21.3 on the Fire Stick** runs Kodi's UPnP renderer (`MediaRenderer:1`, AVTransport, RenderingControl,
  ConnectionManager; SCPD lists `SetAVTransportURI`, `Play`, `Pause`, `Seek`, `Stop`, `GetPositionInfo`,
  `GetTransportInfo`, `SetVolume`, `GetVolume`). Its port (1285 today) can change when Kodi restarts.

## Decision

- **One brain, one player, one deck.** Nothing new in `TargetDeck`, `ChromecastPlayer`, `CastLink` or the stream server's
  session logic. A device is a `CastControl` (ADR 170's seam: load, pause, seek, volume, stop, release, a reading, an end
  told once, a loss told once, reachable). Two more implementations:
  - `DlnaControl` (Kotlin, `:cli`): UPnP AVTransport and RenderingControl by plain SOAP over HTTP, with a small
    description/SOAP/DIDL layer (`Upnp.kt`). No helper process: UPnP needs none. It reads the renderer's own position by
    polling `GetPositionInfo`/`GetTransportInfo` once a second while an item is loaded, ends the item when the renderer
    goes `STOPPED` after having played (failed on `ERROR_OCCURRED` or when it never started within 20 s), loses the
    renderer after three missed polls, seeks to a start place once the renderer is playing, and reads the renderer's
    volume at connect and every ten polls.
  - AirPlay is the **same `PyCastControl` as Chromecast**, pointed at `airplay_helper.py` (pyatv 0.18.0) instead of
    `chromecast_helper.py`. The helper speaks the one JSON-lines protocol (`CastWire`), so the Kotlin side gained a
    `helper`, a `format` and a name for the kind and nothing else. The helper starts `play_url` as a task, keeps the
    connection pyatv opens, and drives AirPlay's own HTTP endpoints on it: `POST /rate?value=0|1` (pause, resume),
    `POST /scrub?position=` (seek), `GET /playback-info` (position, length, rate).
- **One new output format, as one route of the one stream server.** DASH is what Chromecast and the browser page read;
  neither AirPlay nor most DLNA renderers play it. `CastStreamServer.urlFor(item, format)` now takes a `CastFormat`:
  `DASH` (unchanged, the default) or `HLS`, served at `/c/<token>/hls.m3u8`. The playlist is a VOD fMP4 playlist
  (`#EXT-X-MAP` plus one `#EXTINF` per segment, closed by `#EXT-X-ENDLIST`) over the **very same** `audio/init.mp4` and
  `audio/<n>.m4s` the DASH manifest names: no new media code, the same `ProcessedAudio`, so skip silence, boost, the
  timeline map for a cut item and the cut-end nudge all apply unchanged. A progressive MP3/ADTS route was rejected: the
  engine produces segments, and a progressive stream would need a second producer path. Each control states its format
  (`CastControl.format`, DASH by default) and `ChromecastPlayer` asks for that one, so there is still one player.
- **Sound only, for now, and said so.** The playlist carries the processed sound. The picture of a video (the original
  relayed by range, a DASH-specific layout) is not carried: an item with a picture on a DLNA or AirPlay device plays its
  sound and the target's notice says `🔈 <name> plays the sound of this over HLS; there is no picture yet`. A byte-range
  video playlist is the follow-up. Live manifests are not offered as HLS (the player falls back to the address as it
  is). A playlist needs a known length (it is a VOD list); an item with none is refused rather than served as an endless one.
- **No new `TargetKind`.** A DLNA or AirPlay device is a `TV` on the wire (a Chromecast keeps `CHROMECAST`). Reason, with a
  test: the phone decodes `/targets` with an enum that throws on a kind it does not know, and one throw loses the whole
  list, so an old phone would lose every target the moment a `DLNA` device was configured (ADR 158's compatibility rule).
  The protocol is the Pi's own business: it is in the configuration, the logs (`cast-target`) and the notice.
- **One device that speaks several protocols is one target.** The same name in `TOTUM_CAST_TARGETS`,
  `TOTUM_AIRPLAY_TARGETS` and `TOTUM_DLNA_TARGETS` is **one** target (`lg-tv`) with one queue, one colour, one volume and
  one wake, in the picker exactly as before. Two entries (`LG TV` and `LG TV (AirPlay)`) were rejected: two decks would
  each think they own one screen, play the same queue twice and fight over the one volume. `FirstReachableControl` is a
  `CastControl` over the device's controls: `connect` tries the protocol that last answered, then the preferred order
  (Chromecast, AirPlay, DLNA, or `TOTUM_CAST_PROTOCOL_FIRST=LG TV=airplay` per device), uses the first that answers, tells
  the player its format, and stops what the old protocol held when it switches. The wake (`@mac`) is protocol-independent
  and probes every configured protocol's port.
- **Configuration, not discovery** (ADR 152's rule: multicast does not cross `bin_private`, and the Pi's firewall drops
  SSDP replies). `TOTUM_DLNA_TARGETS=Kodi=http://192.168.0.211:1285/;…` (the device description address, as `name=url`) and
  `TOTUM_AIRPLAY_TARGETS=LG TV=192.168.0.219;…`, parsed by the same `knownCastsFrom` as `TOTUM_CAST_TARGETS` (an optional
  `@mac` works on either). `tools/cast-bench/discover-dlna.py [host]` prints `name=url` lines to paste for DLNA (SSDP, run
  on the Pi host, optionally unicast to one host: it found Kodi's current port from the laptop); for AirPlay,
  `pyatv`'s own `atvremote --scan-hosts <ip> scan` in the container does it.
- **AirPlay needs pairing, as a step you drive**: `totum airplay-pair "LG TV" [--pin=1234]` (in the container,
  `docker exec -it totum-fetch /opt/totum/bin/totum airplay-pair "LG TV"`). The name must be in
  `TOTUM_AIRPLAY_TARGETS`. The helper's `pair` mode starts pyatv's pairing (the TV shows a PIN), asks for it (or takes
  `--pin`), and writes the credentials to `<TOTUM_DATA>/airplay/airplay-<id>.json` (`/var/lib/totum-fetch/home/.totum/airplay/`
  on the Pi) with mode 600; they are never printed, logged or put in a link. A play on an unpaired receiver reports
  `AirPlay needs pairing first: run totum airplay-pair <host>`.
- **Volume rule, unchanged and tested.** A load never sets a volume. Only the slider and the sleep fade write one, through
  `CastControl.volume`: DLNA writes the renderer's master volume and reads it back; the AirPlay helper **declines**
  (`note`: URL playback has no volume of its own, the TV's volume is the TV's), so `volumePercent` is null and the fade has
  nothing to move on an AirPlay device (the sleep timer still pauses at its end). The DLNA control never raises a device
  above the level it was at.
- **No address that carries a key is ever handed to these devices.** `CastControl.keepsAddressesPrivate` (ADR 170's
  rule for browsers) is true for `DlnaControl` and for the AirPlay control, so when no stream could be built and the item's
  own address carries `api_key=` (a Jellyfin stream), the item fails with a reason rather than the device being given the
  key; a merged device answers for the protocol in use. The playlist address the Pi hands them is its own random
  per-offer path and carries no secret.
- **No new `TroubleKind` and no new wire value** for these devices' wording: their notices are plain text in the target's
  `problem` (an unknown enum value would break an old phone's decoding, ADR 158).
- **Work does not grow with the queue** (Dewi's real queues hold thousands of items). A control receives one item at a time
  from the deck; `DlnaControl` makes exactly three actions per item (`Stop`, `SetAVTransportURI`, `Play`) and reads nothing
  ahead (`SetNextAVTransportURI` is not used), and the stream server keeps at most six sessions. A test sends 300 items and
  counts the actions.
- **Kodi.** It plays through `DlnaControl` today (`TOTUM_DLNA_TARGETS=Kodi=http://192.168.0.211:1285/`). A Kodi JSON-RPC
  control (authenticated, richer) is **not built**: it would be one more `CastControl` behind the same player with its
  credentials read from a file at call time, never from the configuration or a log, and it can be added without touching
  anything above. Say if DLNA proves unreliable on the Fire Stick.

## Consequences

- Old phones and old Pis keep working together: no wire field changed. An old Pi lists no such device; an old phone shows
  a DLNA or AirPlay device as a TV.
- `ChromecastSource` became `CastDeviceSource` (it builds every protocol's control and merges devices by name); its
  `TOTUM_CAST_TARGETS` parsing and the wake are as before. The player keeps its name, `ChromecastPlayer`, to keep the
  history of ADR 170 and the tests it already has readable; it is the one cast player.
- `PyCastControl`'s `handbackFile` is now `stateFile` (the Chromecast hand-back or the AirPlay credentials).
- The Pi image carries `pyatv==0.18.0` and `airplay_helper.py` (`TOTUM_AIRPLAY_HELPER`); the Kotlin arrives with the next
  release. Pinned, because the helper uses pyatv internals (`http_connect`, the connection its `play_url` opens). Only
  pyatv itself was pinned at first, which was not enough: see the amendment of 2026-11-28 below.

## Not proven, and why (read before relying on it)

- **The real LG over AirPlay 2** has not been paired or played. What is proven: pyatv finds it (unicast mDNS from the
  laptop), `/info` is the AirPlay 2 shape, and the helper's whole life (discover, connect, load, position, pause, seek,
  resume, stop, end, volume declined) runs against a **v1 stand-in** (`tools/cast-bench/airplay-standin`), which models the
  AirPlay HTTP endpoints from pyatv's client code, not from a real receiver. Unknown until the LG answers: whether the
  LG accepts `/rate` and `/scrub` on its connection, whether it plays an **audio-only** HLS at all (its
  `supportsUIForAudioOnlyContent` is false, so it may refuse sound without a picture), and whether pyatv's AirPlay 2
  `/play` (which carries a relative `volume: 1.0`, the stream's own gain, not the TV's master) leaves the TV's volume alone.
- **AirPlay from inside Docker's `bin_private` bridge.** AirPlay 2 start-up tells the receiver the sender's address for
  its timing channel; from the bridge that is the container's private address, which the TV cannot reach. URL playback
  may not need it; if the LG stalls at start, the fix is host networking for the container (or publishing the timing port),
  not a change here.
- **Kodi and every real DLNA renderer** are untested: only a software renderer (gmrender-resurrect, below) and a fake in the
  unit tests have been driven. Many real renderers do not advertise or accept HLS; the control sends HLS under the mime the
  renderer's `GetProtocolInfo` lists (any of the five common spellings), else the standard one, and a refusal is the
  failed item with the renderer's reason in the log.
- **Discovery from inside the container** is not attempted (firewall); only configured addresses.

## Evidence from the stand-ins

Run on this laptop on 2026-11-14, nothing audible (fake sinks), against the build in `cli/build/install` (`totum serve`,
`TOTUM_CAST_BASE` the docker bridge address, `tools/cast-bench/targets-e2e.py` driving `/targets` on the loopback listener):

- **DLNA, gmrender-resurrect 0.1 in Docker** (GStreamer, `fakesink`; it advertises `application/x-hls` in its sink, which the
  control picked up). A 120 s tone queued on it started at once; its position then advanced with the renderer's own clock
  (0 → 5.5 s in 8 s); PAUSE held it at 7000 ms and PLAY resumed from 7000 ms; SEEK 40000 moved it to 40020 ms and on; VOLUME 10
  was written and read back; STOP stopped it. The renderer's log shows it fetched `…/c/<token>/hls.m3u8` from the Pi's one stream
  server, and shows **no volume write at all until the explicit VOLUME 10** (only `CurrentVolume` reads).
- **AirPlay, pyatv 0.18 against a v1 stand-in** (`tools/cast-bench/airplay-standin`): the helper found it by unicast mDNS,
  connected, and the same drive worked end to end: the stand-in fetched the playlist, `audio/init.mp4` (an `ftyp` box) and
  the processed AAC segments (about 97 KB of `moof` each) from the one brain, then saw `POST /rate value=0.0`, `value=1.0`,
  `POST /scrub position=40.0` and a stop; the Pi's state moved from 5.4 s (paused, held) to 40.0 s and on. The volume slider
  left it alone and said why.
- **Kodi's description and SCPD** (not driven): `MediaRenderer:1` with the actions `DlnaControl` uses.

## Amendment, 2026-11-28: AirPlay pairing was broken by an unpinned dependency

`totum airplay-pair "LG AirPlay"` on the Pi (image built from v0.1.984) found the LG, showed its PIN, took the right PIN and
then failed: `pyatv.exceptions.PairingError: SRPClientSession.__init__() takes 2 positional arguments but 3 were given`.
AirPlay pairing had therefore never worked on the image.

- **Cause.** The Dockerfile pinned `pyatv==0.18.0` (the latest) but not what it depends on. pyatv declares only
  `srptools>=0.2.0`, so the image took srptools **2.0.0**, whose `SRPClientSession(srp_context, *, private='')` made
  `private` keyword-only; pyatv 0.18.0 still calls `SRPClientSession(context, private)` positionally, in
  `pyatv/auth/hap_srp.py` (HAP pair-setup, the path the LG takes) and `pyatv/protocols/airplay/srp.py` (legacy). The
  construction happens in `finish_pairing` after the PIN is typed, so every earlier step looked healthy. Python 3.14.9 and
  3.12 behave the same: the break is the srptools major version, not the interpreter.
- **Fix.** `server/totum-cli/requirements.txt` holds the Pi image's Python packages, pinned: `pyatv==0.18.0`,
  `srptools==1.0.1` (the last release with the positional signature), `pychromecast==14.1.1`. The Dockerfile installs from
  it. `yt-dlp` stays unpinned on purpose: the container's start command upgrades it every boot so YouTube fixes arrive
  without a rebuild (that `pip install -U` upgrades only yt-dlp and what it needs, so it cannot move the pins above). The
  other transitive packages (zeroconf, protobuf, cryptography, aiohttp, pydantic) are left to pyatv's and pychromecast's
  own bounds: none of them has broken the helpers, and a full lock would tie the image to wheels for one interpreter.
  Raise `srptools` only together with a pyatv release that supports it, in a change whose smoke test is green.
- **Guard.** `airplay_helper_test.py` gained `PairingAgainstPyatvsOwnServerTest`: it runs the helper's own `pair()` to the end
  against pyatv's server-side HAP pair-setup (`BaseAirPlayServerAuth`) behind a fake connection, with the receiver's PIN, and
  asserts four-part credentials stored in a mode 600 file and not printed; a second, narrower test builds the client SRP
  session from a PIN. Seen red against srptools 2.0.0 with the exact error above, green with 1.0.1. It runs in CI (the
  workflow installs `requirements.txt` first, and the test **fails rather than skips** when `CI` is set and pyatv is
  missing), in preflight where pyatv happens to be installed (it skips, loudly, on a laptop without it), and at image build
  (`RUN` of the test in the venv), so a broken combination can no longer produce an image. Renovate's bump of any of the three
  pins is therefore judged by the same test.
- **Still not proven.** The test's receiver is pyatv's own model of the AirPlay 2 pair-setup, not the LG: the pairing
  against the real TV (and that the LG accepts what pyatv sends) is unconfirmed until it is run after the image is rebuilt.

## Amendment, 2026-11-28 (later): the LG speaks AirPlay video v2 only, so pyatv carries two upstream patches

With pairing fixed, playing a video on the LG OLED65C24LA failed on pyatv's `play_url` with
`HttpError: RTSP/1.0 method PUT failed with code 501: Not Implemented`.

- **Cause.** Upstream [pyatv#2393](https://github.com/postlund/pyatv/issues/2393): LG webOS TVs implement AirPlay **video v2**
  only. They announce `SupportsAirPlayVideoV2` (feature bit 49) but not v1 (bit 0), and answer 404 to `/play` and
  `/playback-info`. pyatv 0.18.0 always takes the v1 route (`POST /play`, then `PUT /setProperty`), and the 501 is that `PUT`.
  The LG's features, `0x7F8AD0,0xB8BCF46`, also have a lower word that is not zero-padded, which pyatv 0.18.0 reads wrongly.
- **Two open upstream pull requests fix it**, both by kdpkke, opened 2026-11-08 and unmerged on 2026-11-28:
  [#2941](https://github.com/postlund/pyatv/pull/2941) (head `90c0f9d6373c48ab98e2608544b69c10b729c643`) queues the URL on a
  remote-control stream (SETUP type 130 with `controlType: 1`, then `POST /command`: `insertPlayQueueItem`,
  `setProperty actionAtItemEnd`, `setRate`) and ends the item from the event channel; it was tested on an LG OLED42C24LA, the
  same C2 family; and [#2942](https://github.com/postlund/pyatv/pull/2942) (head `41bb1ee3cc1b80ddd9b88843dd24fca74268c6f8`)
  zero-pads the lower features word.
- **Strategy, Dewi's choice: patch files on top of the pinned `pyatv==0.18.0`, applied at image build.** No fork and no install
  from a branch. `server/totum-cli/patches/` holds `pyatv-pr2941-90c0f9d6.patch` and `pyatv-pr2942-41bb1ee3.patch` (the pull
  requests' `pyatv/` hunks only), `apply.sh <python>` and a README that records what each is, its upstream link and head
  commit, how it is applied and when to remove it. The Dockerfile runs `apply.sh` right after `pip install -r requirements.txt`
  (so the image gained the `patch` package) and the build **fails** if a hunk does not apply; CI runs the same script after
  its own install, so the helper's test is judged against the patched pyatv in both places. A patch already present in a
  newer pyatv is skipped, so a bump that includes a pull request does not break the build; one that includes only part does.
- **Applies to 0.18.0 exactly**: no offset, fuzz or edit (Python 3.12 and 3.14.9); nothing in them touches srptools or the
  pairing code, and the pairing smoke test stays green with `srptools==1.0.1`.
- **How Totum's helper reaches it.** `airplay_helper.py` starts `atv.stream.play_url(url, position=...)` unchanged, so with
  the patch pyatv takes the v2 route on its own for a v2-only receiver (`_video_v2_only`) and the v1 route for everything
  else. The helper now **says which route and why**, once when it opens a device, in a note the Pi logs as
  `cast-target: <label>: helper note: dewidebug airplay route=video-v2 features=0x7F8AD0,0xB8BCF46 video_v1=False video_v2=True
  video_v2_patch=True pyatv=0.18.0 model=…` (and a second line when a v2-only receiver meets a pyatv without the patch), and
  each load's note ends `[route=…]`. `takes_video` also counts bit 49 now: it was bit 0 only, which made the LG's `ready`
  event say `video=false`, so the Pi would have sent it sound only even with the patch.
- **Known gap, not built (read before the real run).** The helper's position, pause, resume and seek use v1 endpoints
  (`GET /playback-info`, `POST /rate`, `POST /scrub`) on the connection pyatv opened. A v2-only receiver answers 404 to them,
  so on the LG the helper reports `BUFFERING` and the item's end (`itemPlayedToEnd` ends pyatv's `play_url`), but no position
  or length, and pause, resume and seek do nothing. Driving them would use the v2 commands (`setRate`, a seek) on the stream
  pyatv keeps inside its player, which the helper cannot reach without a second copy of pyatv's session code; it needs its own
  decision once the first real play shows what the TV does.
- **Guard.** `airplay_helper_test.py` gained `VideoV2OnlyReceiverTest`: pyatv's real `play_url` runs against an in-test
  LG-style receiver (a fake RTSP connection answering SETUP including the type-130 stream, RECORD, `/feedback` and
  `POST /command`, with 404 for `/play` and `/playback-info` and 501 for any `PUT`, and the event channel delivering
  `playbackState` and `itemPlayedToEnd`); only pair-verify and the event socket's encryption are stubbed. It asserts the
  `insertPlayQueueItem` carries our URL (as `mediaType: streaming`, with the start place), then `setProperty` and `setRate 1.0`,
  that the stream was set up as type 130 on `<deviceid>-RCS-2`, that no `/play` and no `PUT` was sent, that the helper reports
  `IDLE/FINISHED` for that item, and that the route note names `video-v2`. Two more tests name the patches themselves (the
  v2 route exists; `parse_features("0x1,0x20000")` has video v2 and the LG's string reads exactly). **Seen red on unpatched
  0.18.0**, on Python 3.12 and 3.14.9: the play raises the very `HttpError ... PUT failed with code 501: Not Implemented`,
  and the others fail naming the patch script; green once the patches are applied.
- **Upstream (checked 2026-11-28).** #2941 and #2942 are the fix; nothing is ours to file. A comment on #2941 saying that the
  pair works on an LG OLED65C24LA on 0.18.0 is drafted for Dewi and not posted (it waits for the real-TV result). **Remove the
  patches when a pyatv release includes #2941 and #2942** (steps in `server/totum-cli/patches/README.md`); the video v2 test
  and the pairing test say whether that is safe.
- **Still not proven.** The test's receiver is a model of the PR's own protocol description and of the LG's 404/501 answers, not
  the LG: that the TV accepts these commands, plays our HLS (a master playlist of picture and sound), and what its volume does
  are unconfirmed until the image is rebuilt and run against it.

## Amendment, 2026-12-01: real LG verification and AirPlay video v2 status, pause, resume and seek

Tested on the real LG OLED65C24LA (`features=0x7F8AD0,0x38BCF46`, `AirPlay 3.5.0.244`, `srcvers 377.40.00`, volume held at 2%):

- **Playback proven on the real TV.** Both Totum's own 1080p AVC + processed AAC HLS playlist (11 MB video + 14 audio segments
  fetched at 124.8 Mbit/s) and Apple's fMP4 HLS test stream (`master.m3u8`) started with no 501 error, rendered picture on
  screen (confirmed via webcam), left the TV's volume untouched, and ended cleanly on `STOP`.
- **Gap closed: video v2 polling, pause/resume and seek.** The first live run hit the expected gap from 2026-11-28: v1
  `GET /playback-info` returned nothing on the LG, so `totum-fetch` falsely flagged `STALLED` at 0 ms after 20 s even while the
  TV was streaming. Live probing against the LG confirmed the AirPlay video v2 remote-control stream commands:
  - `{"type": "playbackInfo", "kind": "request", "messageID": n}` returns an event-channel `playbackInfo` response with
    `info.position`, `info.duration` (as `CMTime` dictionaries in milliseconds), `info.rate`, `info.readyToPlay` and
    `info.playbackState` (`loading` / `playing` / `paused`).
  - `{"type": "setRate", "rate": 0.0}` / `1.0` pauses and resumes immediately and pushes `playbackState` events.
  - `{"type": "seek", "kind": "request", "messageID": n, "item": {"uuid": <itemUuid>}, "time": {"flags": 1, "value": <ms>, "epoch": 0, "timescale": 1000}}`
    seeks cleanly to the requested timestamp and returns a `seek` response on the event channel (a top-level `uuid` without
    the nested `item` dict or without `kind: "request"` is ignored by the LG).
- **Implementation without touching the upstream pyatv patch files.** `PyatvDevice.open` wraps `pyatv.protocols.airplay.AirPlayVideoV2Player`
  with a small spy subclass (restored in `close`) alongside the existing `http_connect` spy, keeping `server/totum-cli/patches/`
  pure upstream PR hunks. On `route == "video-v2"`, `info()`, `rate()` and `scrub()` send the three remote-control commands above
  and decode `CMTime` via `cmtime_seconds` / `apply_v2_command`; v1 receivers keep the original HTTP endpoints unchanged.
- **Guard.** `airplay_helper_test.py` gained `VideoV2ProtocolHelpersTest` and
  `VideoV2OnlyReceiverTest.test_video_v2_polling_pause_resume_and_seek_use_remote_control_commands` (seen red before the edit,
  all 27 tests green with `CI=1` against the patched pyatv 0.18.0).

## Amendment, 2026-12-17: a seek before the receiver can take it is held, not dropped

[ADR 247](0247-a-seek-sent-before-a-receiver-can-take-it-is-held-until-it-can-and-a-refused-seek-is-not-kept-as-the-place.md):
a seek sent while the AirPlay helper has no playback connection (legacy route) or no item uuid (video v2) is held and sent
at the first poll that shows the receiver playing or paused; `RendererWatch` (DLNA, Kodi, a Jellyfin client) holds a seek
until the renderer has played since the load, and the held seek replaces the load's start place instead of being
overridden by it.

## Tests

`HlsPlaylistTest`, `CastStreamServerTest` (HLS), `core:cast`; `UpnpTest`, `DlnaControlTest` (a fake renderer over real HTTP,
including the 300-item and no-volume-on-load tests), `CastDevicesTest` (merging, order, first reachable, kinds the old
phone knows, a kind it does not, pairing command), `ChromecastPlayerTest` (HLS format, sound-only notice),
`CommandParsingTest`, `:cli`; `airplay_helper_test.py` (a fake device: the commands, the stopping that is not a finish,
credentials mode 600 and never printed; and a whole pairing against pyatv's own pair-setup server, which guards the pinned
packages, and pyatv's real `play_url` against an LG-style video v2 receiver, which guards the two pyatv patches);
`tools/cast-bench/discover_dlna_test.py`.

**Upstream (checked 2026-11-28):** already reported as [pyatv#2934](https://github.com/postlund/pyatv/issues/2934) and [pyatv#2940](https://github.com/postlund/pyatv/issues/2940), with the fix open as [pyatv#2947](https://github.com/postlund/pyatv/pull/2947) ("Support srptools 2.0"). Nothing posted by us. When a pyatv release includes #2947, the `srptools==1.0.1` pin in `server/totum-cli/requirements.txt` can go; the pairing smoke test will say whether it is safe.

## Amendment, 2026-12-25: an answer that makes no sense is no answer

A DLNA renderer that answered an order or a poll with an empty body or a web page threw a `SAXException`. Every caller catches
`IOException`, so it went through them all and took the poll thread or the app down. AirPlay had the same hole: a question asked
just as the session closed threw an `IllegalStateException`.

- `UpnpSoap.call` turns an unreadable answer into an `IOException`. An empty answer to an order is a yes.
- An empty answer to a poll is a miss, not a place of zero, so the place is kept. Three misses in a row are a lost device, as before.
- `HapTransport.exchange` says "transport not connected" as an `IOException`.
- Tests: `DlnaControlTest`, `HapPairingAndTransportTest`.

## Amendment, 2026-12-25: the subtitles the phone fetches for a TV go through the one YouTube gate

`CastStreamServer` fetched them beside the gate. They now go through `PoliteSubtitles`, which takes a place in the app's gate, tells
it of a 429, and answers the TV at once without subtitles while YouTube has asked for a pause.

- Android creates the cast service, so nothing can be handed to it. `SharedGate` holds the app's gate for that one case.
  **Nothing else may use `SharedGate` where the gate can be handed over as a parameter.**
- Not covered: the subtitles the Pi fetches when it casts, and [the phone's own player](../todos/the-players-own-subtitles-go-beside-the-gate.md).
- Tests: `PoliteSubtitlesTest`, `HlsRelayCaptionsTest`.
