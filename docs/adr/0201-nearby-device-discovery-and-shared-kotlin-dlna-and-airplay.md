---
title: Nearby device discovery on any Wi-Fi and shared pure-Kotlin DLNA and AirPlay controls
kind: adr
status: accepted
updated: 2026-12-28
---

# 201. Nearby device discovery on any Wi-Fi and shared pure-Kotlin DLNA and AirPlay controls

- Status: Accepted
- Date: 2026-12-01
- Builds on: [ADR 68](0068-cast-a-stream-the-phone-serves.md), [ADR 119](0119-cast-and-sound-code-shared-with-the-pi.md)
  (cast and sound shared with the Pi), [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)
  (one casting brain), [ADR 169](0169-play-on-is-a-choice-that-remembers-the-last-device.md) (Play on…),
  [ADR 170](0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md) (`CastControl`),
  [ADR 174](0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md) (DLNA & AirPlay),
  [ADR 175](0175-dlna-airplay-and-kodi-carry-the-picture-over-the-one-stream-servers-hls.md) (HLS video),
  [ADR 182](0182-a-friends-chromecast-fetches-home-items-from-the-home-server-by-a-session-link.md)
  (`/cast-out` away-from-home public route)

## Context

Until now, Chromecast discovery worked on any Wi-Fi network from the phone (via Android `MediaRouter`), while DLNA
and AirPlay lived only on the home Pi behind static IP environment variables (`TOTUM_DLNA_TARGETS`,
`TOTUM_AIRPLAY_TARGETS`) and `airplay_helper.py` (`pyatv`). Opening **Play on…** at home would not spot a new
DLNA or AirPlay device on the Wi-Fi, and opening it at a friend's house could neither see nor drive a friend's
AirPlay TV, Apple TV or DLNA/Kodi player.

Packing `pyatv` into Chaquopy on Android was weighed and rejected: `pyatv` pulls in `cryptography` (Rust),
`pydantic` (Rust), `miniaudio` (C), `chacha20poly1305-reuseable` (Cython), and `aiohttp` (C), whereas Totum uses
only HAP pairing/verify, RTSP, binary plists, and AirPlay v1/v2 URL control. Meanwhile `DlnaControl` and `Upnp`
were already pure Kotlin in `:cli` with zero CLI dependencies.

## Decision

- **Keep it strictly ONE BRAIN & DRY in `:core:cast` (no second implementation, zero new third-party dependencies).**
  - Lifted `CastControl`, `CastReading`, `CastTrack`, `RendererWatch`, `Upnp`, and `DlnaControl` out of `:cli` into
    `:core:cast` (`com.dewijones92.totum.playback.cast.control`), so phone and Pi run the exact same DLNA code.
  - Added `DiscoveredDevice`, `DiscoveredProtocol` (`CHROMECAST`, `DLNA`, `AIRPLAY`), `AirPlayFeatures`
    (zero-padding-safe feature word parser + HAP pairing flags check), `SsdpDiscovery` (`M-SEARCH` to
    `239.255.255.250:1900`), and `NearbyDeduplicator` in `:core:cast` (`…cast.discovery`).
    - When at home, `NearbyDeduplicator` excludes configured home Pi hosts and normalized home labels so the Pi's
      targets never appear twice in **Play on…**.
    - Multi-protocol TVs on the same IP collapse to one entry (`CHROMECAST > AIRPLAY > DLNA`).
  - Built a pure-Kotlin AirPlay v1 + v2 + HAP client in `:core:cast` (`…cast.airplay`) using JVM 17 / Android API 33
    standard libraries (`ChaCha20-Poly1305` JCA `Cipher`, `SHA-512`, `HmacSHA512`, `BigInteger`):
    - `Bplist` (binary plist encoder/decoder + XML plist fallback for v1 `playback-info`).
    - `Tlv8` (HAP TLV8 codec with >255-byte chunk splitting/reassembly).
    - `AirPlayCrypto` (RFC 7748 X25519, RFC 8032 Ed25519, RFC 5054 3072-bit SRP-6a for `Pair-Setup`, HKDF-SHA-512,
      8-byte/ASCII HAP nonce ChaCha20-Poly1305).
    - `HapCredentials` using pyatv's exact 4-part colon-separated hex format (`ltpk:ltsk:atvId:clientId`),
      redacted in `toString()`.
    - `AirPlayPairingSession` (`/pair-pin-start` + `/pair-setup` M1–M6) and `HapTransport` + `HapEventChannel`
      (`/pair-verify` M1–M4 + 1024-byte-chunked HAP encrypted RTSP + event channel).
    - `AirPlayControl : CastControl` implementing both Video v2 (`SETUP` type 130 `RCS-2`, `insertPlayQueueItem`,
      `setRate`, `playbackInfo` polling, `seek`, `itemPlayedToEnd`) and Video v1 (`/play`, `/playback-info`, `/rate`,
      `/scrub`).
- **One away-from-home stream route for every nearby TV.**
  - Extended `CastOutStart` (backward-compatible default `format = "DASH"`, ADR 158) and `PublicCastRoute`
    (`PublicCastAudience.NEARBY_TV`, explicit `CastFormat.HLS`) so home-only Jellyfin, torrent, and Pi-file items
    played to a friend's DLNA or AirPlay TV stream straight from the Pi over `/cast-out/<token>/hls.m3u8` without
    pulling bytes through phone mobile data (`CastStreams.urlForNearby`). YouTube, podcasts, and files on the phone
    use the phone's `CastStreamServer` (`hls.m3u8`) with skip-silence and boost.
- **One player adapter in `:core:playback`.**
  - `CastControlPlayer` (`SimpleBasePlayer` wrapped in `TimeMappedCastPlayer`) and `NearbyCastSession` drive any
    `CastControl` (`DlnaControl` or `AirPlayControl`) off the main thread in `PlaybackService`, reusing `CastStatus`,
    `CastStrip` (including DLNA volume slider and `📱 Back to phone`), and Media3's session/notification.
- **Smooth, battery-safe native discovery & in-app pairing in `:app`.**
  - `AndroidNearbyScanner` scans `MediaRouter` (Chromecast), `NsdManager` (`_airplay._tcp`, API 33+
    `ServiceInfoCallback` + DNS-SD `resolveService` fallback), and `SsdpDiscovery` (inside
    `WifiManager.MulticastLock` ref-counted `false`, `CHANGE_WIFI_MULTICAST_STATE`) **only while collected**
    (`SharingStarted.WhileSubscribed(3_000)`).
  - `SharedPrefsAirPlayCredentialStore` stores `HapCredentials` privately per `deviceId` (never logged) so a TV PIN
    is entered once via `AirPlayPinDialog`.
  - `PlayOnRow`, `PlayOnSheetAction`, and `MoreDevices` in `TargetChips` always list **📡 Nearby on this Wi-Fi**
    with protocol hints (`Chromecast`, `DLNA`, `AirPlay`, `AirPlay · Pair with PIN`) even when `targets.available == false`
    or away from home when home is unreachable.
- **Pi wake-grace retry (`server/totum-cli/airplay_helper.py`).**
  - `PyatvDevice.open()` retries `pyatv.scan` once after 2 s when the first scan after WoL returns empty before the
    TV's AirPlay daemon advertises.

## Consequences & Verification

- **Verified live against Dewi's real LG OLED65C24LA (`192.168.0.219`, 2026-12-01, volume held at 2%)**:
  - `AirPlayControl` parsed existing `pyatv` 4-part `HapCredentials`, completed HAP `pair-verify`, opened v2 `streamID=1`,
    played Apple fMP4 HLS (`0 → 5050 ms`, `dur=600000 ms`), paused (`playing=false pos=6133 ms`), resumed (`playing=true`),
    sought to `120 s` (`pos=121233 ms`), and released cleanly — 100% pure Kotlin, zero Python on the phone.
- **Automated tests**:
  - `:core:cast` unit tests: RFC 7748 X25519 vectors, RFC 8032 Ed25519 vectors, SRP-6a + HKDF + ChaCha20-Poly1305,
    `Bplist`, `Tlv8`, `HapCredentials`, full `AirPlayPairingSession` + `HapTransport` + `AirPlayControl` v1 & v2
    lifecycle against in-process `FakeAirPlayServer`, `SsdpDiscovery` against loopback UDP + `FakeRenderer`,
    `NearbyDeduplicator`, `AirPlayFeatures`, `UpnpTest`, `DlnaControlTest`, and `/cast-out` HLS in `PublicCastRouteTest`
    & `CastOutEndToEndTest`.
  - `:core:playback` `CastControlPlayerTest`; `:app` `NearbyDeviceControllerTest`, `AirPlayCredentialStoreTest`;
    `server/totum-cli/airplay_helper_test.py` `WakeGraceRetryTest`.
- **Future cleanup option**: the Pi's `airplay_helper.py` keeps working unchanged (and now has the wake-grace retry),
  and whenever convenient the Pi's `CastDevices` can also switch to `AirPlayControl` from `:core:cast` and retire
  `pyatv`, `srptools`, and the two upstream patches.
- **Not yet verified on a physical Android phone**: `NsdManager` / `MulticastLock` discovery and `AirPlayPinDialog`
  live on Pixel 7 / away at a friend's Wi-Fi (awaiting release install).

## Amendment 2026-12-02: one safe XML parser, `SafeXml` in `:lib:common`

**What happened.** On 2 Dec 2026 release 0.1.1009 crashed ten times on Dewi's Pixel 7 (Android 17) with
`ParserConfigurationException: http://javax.xml.XMLConstants/feature/secure-processing` from
`DocumentBuilderFactoryImpl.setFeature`: Android's Harmony XML parser refuses `setFeature` for the features Xerces
takes, and `isXIncludeAware` throws too. `e737faee` fixed `UpnpXml.parse`, but `Bplist.decodeXmlPlist` (AirPlay v1
`playback-info`) still built its own factory with unguarded `setFeature` calls, so every XML plist would have crashed the
same way, and the repo then held two copies of "build a safe XML parser". A JVM test cannot see it (the memory note on
Android's XML toggles has said so since the RSS parser).

**Decision.**
- `SafeXml.parse(caller, xml | bytes, doctype, namespaceAware)` in `:lib:common` (package `…common`) is the one place that
  builds a parser for network XML. `UpnpXml.parse` and `Bplist.decodeXmlPlist` both go through it. It lives in
  `:lib:common`, not `:core:cast`, so that `:core:data` (feeds) can use it without depending on the cast module.
- **A prolog check is the guard, the parser features are best-effort.** A DOCTYPE, and so every `ENTITY` declaration,
  can only appear before the root element, so `XmlProlog` reads only that part with a small tokenizer: it skips a BOM,
  whitespace, comments and processing instructions (each to its own terminator, so a `<![CDATA[` inside a PI hides
  nothing), stops at the first `<` followed by a name start character, and judges any `<!DOCTYPE` it meets. It fails
  closed: an unterminated comment, PI or DOCTYPE, a second DOCTYPE, any other `<!` construct, text before the root, or
  NUL bytes (UTF-16, whose prolog cannot be read) is refused. Text after the root start (a CDATA description that
  mentions `<!DOCTYPE`) is never scanned; a DOCTYPE there is not well-formed and the parser rejects it itself (checked
  on the JDK parser only). `Doctype.REFUSE`, the default, refuses any DOCTYPE. `Doctype.DECLARATION_ONLY` allows a bare
  `<!DOCTYPE name PUBLIC|SYSTEM "…" "…">` (quoted literals are skipped, so a `>` or `[` inside one counts for nothing)
  and refuses an internal subset, which is the only place an `ENTITY`, `ELEMENT`, `ATTLIST` or `NOTATION` can be
  declared. Its DTD is never loaded (empty entity resolver, `load-external-dtd` off). `Bplist` and the three feed
  parsers use `DECLARATION_ONLY`: Apple plists and old RSS 0.91 feeds really do start with a public DOCTYPE.
  **`UpnpXml` keeps `REFUSE`**: UPnP descriptions and SOAP answers never carry a DOCTYPE, the input is whatever sits on
  the LAN, and refusing one costs nothing. Every platform feature (`secure-processing`, `disallow-doctype-decl` only for `REFUSE`, both
  external-entity switches, `load-external-dtd`) and an empty-answer entity resolver are tried and any refusal is
  swallowed, counted and logged. `isXIncludeAware` and `isExpandEntityReferences` are no longer touched: both are
  already off by default and, with every `ENTITY` refused, there is nothing to expand.
- **Feeds go through it too (second commit of the same day).** `RssParser`, `ChannelFeedParser` and OPML import in
  `:core:data` had a third copy, `hardenedDocumentBuilderFactory()`, whose `disallow-doctype-decl` was swallowed on
  Android, so a DOCTYPE or a declared ENTITY in a feed was parsed there while the Pi's JVM refused it. All three now
  use `SafeXml` with `Doctype.DECLARATION_ONLY` (a whole-text `REFUSE` was the first cut and was replaced the same
  day by the prolog scan above, because it would have refused feeds whose show notes mention a DOCTYPE in a CDATA, and
  old feeds with a public DOCTYPE). What still changes for shipped feeds: on **Android**, a feed whose DOCTYPE has an
  internal subset (so any `ENTITY`, `ELEMENT`, `ATTLIST` or `NOTATION`) is now refused instead of parsed, and so is a
  feed with text before the root, an unterminated prolog comment or processing instruction, a second DOCTYPE, an
  unexpected `<!` construct before the root, or NUL bytes, where the platform parser used to decide (most of these it
  rejects anyway; not checked on real Harmony). On the **JVM (the Pi and CLI)** the change is a loosening: a feed with a
  bare public DOCTYPE, which `disallow-doctype-decl` refused, now parses, its DTD never fetched.
- A refusal throws `SafeXml.Refused`, a `SAXException`, so every caller that already treats bad XML as a failure keeps
  working.
- **Logs (`dewidebug`, tag `xml`):** a refused document says caller, reason, size and a running count (never the
  document); a platform feature refusal says caller, feature and the running count, on the first time and then every
  100th, never per call. `SafeXml.refusedFeatureCounts()` and `refusedDocumentCount()` hold the counters.
- **Tests:** `SafeXmlTest` (`:lib:common`) and `BplistTest` / `UpnpTest` (`:core:cast`) run on a Harmony-like factory,
  `HarmonyLikeDocumentBuilderFactory` in `:lib:common`'s test fixtures, installed through the standard
  `javax.xml.parsers.DocumentBuilderFactory` system property so the production code needs no test seam.

**Consequence.** Seen failing first: with the old `Bplist`, the Harmony-like parser fails with the production
`ParserConfigurationException: …/feature/secure-processing`, and an XML plist declaring an `ENTITY` was parsed instead of
refused. **Not run on the real Pixel 7:** the Harmony-like factory imitates the two behaviours in the crash report, not the
whole of Android's parser.

## Amendment 2026-12-24: only the last device chosen may take over

Found by reading the code; no report shows it. Choosing a second nearby device, or disconnecting, cancelled the first
connection's job, but the reachability check blocks its thread, so the cancelled job carried on: it took playback over from
the newer choice, or wrote its failure over the newer device's status.

`ConnectAttempts` now owns the attempt. A newer choice, a disconnect, another player taking over or the service closing
gives the old attempt up at once, and its answer is judged on the main thread, in the same step that would act on it. An
answer nobody wants changes nothing, its control is released off the main thread, and one `[nearby-cast]` line says so.
Choosing a PC screen, or the phone, from the screen button gives a pending attempt up too.

A tap in our own list gives a pending attempt up at once, whatever the tapped device is (`abandonNearbyConnect`). That covers
the two that send the playback service nothing else at that moment: a Chromecast, and an AirPlay device that asks for a PIN
first. A device that offers several protocols gives it up as its chooser opens, also when the chooser is then dismissed.
A device that is already connected stays connected until the new one takes over.

**Not covered,** so a nearby device still connecting can take over afterwards:

- a Chromecast chosen from the system's Cast button. The Cast framework reports a session without saying when it was asked
  for, so giving the nearby attempt up there could drop the newer of the two choices;
- "This phone" or a home speaker or TV chosen under **Play on…**, which today only disconnects a device already connected.

## Amendment 2026-12-24: a string is parsed as characters

`SafeXml.parse` of a string no longer turns it into UTF-8 bytes for the parser to read by the document's own label. It drops
leading whitespace and a byte order mark, checks the text and parses those same characters. The checks, features and
resolver are unchanged, and so is the bytes overload. Why, and where the text is decoded: [ADR 274](0274-a-found-thing-is-said-in-full-and-text-is-read-as-the-characters-it-was-sent-as.md).

## Amendment 2026-12-26: nothing is looked for under the kid lock

The bar that says where things play listens for nearby devices, and it stays composed under the kid lock's page. So the search
went round every few seconds for a list nobody could see. `nearbySearchWanted` now pauses all three searches while the kid lock is
on, over a video or over the kids' games, unless something is casting. The last list stands meanwhile. When the lock comes off the
search starts again, as it does when a page with the list opens. Kid TV without the lock pauses nothing, because the grown-up is
using the screen. Tests: `NearbySearchPauseTest`, `NearbyRuntimeSmokeTest`.

## Amendment 2026-12-26: a film is called a video, to every DLNA renderer

Every load called itself `object.item.audioItem.musicTrack`, whatever was sent. A TV app that chooses its screen by that class put a
film on its music screen: it fetched the picture and never showed it. Now the class says what is sent.

- `Didl.item` has no default class and `CastControl.load` takes `picture`, so no caller can leave it out.
- On the phone the answer comes from the stream itself (`CastStreamServer.sendsPicture`): a film sent as sound by choice, or whose
  picture HLS cannot carry, is music. For a stream the home server makes, the item decides: its pillar, its id and its address
  (`pictureOf`), because a torrent or Jellyfin film travels as a podcast episode. A finished copy on the home server is played from
  an address that names nothing, so the route keeps what was known before (`PlayRoute.AudioStream.picture`) and it travels with
  the item to the player. The Pi asks its stream first when it sends HLS, and goes by the name, the id and the address
  when the stream cannot be read, and when it sends DASH.
- Neither the phone nor the Pi asks its stream for more than 3 s, because Stop and Next wait for a load. After that what the app
  knows of the item decides. The look goes on by itself, and the TV's own request waits for it.
- A picture is never sent under an `audio/` type, even when that is the only list the renderer names. A renderer that lists only
  sound is told of music, in a type it lists.

A slow TV took six to eight seconds to answer a load, about as long as we waited (8 s). A load now waits 20 s. Questions still wait
8 s. One tap also sent the same item twice, because the player loads when it is given an item and again when it is prepared. A
prepare of an item that is already under way now sends nothing, and a load that something newer replaced is dropped before it is sent.

Changing from AirPlay to DLNA on the same TV sent the item to the old connection first; the amendment below cures that.

## Amendment 2026-12-26: the connection first, the place kept, and an honest end

A TV app went silent or lost the place in ways that looked like its own faults. Most were ours, so nothing here is made for one app.

- **The connection is there before anything plays on it.** Changing devices sent the item to the old connection first, and choosing
  an item on a TV sent what the phone had loaded, then the item. `CastControlBridge.whileAnotherFollows` holds what was loaded until
  the chosen item comes. What was paused stays paused. The chosen item waits until the attempt ends, by a connection, a failure
  (`nearbyMiss`) or a newer choice, not for a time of its own; an attempt ends after 30 s at the latest and says so.
- **A stop is not an end.** An item counts as finished when the device stops within 10 s of its end: two polls of a second, one
  piece of up to 4 s and rounding. The end is where the sound we cut ends, or the length the device tells. With only a promised
  length a stop in the second half counts as the end, and with none every stop does, so nothing is stuck. Any other stop waits
  at its place, the queue does not move, and the app says so. That includes a stop made with the TV's own remote.
- **The place is the last one heard** (`NearbyPlace`), with at most a few seconds added. A TV says 0 between a load and its jump to
  the start, so a reading more than 3 s before the place asked for is not believed for the first 10 s. Letting go of a device,
  losing it or a stop keeps the place. An item that had finished has its end as its place and does not start on the phone.
- **A refused item is not a played one.** It waits at its place with its reason; it used to look ended, so it was marked and the queue
  went on without a word. Now (`DeviceTries`, `PlaybackEvent.RefusedThere`, `TvRefusals`) the queue goes on past it the way the phone
  does after a stream it gives up on, and says which item and why. It does so only when something has played in this connection and
  this is the first refusal in a row. The first item of a connection, or a second refusal in a row, waits: then it is the device.
  Auto-play next off and a sleep timer that stops after this item both hold.
- **A refused picture says what does work** when the model is known ("720p · VP9; it shows H.264 up to 1080p").
- **A film is not repackaged for a TV that cannot show its picture**, because the picture would only be dropped afterwards.
- **A relayed picture has a file ending** (`video/r0.mp4`). FFmpeg 6.1 and later refuse a piece of an HLS list without one, so a
  player built on it played the sound alone. The names without one are still answered, for a list a device already has.
- **AirPlay's first form names its session and the item** (`X-Apple-Session-ID`, `uuid`). UxPlay, and apps built on it, answer 400
  without them.
- **A receiver of AirPlay's first form that hangs up at the end of an item has finished it** (added the same day, seen on CastBay).
  UxPlay, and apps built on it, answer the first question after a film's end by closing the connection, as its public source
  says. Totum took that for a lost TV, so a queue stopped after one item. Closed within 2 s of the end by the TV's own last
  answer, the item is over; closed anywhere else, the TV is lost, as before. In a report: `poll failed: … so the item is over`.
- **A DLNA TV that never tells a place is counted by the phone's own clock** (found by the review of the same day). The standard lets
  a renderer leave its time out, and Totum reads that as 0. Its natural end then looked like a stop at the start, so the queue
  stood still. Once a TV has played for 10 s and its place has not moved at all, the place is where Totum asked it to start
  plus the time it has played. The same holds at once after a start or a jump to a later place when the TV goes on saying an
  earlier one that does not move, so the screen, and the place that is saved, never fall back to 0. After a jump a control tells
  the place it asked for until its next look; that is its own guess (`CastReading.isOwnGuess`), not the TV's word, so it does not
  count as a place that moved. A TV that starts to tell
  its place is believed from then on. An item heard to its end this way counts as played, so one refusal after it may be passed
  over; an item that stops at once does not. In a report: `so the phone's own clock counts` and `placeByOurClock=true`.
- **An item that finished on the TV does not start on the phone when the TV is let go.** The hand-over asks whether the item is over,
  not only whether it was to play.
- **A live stream there has a place and no length** (the same day). Without a length Totum took no reading at all, so it never
  knew that the stream played.
- **Two apps on one TV are two rows**, each with its own name; before, one hid the other because they share an address.

**One contract for every way to a TV.** `CastControlContract` (shared test code of `:core:cast`) holds what a person notices: the
place it starts at, a pause that stays, a pause by the TV's own remote, a seek, a real end, a refusal, a loss that keeps the place,
the same device chosen again after a loss or after letting go, the volume or an honest refusal, and a film that is called one. DLNA
(with and without a volume), AirPlay 1 and 2, Kodi, the browser page, the Chromecast helper and the choice between two protocols of
one device all run it against a stand-in, in the ordinary unit tests. `ControlsWithoutAContract` reads the compiled classes of
`:core:cast` and `:cli`, so a new `CastControl` without a contract run fails the build. What a control does not keep is in its
`gaps` with the reason, and goes red once it is cured. It found two faults, cured here: a pause made on the browser page reached the
deck only at its next look, and a DLNA TV that offers no volume was not said to have none.

**Not covered:** a load that fails within milliseconds, before the play command has arrived, is tried once more and then waits. The
contract stops at the lines the Chromecast helper reads and writes: the helper itself has its own tests, and a real Chromecast
is not in it. Only DLNA has a word for a film. A control in an Android module would not be seen by the class check; there is none.

**The browser page's gap is closed (26 Dec 2026).** A page that could not play an item wrote the reason to the log and told nobody. Now
it marks such an error, the item ends as failed with its reason, and waiting for a tap is told apart (`PageFailure`).

## Amendment (26 Dec 2026): a start place the device did not go to

**What happened.** Kodi's song player says PLAYING at 0:00 while it is still opening. The jump to the kept place was sent then, Kodi
answered it without an error and did not make it. The song played from the beginning. All six ways of sending sound that were tried on
the Kodi of Ubuntu and on Kodi for Android did this. On the phone it was worse: after 10 s the device's own place was believed, so 0:12
was written over a kept 5:00.

**The jump is made again, up to three times in all.** `RendererWatch` does it for every DLNA device and for Kodi's own protocol. It takes the
device's own word for it, after 2 s of playing: the device says a place, that place has moved since it plays, and it is more than 5 s
before the wanted one. A 0 that stays 0, a missing time, `NOT_IMPLEMENTED` and our own clock are no word, and then nothing is sent again.
Up to 15 s before the wanted place also counts as there when the device made at least half of the jump, because some land on the picture
before. A jump by a person, the next item and a stop end it.

**The kept place stays until the device gets there.** It ends when the device reaches it, when a person jumps, or when the device has played for
2 minutes from where it is. The Pi had this rule (`LoadingPlace`); the phone has the same one now (`NearbyPlace`), with the same
two minutes (`KEPT_PLACE_HOLDS_MS`). Until then the phone shows the kept place, and that is what is saved and told to an account. A jump
made by a person keeps the rule it had, 10 s.

**It is said.** After the third time: "⚠️ Kitchen started this from the beginning, it did not go to 5:00". On the phone it is the line on
the cast strip, on the Pi the notice of the device. It goes at the next jump.

**Not covered.** AirPlay is told its place in the load and has no such second try. No real TV has been tried.

## Amendment (27 Dec 2026): Wi-Fi binding under VPN, VPN search warning pop-up, and HLS subtitles

- **DLNA SSDP and UPnP HTTP bound to the active non-VPN Wi-Fi network.** On Android with a full-tunnel VPN (`0.0.0.0/0`), setting `MulticastSocket.networkInterface` alone was not enough: policy routing still sent unbound SSDP datagrams and UPnP HTTP requests into the VPN tunnel (`tun0`). `SsdpDiscovery` now takes a `bindSocket: (DatagramSocket) -> Unit` hook and `JdkUpnpHttp` takes an `openConnection: (URL) -> HttpURLConnection` hook (both with pure-JVM defaults). On Android, `WifiLanNetwork` binds SSDP sockets (`network.bindSocket`) and UPnP HTTP connections (`network.openConnection`) for both `AndroidNearbyScanner` and `NearbyCastSession`'s `DlnaControl` to the active `TRANSPORT_WIFI` + `NET_CAPABILITY_NOT_VPN` network, falling back cleanly when unavailable. `CastAddress.choose` also filters out VPN interface names (`tun`, `wg`, `ppp`, `tap`, `utun`, `ipsec`).
- **VPN warning pop-up before searching for devices.** `CastVpnCheck.isVpnActive` / `NearbyScanner.vpnActive` reports any active VPN (`TRANSPORT_VPN` or VPN interface name). Opening any device search (`PlayOnRow`, `TargetChips` `+ More`, `PlayOnSheetAction`, or `CastButton`) while VPN is active opens `VpnDeviceSearchWarningDialog` (`⚠️ VPN is on`) with **Search anyway** and **VPN settings** actions, gated once per open search by `VpnSearchWarningGate` so scan ticks never re-open it.
- **Subtitles carried on DLNA/AirPlay HLS streams.** `HlsPlaylist.master` emits `#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",…` and `SUBTITLES="subs"` on `#EXT-X-STREAM-INF`, marking the chosen subtitle language `DEFAULT=YES,AUTOSELECT=YES` via `CaptionPick` (propagated from `CastControlPlayer` on the phone and `ChromecastPlayer` on the Pi through `CastItem.defaultSubtitleLanguage`). `CastStreamServer` serves `subtitles/N.m3u8` (single-segment VOD playlist shared with `HlsRelay`) and `subtitles/N.vtt` (via `SubtitleFiles`), and `PublicCasts` allows `subtitles/N.m3u8` on `/cast-out`. A file handed to a DLNA renderer as it is carries no separate subtitle file: the renderer shows only what is inside the file.

## Amendment (28 Dec 2026): a file that is gone is not the device's fault

**What happened.** The next song of a queue was deleted from the phone while the one before it played on a TV. The phone knew after 0.1 s. CastBay
asked for it for about 21 s, and then the notice blamed the TV. Kodi gave up after 2 s and called that a normal stop, so the song was marked as
played and nobody was told.

**When the phone finds the file gone, it decides.** An item that has not begun is given up at once: the device is told to stop, the item is a
refused one and not a played one, and what the device says of it afterwards counts no more. Whether the queue goes on is the rule above, unchanged:
past the first refusal in a row, once something has played in this connection. The notice is "⏭️ … was passed over: its file is no longer on this
phone" and does not name the TV (`QueueNotice.FileIsGone`).

**An item that already plays goes on**, because the device has some of it and may have all. If it then stops short of its end, that is a refusal for
the same reason. If it gets to its end, it was played.

`CastStreamServer` tells it each time the file is asked for (`CastTvPort.fileGone`), of a converted stream and of an original alike, and only when the disk
says that the file is not there. Such an original is not sent another way when the device refuses it: every way reads the same file.

**Not covered:** a `content:` address, a Chromecast, the PC screen, and the Pi's own devices. There the device or its player gives up by itself, as before.

## Amendment (28 Dec 2026): one missed search does not take a device out of the list

A DLNA device that did not answer one search left the list at once, and a finger with it. Now it stays through two missed searches, in its place,
and goes at the third in a row (`KeptThroughMisses`). Any answer sets the count back to nothing. Only a search that was really made counts, and on another
network the old devices go at once. So a TV that is switched off stays for about 12 to 18 s longer. Listening for its goodbye is
[a todo](../todos/a-tv-that-says-goodbye-stays-in-the-list-for-a-while.md).

## Amendment (28 Dec 2026): place 0 at the end of an item is not its place

**What happened.** In a trial of the real-app tests a film ended on Kodi and "Back to phone" was pressed less than a second later. The phone played
the film from its beginning. While Kodi closes an item it says "playing" at place 0 for about half a second. The same answer just before the end was
told would have made the end look like a stop far from it, and the queue would have waited there (read in the code, not seen).

**When the last place was within 10 s of the item's end and the device says 0, the last place stays**, for three answers at most (`NearbyPlace`). As soon
as the device says any other place, it is believed. After three answers of 0 it is believed too, so the old place never sticks. A jump to 0 made in Totum,
"Mark as unplayed" and an item sent again count at once, because they set the place themselves. So does a jump made on the device earlier in the item.
An item without a known length is as before.

**What it costs.** Somebody who starts the item again on the device in its last 10 s sees the end for a second or two first.

**Not covered:** the Pi's own devices.
