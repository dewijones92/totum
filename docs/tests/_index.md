---
title: Testing
kind: reference
updated: 2026-12-04
---

# Testing

Testing pyramid: many fast JVM unit tests, fewer integration, few
instrumented/UI. **New behaviour lands with tests.** 492 JVM `*Test.kt` files and 82
instrumented ones, counted 2026-08-20 — the long-standing "~50 unit, ~5 instrumented" here was
an order of magnitude out.

## The gate (matches CI)

```bash
./gradlew detekt lint test koverVerify        # full local gate
./gradlew connectedDebugAndroidTest           # instrumented (device/emulator)
```

`koverVerify` covers `:core:*` / `:lib:*` **except** the kover-exempt adapters
`:core:database`, `:core:playback` and `:lib:ytdlp-chaquopy` (instrumented-verified instead).
`:core:cast` was exempt until its tests reached 75% and is now held by the gate: 63.8% on 2026-11-07
before the testing stretch, 87.5% after
([ADR 119](../adr/0119-cast-and-sound-code-shared-with-the-pi.md)).

## Batch A testing stretch (7 Nov 2026)

Code went first in Batch A and these tests came after, in one stretch. Every row is JVM unless it says otherwise.
"Seen failing" names the mutant that turned it red. Instrumented classes were compiled
(`:app:compileDebugAndroidTestKotlin`) and **not run**, because an emulator soak was running.

| Area | Where | What it proves |
|---|---|---|
| `:core:cast` at 87.5%, held by `koverVerify` | `:core:cast` `CastHttpServerTest` (real loopback sockets: CORS headers, HEAD, OPTIONS, a throwing handler is a 502, a taken port falls back), `LocalRangesTest`, `UpstreamTest` (range asked and answered, a 200 or 404 to a range is an error, the token goes only to the home host), `CastTimelineTest`, `StallsBeforeStepDownTest`, `TvVideosTest`, `CodecStringsTest`, `Fmp4AacTest`, `WebmLayoutTest` (a synthetic WebM: VP9, Opus, AV1, no cues, a bad codec), `CastStandInTest` | seen failing: the timeline's 30% floor, the stall window |
| One `VideoCodecFamily` | `:core:domain` `VideoCodecFamilyTest` | every codec string maps to one family; no prefix belongs to two; VP8 is known to the phone and unmeasured (never best, never refused) for a TV |
| Spoiler shield limits and titles | `:core:data` `SpoilerShieldLimitsTest`, `SpoilerTitlesTest`; `:app` `NextLineTest`, `PlayAttemptsShieldTest`; instrumented `SpoilerShieldSurfacesTest` | 25 titles a batch, the 3,000 cap, watched and revealed state, `FileShieldStore`; whatever the model says a shown title never names a result; the Next line, starting bar and refused tap go through the shield. Seen failing: batch size and cap |
| Transcript digest | `:core:data` `TranscriptTextTest` | question-shaped transcripts (matching blocks whole with neighbours, glimpses of the rest, within budget), `fit`, sentence-end cuts, `FileDigestStore`. Seen failing: neighbours set to zero |
| Morning job | `:core:data` `MorningRulesTest`, `ForYouPlaylistTest`; `:app` `FindPickTest` | `tidyForYou`, `tidyDigest`, `fallbackDigest`, the store and its file, `holdForDigest`, the playlist swap (seen failing when reversed), the finder with fakes |
| Ask sees the app | `:core:data` `AskStateWireTest`; `:app` `AskStateSourceTest`; `:cli` `JqSandboxTest`, `ServeRoutesErrorsTest` | the gzip frame and its bomb guard; the source over fake ports; the real jq sandbox script (seen failing with `-L`, library-path and tilde refusals removed) |
| Reports | `:app` `ReportSinkTest` (refused and unreachable sinks); instrumented `ReportDialogTest`, `SponsorRowTest` | the existing redactor, GitHub draft and sink tests were already thorough |
| ▶️ Play on… (ADR 169) | `:core:data` `PlayOnTest`; `:app` `TargetsRepositoryTest`, `DeviceMarksTest`; instrumented `PlayOnPickerTest`, `TargetChipsTest` | at home every listed device is offered switched off or on after this phone; away only this phone (a browser is not offered either); when the Pi stops answering after devices were listed or one was remembered, the row and the item menu say "🏠 Home devices unreachable", and say nothing for a phone that never had a device, or on mobile data with the Pi answering; every queue request tells the Pi the phone can read "starting" (a v0.1.911-shaped request without it is answered after the start, not after 1.5 s); a last used device that is not offered falls back to the phone with a worded reason and comes back at home; the choice survives a restart and leaving the Queue tab; one failed read keeps home, two end it; picking a sleeping device wakes it, an awake one and the phone do not; an item is marked with the device it plays on, else the phone, and nothing when only the phone is on offer. Instrumented, written and compiled; not run on a device from the builder (see the todo) |
| Pi plays everywhere (phone) | `:app` `RedirectEntryPointsTest`, `SendToTargetTest`; instrumented `TargetChipsTest` | six redirect entry points, `byYou = false` never redirected, send releases only after the target plays. Seen failing: `setPlaying(false)` removed, `byYou` guard removed |
| Pi plays everywhere (Pi) | `:cli` `TargetRoutesTest`, `TargetDecksTest`, `DeckStoreTest`, `MpvPlayerTest`, `ChromecastPlayerTest`, `CastBrainTest`, `FfmpegAudioEngineTest`, `PiCastTvsTest`, `ProcessedSoundEndToEndTest`, `StreamRelayTest` | the target routes, decks and their persistence; mpv's real command line and ffmpeg pipe against recording scripts; the Chromecast player and the casting brain it shares with the phone (manifest equal to the core's own build, relayed picture, processed segments from a real ffmpeg, live, cut positions); a real ffmpeg on a generated clip. Seen failing: mpv's `--`, the Chromecast picture guard, a play pushing a volume (`ChromecastPlayerTest`, `MpvPlayerTest`), a YouTube address handed to the TV raw (`ChromecastPlayerTest`). The relay (`StreamRelayTest` over a source that cuts a plain GET at 1000 bytes and serves only ranges; `:core:cast` `ChunkedUpstreamTest`, `LocalRangesTest`): the whole file, a seek, HEAD, 404/502, loopback for mpv and ffmpeg, a young URL asked again; ADR 165 (13 Nov 2026): a keeper beating a fake transport (silence due once a minute and not on every check, checks rate-limited, nothing while playing, a dropped link reopened with a 2/4/8-minute back-off that resets, a window incl. past midnight, a failed signal not retried at once; `KeepAwakeTest`, seen red with the keeper signalling while playing); the keep-awake settings (names or ids, windows, a bad window is all day, an unknown signal is silence; `KeepAwakeTest`); `busctl` command lines, 0-100 to 0-127 and back, a transport found by address among all bus objects, no transport / no Volume / a refused write is unavailable (`BluezTransportTest`); the speaker's own volume vs mpv's fallback, read-only refresh, the speaker's rounding, mpv put back to 100% (`SpeakerVolumeTest`, seen red with mpv left low); a kept link is not unlinked, a relink, the signal's command line (`BluezTest`, seen red with release still unlinking); the deck's slider routing, state fields, keeper beats and re-reads (`TargetDeckSpeakerTest`, seen red with the slider still going to mpv); decks warmed and beaten on a timer (`TargetDecksTest`); the two new state fields on the wire (`:core:data` `TargetStateWireTest`). **Not run against the real Soundmic or the Pi's BlueZ** (whether the transport exists at slider time, whether it takes an absolute Volume, whether mpv silence holds it awake); the volume rule (`TargetDeckTest`: a play sends none, only VOLUME does, an old saved 70 is never applied; `CastControlTest`: the wire carries no volume after a play, a stop with nothing loaded is not sent) |
| AI service allow-list over HTTP, serve wiring | `:cli` `AiToolAllowListTest`, `ServeEnvTest` | a caller asking beyond its row gets a 403, nothing runs and it is recorded as a failure (seen failing with the check removed); Jellyfin, filing and AI health from the environment |
| Jellyfin | `:core:data` `JellyfinClientTest`, `JellyfinItemTest`, `HomePiCallTest`; `:cli` `JellyfinRoutesTest`; `:app` `JellyfinItemsAreShownLikeVideosTest`, `HomeServerImagesTest`; instrumented `JellyfinScreenTest` | the client against a mock server, the emoji rule (this found a real bug, fixed), the Pi's browse, stream and poster routes, a Jellyfin item shown as a video with no follow mark, its year and poster (each seen failing first), the token on pictures from the home host only, the screen's trail, shared back, retry, paging and play |
| Lock screen and notification controls for the selected device (ADR 188) | JVM unit; instrumented | `:core:data` `TargetBarRulesTest` (`barDecision` and its four reasons); `:core:playback` `RemoteViewTest` (state mapping: ready, paused, buffering while it starts, empty, no previous or next, no length means no back or forward), `RemoteSeeksTest` (player seek to `RemoteCommand`: next, previous, a seek kept inside the item), `RemoteSessionPlanTest` (the open and close rules: started, ended, switched device, new item, update), `NotificationCardsTest` (the one-card rule for every combination of device shown, device playing, phone holding an item, phone playing; session id to card; distinct notification ids); `:app` `RemoteSessionFactsTest` (`TargetState` to facts through the shield, neighbours, status words, command to `TargetAction`), `RemoteSessionBridgeTest` (published while chosen and playing, gone when the phone is chosen, not for an idle device, commands reach the shown device, the screen-off read cadence and that a fresh screen read means no extra read), `TargetsRepositoryTest`; instrumented `RemoteTargetSessionTest` (a real second session: title, artist line, length, commands, next and back offered; the phone's player untouched; each lock-screen command reaches the Pi as the dock bar's action; notification id 1002 with the device's name and colour and the phone's 1001 unchanged; choosing the phone closes it; **one card at a time**: a paused phone item, a playing phone item with an idle device, both playing, both paused, a phone item alone and a device going away each leave exactly the expected notification id posted). Screenshots (`-e holdMs`): the notification shade with a device shown, with both playing, and with none. **Not run on a real TV, soundbar or lock screen** |
| Device bar on every tab and the lighter remote page (ADR 180) | `:core:data` `TargetBarRulesTest`; `:cli` `BluezTransportTest`, `KeepAwakeTest`, `BluezTest`, `LogOnChangeTest`, `CastDevicesTest`; instrumented `TargetBarAcrossTabsTest`, `RemoteQueueTest`, `TargetChipsTest` | `barFor` (the selected device only while it has something to show; idle, unlisted or the phone selected means the phone's bar), `TargetConnection` precedence (asleep, waking, reconnecting, problem, linked, ready), a glyph of its own per kind (seen red with Chromecast also 📺). Pi: the A2DP transport is found at `dev_MAC/sepN/fdN` and still at the older `dev_MAC/fdN` (seen red on the real layout: read, set and the speaker's own volume all "no A2DP transport"), a failed match logs the device's own bus lines; discovery and cast-target lines logged once per change; "Host is down" backs off up to an hour with one line and resets when seen (`KeepAwakeTest`); `Shell.runKeepingFailure` carries the text `run` hid. Instrumented: the device's bar replaces the phone's on Videos, Library and Queue and goes when the phone is chosen; names the device and its colour; play/pause, back 10, forward 30 (`SeekSteps`) and next reach the Pi; a tap opens the remote page; an idle chosen device leaves the phone's bar; the bar and the page agree on Play; the heading names the link state; the card is under half the screen and a queue row shows with it; Repeat, Sleep, silences, boost and colour are behind one Controls row; swatches are at least 48 dp; the queue heading counts; the volume line and its info reason; Stop is an icon; a chip has a dot, a long-press opens the colours and does not select, a scroll hint shows. Amended 2026-12-02 (the remote page's 🎯 jump, shared with the phone's): `:app` `RemotePlayingSpotTest` (the playing entry's list row is three items below the top and a group heading adds none, the spot's key is the list's own key for that entry, an item queued twice is told apart, no spot when the cursor is off the queue; seen red against a zero offset: `expected:<3> but was:<0>` at the first assertion), and instrumented `RemoteQueueTest` (from far down a long grouped queue the button brings the playing row on screen and the target is sent no action, works again after scrolling away, follows the target's new playing item after a poll, absent for an empty queue or no cursor; compiled, **not run on a device**). Screenshots (`-e shots 1`): `target-bar-videos-tab`, `target-bar-queue-tab`, `remote-page`, `remote-page-controls`, `target-chips`. **Not run on a real TV or soundbar** |
| 📡 A friend's Chromecast fetches home-only items from the home server by a link scoped to one cast session (ADR 182, amends ADR 90) | `:cli` `PublicCastsTest`, `CastOutEndToEndTest`, `HomeOnlySourcesTest`; `:core:cast` `PublicCastRouteTest`, `HomeLanProbeTest`, `HomeOnlyTest`, `HttpPublicCastApiTest`, `CastStreamServerOpenForTest`; `tools/cast-bench/standin/public-standin.sh` | the link: absolute https, 64 hex (256 bits), never alike, found by the hash of what was asked and compared in constant time; only the eleven kinds of file a session has are served, and a request with a live link in hand for `/screen`, `live.mpd`, `..`, an encoded dot, the inner `/c/` address, another route, a made-up, short, long or upper-case link, or any method but GET/HEAD is a 404 that never reaches the brain; the Range header reaches the brain; one session's link never reads another's; six hours to the millisecond, then 404 and the stream released (also by the minute sweep); revoking ends the link at once, once, and releases the stream only when no other link for the item is left; at most eight sessions, the oldest ended first; 20 misses in a minute from one client is 429 with `Retry-After` for that client only, a few mistakes a minute never; no log line holds a whole link or session id; the end line counts requests by kind and the bytes of a streamed reply as they are read; over real sockets: the manifest and its sound segments play (every reference resolves under `/cast-out/<link>/` on the public host), the gate answers 404 for `/`, `/screen`, `/lan-check`, the mint route and a made-up link, a CORS preflight answers the same for a real and a made-up link, ending the cast revokes, six hours kills it, the Pi's own LAN address answers `totum-home`; the mint route: a home copy, a Jellyfin stream (Jellyfin's own address, kept on the Pi) and a torrent (through `TOTUM_REWRITE`) map, any other host or path or id is refused with its reason and left to the phone, an unreadable or oversized request is 400, no public address configured says so. Phone: a home film from away gets the public link and the Chromecast's model, boost and length; on the home network, with the home network unknown, signed out, switched off, a YouTube stream, a refusing or silent or unreachable home server: the phone serves it and the home server is not asked; silence skipping is never asked; a second link for an item ends the first and ending the cast ends all; the probe asks the Pi's LAN address, keeps a verdict 20 s, says "not home" for no answer or a stranger's answer, and nothing when no address is known; the client sends the device token and the item to the token-gated route, reads the answer, and gives up on a 503, junk, an unreachable server and no home server. Seen failing (mutants): "expected:<404> but was:<200>" with the expiry check off (`a link expires after six hours`, `a link is dead after six hours`), with a revoked link left in the hash map (`ending a cast revokes its link at once, once`, and two more), and `screen expected:<404> but was:<200>` with the path allow-list off. The phone-side tests were first red as compile failures. **Not run on a real Chromecast, a phone, or the Pi's nginx**; run against a real local nginx and Shaka in Edge (ADR 182, Evidence) |
| 📡 Choosing the public cast route releases the phone's own serving of the item (ADR 182 amended 2026-11-28, later) | `:core:cast` `PublicRouteReleasesPhoneServingTest` (2) | after a home to away switch the item's phone-side silence timeline is gone, so the time-mapped player cannot map through stale cuts (red: `expected null, but was:<CastTimeline@…>`); the phone route releases nothing; `CastStreams` glue not run on a phone |
| 🖥️ A PC screen takes the home server's public cast link away from home (ADR 182 amended 2026-11-28) | `:core:cast` `PcScreenRouteTest` (7), `ScreenLoadCommandTest` (3); `tools/cast-bench/screen/public-screen.sh` | from a friend's house a home-only film on a PC screen gets the public link, with no model (a PC named like an LG must not get the LG's profile) and silence skipping off, and the page is told to use it as given (`"direct":true`); at home, with a YouTube stream, with the Pi refusing or silent, or with no route at all, it gets the phone's own address and no `direct`; nothing public and nothing the phone can serve is nothing; the log names who fetches (the PC's browser or the friend's Chromecast); the `load` JSON is one function shared by the phone and the Pi's browser target (the `direct` key is absent, not false); the bundled page still rewrites a phone address onto its own origin and honours `direct`. Seen failing first: `AssertionError: http://192.168.1.9:8765/c/phone-token/manifest.mpd` where the public link was expected, and `the page ignores a direct stream`. End to end on the real `screen.html` against the real gate in headless Edge: `MODE=phone` fails with `404 /cast-out/…` and Shaka error 1001 (the page rewrote the link), the default plays the 12 s film at 640x360 from the gate on another origin. **Not run on a phone, a PC at a friend's, or the Pi over the internet** |
| A cast relay never waits on a locked cache span (ADR 186, amended 2026-11-27) | `:core:playback` `BudgetedOpenTest`; instrumented `ARelayReadWaitsForNoLockedSpanTest` (a real `SimpleCache` with a span held, a fake upstream) | an open that answers is used and nothing else is tried; an open stuck in the cache with upstream never asked is given up on after the budget and read directly, and the late open is closed; a slow upstream is waited for, not asked twice; a failure is the call's failure; through the relay factory a held span is answered at once (under 2 s), through the blocking factory only after the budget. Seen red on the old `CachedUpstream` against the blocking cache: "the relay is still blocked on the locked span after 9002ms". **Not seen on a real TV** |
| One set of controls, boost under a picture, what each device is doing (ADR 180, amended 2026-11-27) | `:core:data` `TargetDockBarTest`, `TargetRulesTest`; instrumented `TargetBarAcrossTabsTest` | `dockBarFor` (remote on every tab but the Queue, nothing on the Queue tab, the phone's bar when nothing remote shows), `doingLine` (`▶️ title`, `⏸️ title`, `⏳ title`, `⚪ Idle`, an asleep device with a queue is idle), `stateLine` (2026-11-28: the same words with no title, whatever the title is), boost offered under a picture and skip silences not. Instrumented: no bar and no phone mini player on the Queue tab with the page's Play the only one; a chip's second line says `▶️ Playing` / `⏸️ Paused`, never the title; every chip in the Queue's row is the same height, give or take 2 px, even with a very long title (`aPlayingDevicesChipIsNoTallerThanAnIdleOnesHoweverLongItsTitle`, seen red against the title-on-the-chip build: `[126, 215, 126]` px); `HeaderSlidesAwayOnScrollTest`'s header-drag case now checks that under a quarter of the chip row is left visible (it was `assertIsNotDisplayed`, which a 3 px sliver of a now 50 dp phone chip trips); the Play on menu item still says `▶️ Episode one` while the row's chip says `▶️ Playing`. Screenshots (`-e shots 1`): `target-bar-queue-tab`, `target-chips-doing`, `target-chips-long-title` |
| A wake that failed does not outlive the start that played; a soundbar knows its length (ADRs 158 and 152, amended 2026-11-27) | `:cli` `TargetDeckStartTest`, `MpvPlayerTest`; `server/systemd/totum_tv_arp_test.py` | a WAKE that finished after the PLAY was accepted left its problem on a playing deck (seen red: `the wake failed, then the start played: ❌ LG soundbar didn't wake expected null`); a problem about the item itself survives the next item playing; a processed item reports ffprobe's length (seen red: `expected:<5400000> but was:<null>`), an unknown length stays unknown; the ARP script pins every `name=address@mac`, skips entries without one and says why, falls back to eth0, fails on an `ip` failure |
| 🔈 A speaker's sink is checked before a start and while playing (ADR 214, 2026-12-04) | `:cli` `TargetDeckSpeakerLinkTest`, `MpvPlayerTest`, `BluezTest` | a play after a pause relinks a dropped speaker and restarts at the saved place, and leaves a present sink alone; a speaker that will not return is not connected and plays nothing; a sink missing on two looks while playing is lost, one is not; mpv's audio-output failure (typed `audioOutputFailed`) is retried once after a relink, not for other failures or long after a start; `BluezLink.presence` is the pulse sink, Present / Gone / Unknown, and a pactl that fails or times out is Unknown (`BluezTest`). The link double says connected while its sink is missing. The 2026-12-04 amendment adds `TargetDeckSinkProbeTest` (5: a failing pactl before a play, or on the watch however often, is not a gone speaker; a sink pactl lists as missing still is; a pactl that hangs on the watch does not hold the deck's lock; a look taken before an item was restarted does not count against the new start) and `TroubleWordsParityTest` (2: a speaker that never linked and one lost while playing give the same state and the sentence in the phone's `strings.xml`; the TV, Chromecast and browser words are unchanged). Seen failing first against the old code: `still playing: 🔌 LG soundbar was switched off or went out of range`, `it still plays`, `the deck answered while pactl was hanging`, `expected:<NOT_CONNECTED> but was:<SWITCHED_OFF>` (4 tests), `expected:<...it['s off or out of range]> but was:<...it[ isn't connected (off or out of range)]>` (2); the restart test hangs on the old code (the deck's lock is held by the probe) and is now bounded by a timeout. NOT covered: the real LG bar and real `pactl`/`bluetoothctl` timing (no device run) |
| A crossover with nothing casting is quiet (ADR 164, amended 2026-11-27) | `:core:playback` `RemoteEndWatchTest` | no "on the TV" line while nothing casts, nor after a cast ends; one while a cast is active (seen red: `[a -> b on the TV: Totum never saw a play there, …]`) |
| Captions from a cast the Pi makes; a speaker's Bluetooth link is logged (ADR 191) | `:core:cast` `CaptionPickTest`, `TvSubtitlesTest`; `:cli` `ChromecastPlayerTest`, `CastWireTest`, `TargetDeckStartTest`, `MpvPlayerTest`, `LinkQualityTest`; `server/totum-cli/chromecast_helper_test.py`; `server/systemd/totum_bt_link_test.py` | the language rule (exact over regional, never another language, codes normalised like the phone's), the tracks the TV can read; tracks listed after the load are matched and switched on, off is sent only when something shows, a language nobody offers switches captions off, the right track already showing sends nothing; the helper's `tracks` event once per change and its `captions` command; the deck tells every starting item the choice, a choice from the phone persists across items and a restart; the link line counts underruns once from mpv's log, names the host sample's age and says STALE or what to check, and counts drops and reconnects. Written new, so first red as compile failures. **Not seen on a real TV or soundbar** |
| 🎞️ A running Jellyfin app is a target; it takes only Jellyfin items (ADR 187) | `:core:data` `TargetPlaysTest`; `:cli` `JellyfinClientTargetTest` (a fake Jellyfin on a local server, `FakeJellyfinSessions`), `TargetDeckJellyfinOnlyTest`; `:app` `TargetsRepositoryTest` | PlayNow with the item id and start ticks and the key only in the header, never in a log line; a YouTube item refused before anything is sent; a closed app asleep and "switch it on"; position, length and volume from the session; an item over, another item playing, never started within 20 s, three missed looks and a closed app each ending the item or losing the target; pause, resume, seek, volume and stop as the app's own commands; the clients setting; the live idle session shape and a synthetic playing one (`cli/src/test/resources/jellyfin-sessions/`); the deck refusing non-Jellyfin items and keeping the Jellyfin ones of a mix; the phone playing a mixed batch itself; older Pi without `plays` reads as anything. Not run against a real Jellyfin client. |
| 🔊 Home Assistant's adapter against the real target routes (ADR 155) | `tools/handoff/hermes-audio/test_audio_ctl.py`, `test_audio_ctl_contract.py`; `:cli` `HermesAdapterContractTest` | the adapter's requests (golden `adapter-requests.json`) accepted by the real `TargetRoutes` and decks, the answers (golden `targets-*.json`, regenerated with `TOTUM_REGEN_FIXTURES=1`) read by the adapter's `/status` and `/stop`; the adapter's requests say `understandsStarting` (seen red first). Not run against a real speaker. |
| 🧭 A header slides away on scrolling down and returns on scrolling up (ADR 198) | `:app` JVM `HeaderScrollTest`; instrumented `HeaderSlidesAwayOnScrollTest` (swipes start under the list's own top, so they work at 320x640@160 and 1080x1920@480; also a drag on the header itself) | JVM: the header height is consumed before the list moves, any scroll up gives it back first, a leaving piece stops counting, fixed headers never move (red with the consumption off: "expected:<-100.0> but was:<0.0>"); instrumented: a plain header, and the Queue tab through `AppShell`, gain the header height on scrolling down, lose the device chip, and are back in full on scrolling up; TalkBack is covered by the pure rule only |
| One device picker per screen; the Queue header keeps Search on a line with another action (ADR 169, ADR 66) | instrumented | `TheQueueTabSpendsItsHeightOnTheListTest` (the shell row is on every tab but the Queue and the choice crosses tabs; Search never alone and two lines at 411 dp; both seen red on the old header), `TargetChipsTest` (a sleeping device picked from ➕ Play on… is woken, one switched on by hand is not and says so, the browser address is reachable with no device listed) |
| A player error with no recovery (ADR 157) | `:core:playback` `PlaybackProblemTest`; `:app` `AnUnplayableVideoSaysWhyTest`; instrumented `AnUnplayableVideoSaysWhyWordsTest` | the emulator's own error message becomes "HEVC 10-bit", every decoder error name, the codec words; the queue tells the user and offers Listen only for a picture problem on an item with sound; the wording |
| Software FFmpeg audio decoding for Dolby/DTS (ADR 200) | `:core:playback` `AudioDecoderRoutingTest` (7 JVM cases) | `audio/ac3`, `audio/eac3`, `audio/eac3-joc`, `audio/vnd.dts`, `audio/vnd.dts.hd`, `audio/true-hd` are withheld from `MediaCodec` when FFmpeg supports them; AAC/Opus/MP3/Vorbis/FLAC and video stay on `MediaCodec`; unavailable FFmpeg (including the real `FfmpegLibrary` on JVM without native libs) and secure/tunneled requests fall back to `MediaCodec`; `ffmpeg*` decoder names classify as `ffmpeg`. Two cases seen failing first against the pass-through stub. **Not run on a physical Pixel 7 with a real E-AC-3 Atmos MKV** |
| 📺 DLNA and AirPlay devices are controls behind the one cast player (ADR 174) | `:core:cast` `HlsPlaylistTest`, `CastStreamServerTest`, `UpnpTest`, `DlnaControlTest` (the last two moved from `:cli` by ADR 201; this row said `:cli` until 2026-12-02); `:cli` `CastDevicesTest`, `ChromecastPlayerTest`, `CommandParsingTest`; `server/totum-cli/airplay_helper_test.py`; `tools/cast-bench/discover_dlna_test.py` | the HLS playlist lists the very segments the DASH manifest names, closed, last one the remainder, none for an item with no length, sound only for a device that takes no picture (ADR 175 added the picture), never for a live manifest; SOAP envelopes escape, an answer is read as its outputs, a refusal is a fault with its UPnP code, a hostile description is refused, DIDL escapes; against a fake renderer over real HTTP: reachable from its description, sink and volume read, a load is Stop then SetAVTransportURI (DIDL naming the format the renderer advertised) then Play, **a play never sets a volume**, position and length are the renderer's own, a start place is sought once it plays, pause/resume/seek/stop/volume go as its actions, an item that played then stopped ends once and not failed, an error or a never-started item fails, a refused load fails, three missed polls lose the renderer once, 300 items cost three actions each and read nothing ahead; one name in several env lists is one device, order and first-reachable, a switch stops the old protocol, DLNA/AirPlay devices are kinds an old phone reads (and a new kind is shown unreadable), pairing runs the helper with the credentials file; the AirPlay helper's commands, a stop that is not a finish, a pairing failure naming the fix, no volume ever forwarded, credentials mode 600 and never printed; a whole `pair()` against pyatv's own AirPlay 2 pair-setup server, and the client SRP session built from a PIN, which fail on the srptools 2.0.0 that broke pairing on the Pi (2026-11-28; the pins are in `server/totum-cli/requirements.txt`, installed by CI and run again at image build); pyatv's real `play_url` against an LG-style video v2 only receiver (404 for `/play` and `/playback-info`, 501 for any `PUT`, a type-130 remote-control stream, `POST /command`, `itemPlayedToEnd` on the event channel): our URL arrives in `insertPlayQueueItem` (streaming, with the start place) then `setProperty` and `setRate 1.0`, no `/play` and no `PUT` is sent, the helper reports the item finished and names `route=video-v2`, and the LG's features read exactly; it fails with the LG's own `501 Not Implemented` on unpatched pyatv 0.18.0 (Python 3.12 and 3.14) and guards the two upstream patches in `server/totum-cli/patches/` (CI applies them after its install, and so does the image build). Run on this laptop against gmrender-resurrect (DLNA) and a v1 AirPlay stand-in: see ADR 174. Not run: the real LG, Kodi, any real DLNA renderer |
| 🖼️ DLNA, AirPlay and Kodi carry the picture over HLS, and Kodi has its own control (ADR 175) | `:core:cast` `SidxTest`, `CastFormatTest`, `HlsPlaylistTest`, `CastStreamServerHlsPictureTest`; `:cli` `KodiControlTest` (with `FakeKodi`), `CastDevicesTest`, `ChromecastPlayerTest`; `server/totum-cli/airplay_helper_test.py` | the `sidx` read as one segment per fragment, version 0 and 1, a hierarchical one refused; HLS drops VP9 from a screen, assumes H.264 for none, carries MP4 and not WebM; a master of picture and processed sound for an MKV, an MP4, a fragmented MP4 by byte range (each range served as the file's own bytes), one at an address probed and relayed, a ladder with no VP9 rung, none of it for a picture the device cannot show (the same address is then sound only, the video rendition 404), a sound-only item has no master; every Kodi request body (`Player.Open` never resuming, `PlayPause` with an explicit state, `Seek` as a time, `Stop`, `SetVolume` for the slider only, a load never writes a volume), the sign-in a Basic header read at each call and in no log or address, a refused sign-in or a missing file not reachable, a Kodi that is not running not reachable, end/fail/lost verdicts as for DLNA, 300 items cost one open each; a DLNA sink that lists sound only is sent sound only; Kodi before DLNA in one device, the host without its port, the helper's `video` in its ready event. Run on this laptop: ffmpeg's HLS demuxer, gmrender-resurrect in Docker, a Kodi JSON-RPC stand-in and a v1 AirPlay stand-in take the picture and sound end to end: see ADR 175. Not run: the real Kodi, the LG, any real DLNA renderer |
| 🎞️ Kodi is sent VP9 and AV1 pictures cut from the file, and no other target changes (ADR 205, 3 Dec 2026) | `:core:cast` `MkvRemuxTest`, `Mp4RemuxTest`, `CastStreamServerHlsPictureTest`, `CastFormatTest`; `:cli` `KodiControlTest` (fixtures `core/cast/src/test/resources/cast/{vp9,av1}-320x180.{webm,mkv,mp4}`, made with ffmpeg, 4 keyframes a second apart) | a VP9 WebM with no CodecPrivate (its `vpcC` built from the Colour element or the defaults), an AV1 MKV (the file's own `av1C`), a VP9 MP4 and an AV1 MP4 are cut into one segment per keyframe with every frame kept; a Kodi session over `HLS_FFMPEG` gets a master with `CODECS="vp09.` or `av01.`, an init segment holding the config box and `moof` segments, for a file and for an address; a screen without AV1 is refused AV1 and keeps VP9; the same files at an address stay sound only over plain HLS and over DASH (the old refusal: `refused` set, no `hls-video` playlist); `HLS_FFMPEG` ranks a YouTube ladder as HLS does; `KodiControl` states `HLS_FFMPEG` (also with `dashWhenAble` false) and a screen of AVC, HEVC, VP9 and AV1. **Seen red:** `MkvRemuxTest.kt:21` and `Mp4RemuxTest.kt:23` threw `UnreadableLayout` (four tests), `CastStreamServerHlsPictureTest.kt:166`, `:188` and `:226`, `CastFormatTest.kt:73`, `KodiControlTest.kt:63` and `:78`. The "stay sound only" test was first written against a file on this machine, where the old code repackages instead of refusing, so it failed for the wrong reason (`:207`) and was rewritten against an address; it guards unchanged behaviour and passes on the old code. **Not covered:** Kodi playing it on the Fire Stick (re-run `pi-cast-matrix.py` for `kodi` after a Pi deploy) |
| 🎲 The random-starts tick of a shuffle is remembered across restarts and in the backup (3 Dec 2026) | `:app` `PlacementChooserTest`, `PreferenceBackupTest`; instrumented `PlacementChoiceTest`, `PlayPlacementPreferenceTest`, `ShuffleAllActionTest` | ticked and unticked, written only by a dialog that offers it (a plain ask and Cancel leave it), round-trips the backup, an older backup or an unreadable value leaves it unticked; the session-only `LastShuffleChoice` is gone. **Seen red:** `PlacementChooserTest.kt:186` and `PreferenceBackupTest.kt:122` failed on their assertions. The instrumented tests are compiled here and run in CI |
| 📋 A hand-picked quality above the network cap plays and logs why it is allowed (ADR 194, 3 Dec 2026) | `:app` `ChoicesSurviveTheNextVideoTest` | the pick plays whatever the cap, one line says `hand-picked 1080p above the network cap 360p; allowed, a hand pick is deliberate`, and a pick within the cap or with no cap says nothing about a cap. **Seen red:** `ChoicesSurviveTheNextVideoTest.kt:143` (no such log line) |
| ⏻ A device comes on and goes off through one seam; the LG over webOS, Kodi started over adb (ADR 177) | `:cli` `SteppedPowerWolTest`, `KodiStartTest`, `KodiStartThenPlayTest`, `DevicePowersTest`, `WebOsTvTest`, `PinnedTrustTest`, `WebOsPairingTest`, `TargetDeckPowerOffTest`, `WakeThenPlayTest`, `CommandParsingTest` (stand-ins `FakeSsapServer` on MockWebServer, `FakeAdb`); `:core:data` `PlayOnTest`; `:app` `TargetsRepositoryTest` | the wake packets, the resend, the 25 s timeout and its words (as `TvWakeTest` had them); an adb wake key sent only to a stick that is asleep or dozing, Kodi started after it and again every 20 s up to a minute, "🔌 Starting Kodi on the Fire Stick…" while it starts and "❌ Kodi didn't start" if it never does, nothing sent when Kodi already answers or adb cannot connect; the panel is on only for `Active` (standby and suspend are off), an unpaired or key-refused TV is not hammered, a TV that closes the socket on turn-off has been switched off, the signed manifest falls back to the unsigned; the PIN pairing (typed, handed over with `--pin`, wrong, none in time) stores a 600 key and the client key is in no printed or logged line; ⏻ Switch off stops, hands back, then switches off, refuses and says so when it cannot; a sleep timer switches off only when asked, after the volume is back; the picker says "picking it starts it". No test touches the real LG or Fire Stick |
| 🖥️ A browser is a target; Play on… says how a device comes on (ADR 170) | `:core:cast` `ScreenOnThePiTest`; `:cli` `BrowserControlTest`, `BrowserSourceTest`, `BrowserServingTest`, `BluezTest`, `TargetDeckSpeakerTest`; `:core:data` `PlayOnTest`, `TargetStateWireTest`, `TargetRulesTest`; `:app` `TargetsRepositoryTest`, `DeviceMarksTest`, `DeviceColourRuleTest`; instrumented `PlayOnPickerTest`, `DeviceColourSurfacesTest` | the Pi serves the real page at the bare address of its cast port with its host marked, and needs no key there while the phone's page still does; a browser that says hello is a `BROWSER` target at once, renamed in place, told apart from another of the same name, never listed without a cast address, and capped at 32; a load reaches the page numbered with manifest, place and title, the page's reports are the reading, a report about the item before is ignored, an end is told once, pause/seek/volume/stop and the page's own seek bar go in the page's vocabulary, a browser is reachable only if heard in the last 10 s and a silent one is lost once; the page's own volume is the browser's volume (not overwritten for 2.5 s after the Pi set one, and read from a report about an older load); a goodbye reports the page closed after a 1.5 s grace that a reload's hello cancels, a replaced tab's goodbye is ignored; a browser unheard for ten minutes is forgotten with its listener and its deck; of two tabs with one id the newer wins and the older is answered 409; ids the server makes are 128 random bits; a seek for an unknown id is answered as for a real one; a log line keeps an address only up to its question mark; a browser is never handed an address that carries a key, a TV still is; a browser's lost connection says "was closed", a TV's "was switched off"; the address to type travels with `GET /targets`, is shown only at home and gone when the Pi stops giving it; a speaker switched on by hand is flagged, reads as off while its sink is missing, says "🔌 Off · switch it on by hand" and is never sent a wake; every surface reads a device's colour through `TargetColours.of` (source rule) and a device met first in a queue answer is painted at once. Amended 2026-11-14, each seen red first (the cli-side ones by neutering the behaviour, since new-API tests are first compile failures): old-phone answer, browser not offered away, unreachable line, tabs, goodbye, ids, eviction, log redaction, the key refusal, the volume read and the closed wording. Seen red against stubs for the by-hand, hint and colour behaviours (new-API tests were first red as compile failures). Instrumented: `PlayOnPickerTest`, `DeviceColourSurfacesTest`, `TargetChipsTest` and `RemoteQueueTest` run on totum-api35 at 320x640 @ 160 dpi and at 1080x2400 @ 420 dpi, 15 of 15 each; `PlayOnPickerTest` waited on the repository's asynchronous `selected` flow and the stored choice only after a WAKE had been sent, which failed 5 runs in 20 on a loaded 320x640 emulator (CI's `expected:<lg-tv> but was:<null>`) and now waits for both. Not covered: Silk on a real Fire Stick, the real Pi, the browser page away from home (not built) |
| Targets client | `:core:data` `TargetsClientTest` | the three calls, the token, refusals keep their words |

**Not covered, with the reason:** every Compose and device check in the todos' "still owed" lists (needs a device); `AppContainer`'s
real wiring of the Ask state supplies and `appTaste` (they read the whole container); `metadataFor` (private to the Media3
controller); a source scan proving every surface reads the spoiler seam; the real Pi (nginx, the rebuilt AI image, a real
Chromecast, a real Jellyfin).

## Batch A testing stretch, second pass (14 Nov 2026)

The first stretch left features built with tests missing or partial. This pass wrote them, JVM first. "Mutated" means
the named change was made to the code, the test run, and a test went red; each mutant was then put back. Several
mutants were run together, so a red is attributed by its test's name, and where a mutant could be masked by another it
was run alone. Anything that scales (the queue, groups, resume, downloads) also has a case at the size of Dewi's real
state (about 5,800 queue items, 1,600 subscriptions, 500 downloads, 1,200 progress records) built from synthetic data.

| Area | Where | What it proves, and what turned it red |
|---|---|---|
| A live stream that has not started | `:core:video` `LiveWaitScheduleTest`; `:lib:innertube` `UpcomingLiveParserTest`; `:app` `LiveStartWatcherTest` | the 2/5/10 minute steps, the floor and ceiling before a start, give-up at exactly six hours, the six hour limit; the parser's offline, microformat and wording branches; the watcher waits once per video, only for an upcoming tap, notifies once, gives up and clears, a recording is marked ended. Mutated: `QUICK_CHECKS`, `>=` to `>` on the give-up, `<=` to `<` on the six hour limit, the 15 minute ceiling, the 30 second floor, each parser branch, the one-wait guard, the far-event guard, the upcoming-only guard, the give-up notice and clear, the recording branch |
| The codec beside every quality | `:core:domain` `QualityLabelTest`; `:core:video` `TheQualityMenuNamesTheCodecTest`; `:app` `DownloadChooserQualityForTest`; `:core:data` `ADownloadSkipsCodecsThePhoneCannotPlayTest` | both ladders name the winning codec, `qualityFor` honours the cap, the yt-dlp selector for every mix of avoid list, cap, language and sound-only. Mutated: each label, the cap, the height the avoid list is asked for, the sound-only branch |
| The mini player's modes | `:app` `ActiveModesTest`; instrumented `ActiveModesRowTest` | order, Explore hidden under the kid lock, the speed tolerance; the row follows the flow and a tap opens the player. Mutated: the kid-lock test on Explore, the tolerance |
| Channel and group lists | `:app` `ChannelTabsReloadTest`, `FileGroupNewsStoreTest`; `:core:data` `GroupFeedKeptListsTest` | the five minute rule for videos, shorts and playlists and a failed refresh keeping the list; kept group lists across a restart (300 channels of 15 videos). Mutated: the five minutes, the error and keep branches, the carried rows, the member filter |
| Repeat one, artists, Pi files, Start again | `:app` `RepeatOneRuleTest`, `StartingAGroupEndsRepeatOneTest`, `ArtistLookupTest`, `QueueAutoDownloaderAtHomeTest`, `QueueGroupIdsTest` | a group started by you ends repeat one (kid lock and the Shorts reel included); where an artist comes from and one read per album (300 albums); an item at home is never fetched (5,857 queued); the ids Start again walks. Mutated: the by-you default, the kid-lock and mode branches, the album order and cache, the at-home branch, both copy-on-Wi-Fi defaults |
| Resume from the account | `:app` `AccountResumeCarriesOnTest` | ahead and newer carries on and is adopted; behind, noise, finished, the 10% floor, already acted on do not (1,207 positions). Mutated: the finished guard and the carried-on result |
| Cast progress and end | `:core:playback` `RemoteEndWatchTest`, `RemoteEndTest`, `CastHandoffTest`, `SpuriousEndTest`; `:app` `GaplessArmerOnACastTest` | the end of an item on the TV, seeded from the stand-in; the hand-back; the 75 second arming window on a cast. Mutated: the five second near-end, the playing guard, the same-item guard, the stand-in, the armed reset, `itemFor`, both spurious-end bounds, the cast branch of `due` |
| Cast: picture, rung, step down | `:core:cast` `CastPictureVerdictTest`, `CastBestRungOnlyTest`, `CastVolumeTest`; `:core:domain` `CastScreenCodecCapsTest` | the picture verdict and its reason; one best rung at its own address and stepping down a height at a time; the LG caps; TV volume maths. Mutated: both verdict branches, `nextLowerHeight`, the volume clamp and rounding, the LG cap |
| Drop reasons and the flight recorder | `:app` `CastCodesTest`; `:lib:common` `BreadcrumbsKeptLaneTest`, `SavingTheTrailTest`; instrumented `FlightRecorderTest` | named cast codes; the longer-kept lane (cap 1,000, routing; the `uploads` and `queue` tags are kept since 2026-11-20); the recorder hand-off. Mutated: the kept cap and routing, the silent failure, a suspension reason |
| TV volume | `:app` `VideoGestureTvVolumeTest`; instrumented `CastVolumeRowTest` | the drag drives the TV and is judged by where it began; the strip's readout, mute and slider. Mutated: the call to the TV |
| PC screen, two phones | `tools/crashlog-server/tests/test_screen_phones.py` (28); `:app` `ScreenAnnouncerStateTest` | the decision table, ordering, escaping, the eight-phone cap, legacy and unknown ids; what the phone announces and when. Mutated: the announced playing flag, the title, the muted guard |
| Also, from the "if time remains" list | `:app` `MobileDataMeterTest`, `MeteredAudioSwitchOverLimitTest`, `DriveBackupCheckTest`, `SettingsRegistryTest`; `:core:data` `ApkCheckTest`, `WhatsNewTest`; `:core:domain` `TransferTest`; instrumented `TransferTextTest` | the data counter and the limit, the weekly backup read (and that it never restores), every `judgeApk` refusal, the what's-new lines, the transfer words, every settings row anchored |

Run as: `./gradlew :core:video:test :lib:innertube:test :core:domain:test :core:cast:test :core:data:test
:core:playback:testDebugUnitTest :lib:common:test :app:testDebugUnitTest` and `python3 -m unittest discover -s tools/crashlog-server/tests`
(the last needs the server's web framework installed, or stubbed as it was here). Instrumented classes (`FlightRecorderTest`, `CastVolumeRowTest`, `ActiveModesRowTest`, `TransferTextTest`: 30 tests) were run
with `am instrument -e class ...` on `totum-api35` on 14 Nov 2026, once at the default size and once at 320x640 at 160, all green,
and again against a build with eight changes made (the flight recorder's cooldown, prune and size budget, the strip's mute and
slider, the mode row's empty check and tap, the upload verb): ten tests went red, every change was caught. The emulator was put
back to its own size and density and the unmutated build reinstalled.

**Owed after this pass:** `activeModesFor` and the `PlaybackContext` bundle (need the container and a `Bundle`),
`saveProgress`/`standInFor`/`announceEnd` and `TimeMappedCastPlayer` (need a `MediaController`), `CastStepDownWatch` and
`CastStreams.stepDown` (a `Handler` and a `Player`), `rememberRemoveWithUndo` and `startAgain` (composables over a
snackbar), `AppUpdateInstaller` and the install of a re-signed APK, the Pi upload routes, the send-report tile, the
artist repair in `SharedMetadataRepair` and the parser's album-track artist, the backup row text, and every device check
named in the todos.

## Where coverage lives

| Area | Kind | Notes |
|---|---|---|
| Spoiler shield: the result-word, hype-word, score and initials rules; `decide` (kept, rewritten, neutral on a spoiling rewrite, an invented rewrite, a long rewrite); the shield (hidden at once, asked once, retry after 10 minutes, no verdict stays hidden, persistence, switching off); `ItemShield`/`NoShield` | JVM | `:core:data` `SpoilerRulesTest`, `SpoilerShieldTest`; `:core:domain` `ItemShieldTest`. More below, in the Batch A testing stretch table. Owed: Compose rows, sheet actions, `metadataFor` ([ADR 141](../adr/0141-a-spoiler-shield-hides-results-in-titles-pictures-and-lengths.md)) |
| AI job client (post, poll, token, a bad poll retried, a misshapen answer is a failure) and the Pi's AI task routes (each task's prompt caller and tools allowed by the AI service, the checks applied after the model, a failing model fails the job, an unknown task is 404) | JVM | `:core:data` `HttpAiJobsTest`; `:cli` `HomeAiTasksTest` |
| Transcript digest: blocks and stamps, thinning, chapter and TL;DR tidying, snapping to real lines, moments confirmed against the transcript, the cache, a long transcript choosing blocks for a question | JVM | `:core:data` `DigestRulesTest`, `DigestServiceTest` ([ADR 142](../adr/0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md)) |
| Morning job: the run (digest with hidden titles, plain lines when the Pi is down, nothing new, picks found and replaced, a failure's reason), the inbox cap and age, starred and liked in `tasteOf`, the 07:30 delay | JVM | `:core:data` `MorningRunTest`, `TasteOfTest`; `:app` `MorningWorkerTest` ([ADR 143](../adr/0143-for-you-and-the-morning-digest-are-one-morning-job.md)) |
| Out-of-date banner: numeric version compare, dev builds never ask, failed lookup keeps the verdict; banner on every tab | JVM + instrumented | `:core:data` `AppUpdateCheckTest` (10); `:app` `OutOfDateBannerTest` (2) |
| Set today's alarm from the page: idle/unscheduled/after-rung days, refusals; chips turn the alarm on; cancel | JVM + instrumented | `:lib:dailyalarms` `DailyAlarmMachineTest` (5 new, observed failing on a stub first); `:app` `DailyAlarmControllerTest` (2 new: no question when switched on mid-morning, a gone time leaves it off), `SetTodayFromThePageTest` (4) |
| Downloads clean-up: the four groups and their boundaries, dates kept and stamped, migration dates old rows, review ticks, delete dequeues | JVM + instrumented | `:core:domain` `DownloadCleanupTest` (10, observed failing on a stub first); `:app` `CleanupSuggestionsTest` (3, the two delete cases observed failing with the dequeue removed), `CleanupCardsTest` (4); `:core:database` `DownloadDatesTest` (5) |
| Shuffle all: every page, Shorts on request, failing/repeating pages, both pillars, one queue group | JVM + instrumented | `:core:data` `WholeSourceTest` (6); `:app` `AppSourcePagesTest` (3), `ShuffleAllActionTest` (3), `GroupChipShuffleTest` (1); queue groups shuffle and play `QueueGroupPlaybackTest` (4), `GroupHeaderShufflePlayTest` (4); report listing window `ListedAroundTest` (3) |
| A channel's Live tab (ADR 178): a real Live response parsed, a channel with none answering with another tab (Home, Videos) lists no streams, the continuation, a tab list read from a Videos page decides whether streams are asked for in both directions; the tab appears only with streams, is asked after Videos, pages and refreshes; Shuffle all walks lives unasked after the uploads, a handle resolved once, no podcast request | JVM unit (new behaviour, written with the feature) | `:lib:innertube` `HttpYouTubeChannelStreamsTest` (9); `:core:data` `WholeSourceTest` (4 new); `:app` `AppSourcePagesTest` (3 new), `ChannelTabsReloadTest` (6 new) |
| 📥 Yours in search (ADR 183): matching across phone, home and Jellyfin, one row per thing with its places, a Jellyfin film merged into its home file only by title and year (and an episode by series and code), order, the empty case, the Pi unreachable or slow (phone matches first, then the note), an old Pi, no Jellyfin, not signed in, 600 + 400 items capped and quick; the Pi's search route and the client | JVM unit | `:core:data` `YoursSearchSourceTest` (23), `JellyfinClientTest` (2 new); `:cli` `JellyfinRoutesTest` (4 new, three seen failing first); `:app` `YoursSearchTest` (8: the tab first and the default, hidden when empty or searching, kept for a note, the streamed section, play through the queue). Task N (series): a series row from the Pi with its poster, ordered among the Jellyfin rows, not listed from a Pi that gave no echo, an older Pi that returns no series (`YoursSearchSourceTest`, two seen failing first); the search asks for `Movie,Series,Episode` (`JellyfinRoutesTest`, seen failing first) |
| 🎞️ A Jellyfin episode carries on through its series however it is started (ADR 154 amendment): the whole series in order as one group starting at the tapped episode, found by one search or by walking the top level on an old Pi, a film or an unknown series or an episode the listing lacks plays alone; the queue does it for any way in, not for a group, an item already in a group, the app's own moves, back/forward or with no network | JVM unit | `:core:data` `JellyfinSeriesRunTest` (3 seen failing first), `JellyfinNextTest` (unchanged, through the shared lookup); `:app` `AJellyfinEpisodeCarriesOnThroughItsSeriesTest` (8, two seen failing against a stub); instrumented `YoursSeriesRowTest` (the row's words, a tap opens that series) and `JellyfinScreenTest.openedAtASeries…` (run on `totum-api35`, 10 of 10 passed 2026-11-20) |
| Search paging (ADR 178 batch, search-sections.md): a page is returned whole whatever limit was asked, and a section answering after load more (or more albums) does not undo it | JVM unit (seen failing first) | `:lib:innertube` `WholePageTest` (2); `:app` `SearchViewModelTest` (2 new) |
| Player/row mode switches use the playing item and exact position, including full local files and a stale earlier stream | JVM + instrumented | `:app` `ModeSwitchUsesThePlayingItemTest` (four original cases observed failing on baseline, Watch-once preference coverage, and a local-podcast picture case observed failing on the first release attempt); `DownloadedVideoModeSwitchTest` (all three baseline device failures reproduced, changed build passes: full-copy Listen, mode-switch position, pending-resume segments); `:core:domain` `PlayRouteTest` full-copy Listen cases |
| Full local podcast enclosures retain their video except in Listen, with the same choice for an armed successor | JVM + instrumented | `ModeSwitchUsesThePlayingItemTest`, `GaplessQueueTest`; real-picture coverage in `MeteredAudioSwitchDeviceTest` and `SilenceIsReallyCutTest` |
| Shorts requests video once per item and leaves recovered audio playing after a picture failure | instrumented | `:app` `ShortsReelAdvanceTest` (5); the picture-loss case caught a repeated replay introduced by the first shared-routing change |
| Already-refreshed SponsorBlock storage still reaches the playing file, including an unavailable lookup | JVM integration | `:core:data` `SkipSegmentsOnDiskTest`; `:app` `StoredSponsorsReachThePlayingFileTest` (both old failures observed) |
| YouTube Music: catalogue and library parsing, requests, radio, sound-only routing, one id per song, the Music search scope | JVM + live | `:lib:innertube` `MusicPageParserTest`, `HttpYouTubeMusicTest`, `LiveMusicCatalogueTest` (`RUN_LIVE_MUSIC=1`); `:app` `MusicRadioTest`, `MusicPlaysAsSoundTest`, `OneSongOneIdTest`, `SearchViewModelTest`; favourites: `MusicFavouritesTest`, `MusicFavouritesScreensTest` (instrumented); see [youtube-music.md](../features/youtube-music.md) |
| Pins: codec, store, playing each kind, backup | JVM | `:app` `PinsTest`, `PinBackupTest` |
| Repeat one / queue, shuffle up next, album offline counts | JVM | `:app` `AutoAdvancerTest`, `GaplessArmerTest`, `ShuffleUpNextTest`; `:core:domain` `OfflineCountTest` |
| Colour-video pixels on the local API-35 emulator | manual investigation | [Standalone SDK and shell probe](../../dev/diagnostics/2026-10-05-video-pixels/README.md); unresolved black output, outside the normal test source set |
| A seek made before the first account resume overrides the cached account figure, while newer remote progress still works | JVM + instrumented | `:app` `ASeekOverridesTheCachedAccountTest`, `AccountResumeSurvivesTheProcessTest` |
| A shared placeholder is repaired after connectivity returns, without queue edits, including Library-only copies and cancellation | JVM | `:app` `SharedMetadataRepairTest` |
| Learned download metadata survives older writes and never recreates a deleted record | instrumented | `:core:database` `RoomDownloadStoreTest` |
| The alarm board: rows soonest first, set / asking / skipped / next day, always pinned with a heading (next alarm, asking, later today, no alarm today, alarms off with Turn on, no alarms), redrawn at midnight, published on every change; both pinned notifications alerting-but-silent and public on the lock screen; one foreground notification with Change / Cancel / Open that puts itself back when swiped, still up when nothing is left today; a skipped day can be set after all | JVM + instrumented | `:lib:dailyalarms` `AlarmBoardTest`, `DailyAlarmMachineTest`; `:app` `DailyAlarmControllerTest`, `DailyAlarmDeviceTest`, `ExsurgeAndroidPortsTest` |
| Side-quest look (ADR 34): the countdown ring, the next ring, sliders on the old steps | JVM + device | `:lib:exsurge` `ExsurgeRingTest` (opt-in phase), `:lib:dailyalarms` `NextRingTest`, `:app` `SnapToStepTest`; `ExsurgeStatusCardTest`, `SetTodayFromThePageTest`, `ScreensStayAwakeTest` keep their tags |
| 🔭 Discover: the walk on a fake related-artist graph (hop limits, recent and followed artists, no back-to-back repeat, re-centring, dry, pages asked per step), the station (group, top-up, Recently, nothing-found), the taste read, the menus; the button beside Radio on the song menu, artist page and album page | JVM + instrumented | `:core:data` `DiscoverWalkTest` (15); `:app` `MusicDiscoverTest` (8), `DiscoverTasteSourceTest` (5), `PinMenuTest`, `PinsTest`; `DiscoverButtonTest` (3, instrumented) |
| Recently, Even out, flat-phone nudge, off for today | JVM + audio-quality | `RecentActionsTest`, `PinsTest` (shuffle-all and shuffled-album pins, radio recorded); `EvenOutLoudnessTest`, `RealSpeechEvenOutTest`; `FlatPhoneTest`, `OffForTodayTest`, `ExsurgeControllerTest` (back on after a day off) |
| The Exsurge takeover and page and the alarm question and settings keep the screen awake, and let it sleep once left | instrumented | `:app` `ScreensStayAwakeTest`, `DailyAlarmDeviceTest`, `ExsurgeTakeoverFlowTest` (the ringing screen shares the helper; reaching it needs a real ringing state) |
| Gapless queue: arming (when, on metered, the reasons not to, re-arming when the next item changes), the crossover adopted by the queue with no rebuild and recovery following it, and on a real player the crossover with no `Ended`, the finished item played, the resume point honoured, and the setting off falling back | JVM + instrumented | `:core:playback` `NextInLineTest`; `:app` `GaplessArmerTest`, `GaplessQueueTest`, `AutoAdvancerTest`; instrumented `GaplessCrossoverTest` (and `AutoAdvanceLoopTest`, which now crosses over) |
| The Videos feed is hidden behind Show videos, shown on press, hidden again after another tab, and shown straight away with the setting off | instrumented | `:app` `VideosHiddenUntilAskedTest` |
| Torrent search per indexer in parallel and streamed, with Torrentio as one more source (a film by its catalogue entry, a year picks that year's film, an episode from `SxxEyy`, a loose catalogue match not used, hashless streams dropped, the same info hash from two sources once with the most seeders; a 1337x result kept by its download link without the key, its magnet asked for when chosen, no magnet a failed prepare; a source beside Prowlarr answers while the indexer list is still coming, a throwing source fails alone, one catalogue failing keeps the other, an episode-only search asks nothing; fast results first, a late indexer's added when they arrive, given up on at the late deadline; all slow says slow; no indexer list searches all; a cancelled search stops at once), slow and still-waiting reach the section and its wording, opening a torrent warms the first file's start and end | JVM + instrumented | `:core:data` `HttpHomeTorrentServerTest`, `ProwlarrSearchTest`, `TorrentioTest`, `TorrentSearchSourceTest`; `:app` `SearchStreamsPerSectionTest`, `SearchSectionStatesTest` |
| A degraded resolve's replacement ladder is checked before use: refused keeps yt-dlp's stream, served or uncheckable uses the ladder; why TV-client URLs are refused (manual, signed in) | JVM + instrumented (manual) | `:app` `ARefusedDirectAskKeepsYtDlpsStreamTest`; `WhyTvUrlsAreRefusedTest` |
| Whether you follow a row's source: subscribed / not / unknown for both pillars (signed out, list not loaded, handle only, no source, judged by channel name, id outranks name), a name-only ➕ looks the channel up before subscribing; the mark beside the maker, ➕ subscribes, ✅ asks then unsubscribes, Keep does nothing, ❔ does nothing, every row follows a change in subscriptions | JVM + instrumented | `:core:domain` `FollowingTest`; `:app` `SourceFollowingTest`, `SubscriptionsFetchedOnceTest`, `FollowMarkTest` |
| Rotation enters fullscreen from the player and mini player, portrait leaves it, explicit exit holds and audio stays in the shell | instrumented | `:app` `FullscreenSurvivesTheNextVideoTest`, `RotationOpensTheVideoFromTheShellTest` |
| Sort and filter (ADR 66): filters' unknown values, queue sort keeps the playing item and each group's place, undo refused after a change, added dates kept across moves and absent before v28, headers never squeeze or break a title | JVM + instrumented | `:core:domain` `ItemFiltersTest`; `:core:data` `AQueueEntryRemembersWhenItWasAddedTest`; `:app` `SortingTheQueueTest`, `SortingTheQueueCanBeUndoneTest`; `:core:database` `DownloadsMigrationTest` (v28 case); instrumented `TheQueueTitleIsNeverSqueezedTest`, `AScreenTitleNeverBreaksAWordTest` (both seen failing on the old headers) |
| The player (ADRs 62, 65): five quick controls in the strip and nowhere else, every fact about the item, the watch page's description on a TV play, auto captions named once, a channel page's items carry their channel | JVM + instrumented | `:app` `ItemFactsTest`, `PlayerKeepsEveryControlTest`; `:lib:innertube` `TheWatchPageDescribesATvPlayTest`, `AnAutoCaptionIsNamedOnceTest`; `:core:domain` `AVideoOnAChannelPageIsThatChannelsTest` |
| Copies and where the sound plays from (ADR 209): one line per copy in the same words everywhere (phone and Pi, sound has no height, unknown parts left out, both copies show), a Pi transfer stays visible beside a phone copy (seen red against the old early return), remove and download-again offers, the route mapped to phone, Pi or stream, a finished video's height measured once, stored on the phone and the Pi and tolerated absent on either side; a copy's size is said once, in its copy line, with no separate `💾 <size>` line on the Library's row (an unknown size is left out, each copy keeps its own, no copy means no line; the instrumented guard was seen red at the `💾 5 MB` assertion, compiled and run on totum-api35) | JVM + instrumented | `:app` `AFinishedDownloadSaysItsSizeOnceTest` (instrumented), `ItemCopiesTest`, `CopyOffersTest`, `PlayedFromWordsTest`, `ItemFactsTest`; `:core:domain` `PlayRouteTest`; `:core:data` `ADownloadedVideoRemembersItsHeightTest`, `HomeJobHeightTest`, `JsonDownloadStoreTest`; `:core:cast` `VideoHeightProbeTest`; `:cli` `HomeJobCopyHeightTest`; `:core:database` `RoomDownloadStoreTest` (instrumented, not run on the signed-in emulator) |
| A peek keeps the queue's place (Play next, shuffles, sort, undo), the watch page's description only for its own video, a song's glyph, the video overlay's menu (windowed only) and close | JVM + instrumented | `:app` `APeekKeepsTheQueuesPlaceTest`, `TheWatchPageDescribesOnlyItsOwnVideoTest`, `ASongIsMarkedMusicEverywhereTest`, `UnknownsSortLastTest`; instrumented `TheVideoOverlayOffersTheMenuTest`, `AChannelTabPagesPolitelyUnderAFilterTest`, `QueueRowDragTest` (a row dragged into a group); `:lib:innertube` `RelatedVideosParserTest` (description cases) |
| Auto-play stays in music or talk (ADR 64), armed successor too, stops or explores when only the other kind is left | JVM | `:app` `AutoPlayStaysInMusicOrTalkTest`, `AutoAdvancerTest` |
| RSS parse, chapters, import/export | JVM unit | `:core:data` — the untrusted-input hot spot |
| Search (sources, history), content refresher | JVM unit | `:core:data` |
| Recent searches in every search box (a settled filter kept and offered again, half-typed not kept, one list per kind; ADR 83) | instrumented | `:app` `RecentSearchesTest` |
| Local playlists, play history | JVM unit | `:core:data` (in-memory store contracts) |
| Downloads sort by when added (ADR 66, amended 2026-12-03): a Pi job's queued and finished times cross the wire both ways with an old phone or Pi, the Pi's store stamps queue and finish times and keeps a pre-times row's queue time empty, the Pi's job carries them (file modification time when none was recorded), the 🏠 section puts a film with no publish date that finished today first, the Downloads lists open on newest added, a list with no added time falls back and offers no added order, a remembered choice only counts once made | JVM unit | `:core:data` `HomeJobTimesTest`, `JsonDownloadStoreTest` (2 new); `:cli` `HomeJobTimesTest`; `:app` `DownloadSortTest` (8 new), `HomeJobsSortTest`, `DownloadManagementTest` (the default and an untouched list's order). Seen failing first against an inert stub: the added-time rule, the store's stamps, the Pi job's times and file fallback, the default, the fallback, the menu and the saver; the JSON compatibility cases, the pre-times row, the failed list's menu and an old saved index pass against the stub by construction and guard the implementation only |
| A Jellyfin item already on the Pi's disk is never downloaded again, and one file is one row (ADR 208) | JVM unit | `:cli` `HomeJellyfinDedupeTest` (18, an injected clock drives the forget rule; 2026-12-04 amendment: a library folder that is gone or empty forgets nothing and says why, a file missing on two looks two minutes apart is forgotten and one that comes back clears the note, an own Downloaded copy is left tracked and not replaced by a pointer, a pointer records the requested `audioOnly`; seen failing first: `expected:<[jellyfin:...]> but was:<[]>` (2), `expected:<...[totum/owned.media]> but was:<...[videos/movies/...mkv]>`, `expected:<true> but was:<false>`; the rest: a file a torrent job holds starts no download and both jobs share a key; a library file with no job is recorded done with no copy; a file the Pi cannot see, a silent Jellyfin and a path that climbs out of the library fall back to the download with the reason logged; same name and size holds the file, a different size does not; deleting a pointer keeps the library file and keeps a torrent's unfiled file; deleting the torrent deletes the file and the pointer is forgotten; a pointer whose file has stayed gone for two minutes is forgotten; an owned Jellyfin copy is still deleted), `HomeJobFileKeyTest` (3); `:core:data` `DefaultDownloadManagerTest` (2 new: `mayDelete` keeps the file on delete and on markUnreadable), `HomeJobFoldsTest` (9); `:app` `HomeDownloadsTest` (4 new: the rows fold and `jobs` keeps both ids, the meter counts the file once, auto-copy copies one, no copy when the other name is already on the phone). Seen failing first: with the new check stubbed out 9 of 12 red (`expected:<DONE> but was:<DOWNLOADING>`, `expected:<...mkv> but was:<null>`), with ownership stubbed to yes `the film is still in the library`, with `HomeJobFolds.rows` stubbed to return its input 5 of 9 `HomeJobFoldsTest` red (`expected:<[torrent:abc:1]> but was:<[torrent:abc:1, jellyfin:0a1b2c3d]>`) and 3 of the 4 phone tests red (`expected:<1> but was:<2>`); the fall-back cases, the key and `mayDelete` tests that need new API (first compile failures) and the rest pass against a stub by construction and guard the implementation only. Not run against a real Jellyfin or the Pi |
| Downloads (routed/engine/http strategies) | JVM unit | `:core:data` |
| Cancelling and retrying a download | JVM unit | `:core:data` `CancelAndRetryTest` — incl. delete-in-flight, which used to write itself back |
| Download sort orders incl. by size | JVM unit | `:app` `DownloadSortTest` — caught a companion-init bug that put a null in the menu |
| The Library's download management | JVM unit + instrumented | `:app` `DownloadManagementTest`, `DownloadRowStatesTest` |
| Pillar inference, `fetchUrl`, `DownloadedMedia.offline` | JVM unit | `:core:domain` — the rules that used to exist twice |
| Download-record migration (v13→v14 backfill + table shape) | instrumented | `:core:database` — real files must survive it |
| InnerTube parsers (feeds/related/comments/search/…) | JVM unit | `:lib:innertube`, against captured fixtures |
| yt-dlp `BridgeJson` | JVM unit | `:lib:ytdlp` — the parser is platform-neutral and lives beside the API, not with the Chaquopy engine (this row said `:lib:ytdlp-chaquopy` until 2026-08-19) |
| yt-dlp's notes reaching EVERY front end | JVM unit | `:lib:ytdlp` `EveryFrontEndHearsTheNotesTest` — reported where the contract is parsed, so the CLI cannot silently lose them |
| The bridge's JSON envelope, success and failure | python | `lib/ytdlp-chaquopy/src/test/python` `FailedExtractionNotesTest` — imports the real bridge against a stub yt-dlp; a failed extraction used to bin the warnings explaining it |
| A cleared cache directory or a Python error never crashes the app (report 20261203T212037, ADR 189 amendment) | python + JVM unit | `lib/ytdlp-chaquopy/src/test/python` `TempDirTest` (the bridge re-creates `TMPDIR` before all eight entry points, also when `tempfile` had cached it; one log line per occurrence, to the sink or stderr; an unmakeable directory is logged and never raised; seen failing with `FileNotFoundError: No usable temporary directory found`); `:lib:ytdlp-chaquopy` `FaultSafeBridgeTest` (a `PyException` becomes a failure value and a `dewidebug` warning; a Kotlin bug and a cancellation still escape); `:lib:ytdlp` `BridgeFaultTest` (the envelope reads as a failed download, extraction, search, channel, solve and warm-up, survives quotes and newlines, is cut, and is worded so it is retried); `:core:data` `EngineDownloadStrategyTest` (an engine that throws ends the download `Failed` with an emoji-led reason, keeps earlier progress, leaves no work directory, is retryable, and a cancellation stays one; seen failing with the exception escaping). Not run on a phone: the `BridgeLog` callback across Chaquopy's proxying |
| Ending playback in a test fake is never a silent no-op | JVM unit | `:core:playback` `EndingNothingIsATestBugTest` — a swallowed signal is indistinguishable from a product bug |
| The `/player` ladder keeping your audio track | JVM unit | `:app` `ASecondOpinionRungKeepsYourTrackTest` — the rule lived on the yt-dlp ladder only, so the degraded path served the wrong language |
| Room DAOs / stores | instrumented | `:core:database` |
| `Media3PlaybackController` / service | instrumented + on-device | `:core:playback` |
| The buffered-ahead label under the scrub bar only appears for a buffer that is really running out, and never blinks | JVM unit | `:core:playback` `BufferGaugeTest` — tick-by-tick playback: healthy drain at 2x, running out, after a seek, hovering at the mark, the end of an item; `BufferAheadTest` for the number itself |
| "Play now, then back to what's playing" puts the chosen row in the playing slot and the playing one next, by identity, including straight after a restart | JVM unit | `:app` `PlayInsteadOfCurrentTest` (9), incl. a refused play leaving the queue as it was |
| Ranged fetch arithmetic + stopping rule (`ChunkedRead`) | JVM unit | `:core:cast` (moved from `:core:playback` 2026-11-07, package unchanged) — 18 cases; the class every stream flows through, previously untested |
| `ChunkedDataSource` over a googlevideo-shaped stand-in | instrumented | `:core:playback` — no network; resumed reads, past-the-end ranges, truncated resources |
| An item resumed near its end reaches its end | instrumented | `:app` `StreamPlaysToItsEndTest` — real player over a localhost ranged server |
| The same against a real YouTube stream | instrumented, live | `:app` `LiveStreamPlaysToItsEndTest` — via `tools/ci/live-test-via-home.sh`, allowed to skip. **Neither of these reproduces the reported stall** — see below |
| ViewModels, queue | JVM unit | `:app` |
| Picking a colour from artwork | JVM unit | `:app` `ArtworkColourTest` — the traps that make naive versions produce mud |
| Every "go to" lands on its source, the player sheet labels per pillar, a source page never offers itself, an unfollowed feed previews | instrumented | `:app` `GoToSourceGoesThereTest` |
| Each channel's latest upload from its RSS feed: parse a real feed, skip fresh, keep on failure, cap concurrency, one at a time | JVM unit | `:core:data` `ChannelFeedParserTest`, `ChannelLatestUploadsTest` |
| Multi-select: selecting, bulk actions and their order, confirmations, the queue grip | JVM unit + instrumented | `:app` `SelectionTest`, `MultiSelectTest` |
| Fuzzy filtering: the matcher, and every list's field, paging pause and queue index mapping; a hosted field hidden until its toggle opens it and closed when cleared | JVM unit + instrumented | `:core:domain` `FuzzyMatchTest`, `:app` `ListFilterTest` |
| One list of both pillars' subscriptions, newest upload first | JVM unit + instrumented | `:core:domain` `SourceActivityTest`, `:app` `AllSubscriptionsViewModelTest`, `AllSubscriptionsListTest` |
| Rows wear their pillar's wash, with cyan on top when played (pixels, both themes) | instrumented | `:app` `PlayedRowIsTintedTest` |
| Old rows and playback borrow the show's artwork | JVM unit | `:app` `AnEpisodeWithNoPictureWearsItsShowsTest`, `:core:domain` `SourceArtworkTest` |
| Casting: a remuxed HEVC (hev1/hvc1) video reads with its full codec string; the measured TVs take HEVC, an unknown device does not | JVM unit | `:core:cast` `HevcLayoutTest` — seen failing (all 3) with the HEVC sample entries removed, with report 20261021T190723-7a623b92's exact error. The rest of casting (stand-in receiver, sound-only path, subtitles, start/seek timing) is checked by hand with `tools/cast-bench/standin/`, deliberately not yet automated while Dewi shapes the feature |
| Casting: a streaming torrent's MKV (HEVC and H.264, B-frames, open GOP, audio track first) remuxes into one fMP4 segment per cue, every frame kept, on the cue timeline | JVM unit | `:core:cast` `MkvRemuxTest`; the remuxed output was decoded and every frame matched the source (ffmpeg framemd5, by hand); a 2-minute HEVC MKV played on both TVs through the phone with no jumps |
| PC screen: the page's calls need the key; hello, long poll and reports; the phone tells the Pi its page address (never from an emulator or a test run); the Pi keeps only home or WireGuard addresses | JVM unit + pytest | `:core:cast` `ScreenLinkTest`, `:app` `ScreenAnnouncerTest`, `tools/crashlog-server/tests/test_screen.py`; end to end by hand with `tools/cast-bench/screen/screen.sh` (emulator serves, headless Edge plays) |
| PC screen Watch here: the press reaches the phone only from a screen that said hello; hello and every state reply say what the phone plays and whether it plays here; ready only while charging on Wi-Fi, told once per change; with nothing loaded the queue plays its current entry or the next after its place; end to end, headless Edge presses the button (`WATCH=1 tools/cast-bench/screen/screen.sh`) | JVM unit + bench | `ScreenLinkTest` (4 new), `ScreenReadinessTest`, `PlayCurrentForAScreenTest` (incl. an empty queue hands back to the phone, seen failing first). Not covered by a test: `PcScreens.watch`'s choice and the second-screen move (Android Player glue; checked with two headless Edge pages) |
| Casting: a 5.1 track reaches the TV as stereo (mixed down, centre in both, no clipping); a downloaded file opens for casting | JVM unit + instrumented | `:core:cast` `PcmDownmixTest`, `:core:playback` `CastingFivePointOneSoundTest` (fixture `five-point-one.m4a`, generated sine tones), `CastAudioFromADownloadTest`, `ChunkedDataSourceTest` (a local file is read in one open) |
| ✨ Ask about your own app: the pack (no secret key or value, home host, token, email or IP leaves it, and no feed path key from the event log; an item id that is itself an address keeps its path; played true for the magic completed mark, m:ss beside milliseconds, episodes from titles and file names, queue groups in runs, channel groups per item, downloads in every state, long lists cut with a note, every id resolvable), the generated schema (descriptions, counts, nullable and optional fields), the secret scrub, the gzip frame, the Pi's snapshot store (ten minutes, cap, scrubbed again, ids indexed), the routes (PUT gzipped, refusals, then an ask reading it), the router's rules (app, web, both, both that needs the app's data is chained (see the next row), one failing half, an expired snapshot fails loudly, earlier replies withheld from the other half, cards keep known ids only), the state call (private directory, `Bash` named for the tool and `Bash(jq:*)` allowed, tool calls and refusals counted from the stream, an answer holding a secret withheld, file names that could escape refused), and the view model sending a snapshot before every ask | JVM unit | `:core:data` `AppStateBuilderTest`, `StateSchemaTest`, `StateScrubTest`; `:cli` `RoutedAskTest`, `AskStatesTest`, `AskStateRoutesTest`, `StateCallTest`; `:app` `AskAppStateViewModelTest`. Quality is measured with `totum ask-state-check` against a real backup (ADR 140) |
| ✨ Ask's two new rules (2026-11-20, ADR 140): a `both` whose web half needs the app's data runs the app half first and hands the web half its answer text (scrubbed by the one redactor and cut at 1,500 characters) with the person's taste and owned titles and nothing else from the snapshot; a failing app half still lets the web half run, without a context, and the reply says so; a chained ask whose snapshot has gone answers from the web with the usual note; what the app said never crosses the wire either way and a phone-sent `fromApp` is ignored; a new chat with 30 earlier chats and 30 recent searches in a 320x560 dp window still shows the input at its full height | JVM unit + instrumented (Compose) | `:cli` `RoutedAskTest`, `ClaudeCodeBrainTest` (starred and liked titles and the "From their own app" line reach the web prompt); `:core:data` `AskRequestWireTest`; `:app` androidTest `AskInputStaysVisibleTest` |
| 📦 Send my state (2026-11-20, ADR 159): the tile and Settings share one send (`sendMyState`), a phone not signed in says so and sends nothing, every `StateSend` outcome has its own message that starts with an emoji and a sent one names its size; `tools/state/pull-state.sh` run for real against the Pi (name, version, age, mode 600, the stale warning and an unreachable Pi checked by hand) | Instrumented + manual | `:app` androidTest `SendMyStateTest`; script not covered by a test |
| End-of-batch review fixes (7 Nov 2026): reports and the PC-screen address go only to the configured home server's sink, with the token only for its hosts; one redactor for the GitHub report and the Ask pack; the stats keep the real title and the pack sends the safe one; prompts on stdin (180 KB of CJK, a prompt too long, a missing claude); a job the Pi no longer knows ends the call at once; the digest names what it consumes; the For you list is never empty while it is refilled; the job re-arms to 07:30; a report says what the morning job, shield, jobs and targets were doing | JVM unit | `:lib:common` `HomeServerAuthTest`, `ReportRedactorTest`; `:core:data` `PackRedactionTest`, `PackShieldTest`, `HttpAiJobsTest`, `HttpAskServiceTest`, `MorningRunTest`, `ForYouPlaylistTest`, `HomeJobsClientTest`; `:core:domain` `ItemShieldTest`; `:cli` `PromptOnStdinTest`; `:app` `ReportSinkTest`, `ListenRecorderTest`, `MorningWorkerTest`, `FeatureDiagnosticsTest`. Not covered: the transcript tab's hidden-until-watched gate and the shielded surfaces (no Compose test yet), `ExistingPeriodicWorkPolicy.UPDATE` on a device |
| ✨ Ask: the wire contract, the client posting then polling with the device token (a lost poll retried, a stuck job given up, no token no request), the service's jobs (202, polled, failed with its reason, 400/404), the brain's flags (web tools to suggest, none to vet, one retry, timeouts), the prompts carrying the conversation and what is owned, copies found per kind and the best copy the first not rejected, the view model's whole ask | JVM unit | `:core:data` `HttpAskServiceTest`, `AskCopiesTest`; `:cli` `AskServerTest`, `ClaudeCodeBrainTest`, `CommandParsingTest`; `:app` `AskViewModelTest`. Quality is measured, not unit-tested: `tools/finder-eval` (asks scored against Wikidata years, the app's own sources and known copy verdicts) |
| Downloads at home (the phone side): where is asked for any download with a home server, 🏠 suggested on mobile data, remembered; a video sent home hands the sign-in over once with the decoders and height; refusals told; a finished copy plays from home and is copied only unmetered, sound never standing in for video; jobs done before launch not announced; the copy route; routeNow with a home copy | JVM unit | `:app` `DownloadChooserTest` (2 new), `HomeDownloadsTest` (followed closely after a start, the strip's Cancel cancelling at home, a video replacing a sound copy: each seen failing first), `AskViewModelTest` (a cancelled ask frees the screen, seen failing first); `:core:data` `HomeJobsClientTest`, `HomeCopyFirstTest`; `:core:domain` `PlayRouteTest` (home cases seen failing first against a stub) |
| Consistency batch 2026-11-01: a torrent is shown as a torrent (🧲 maker line, its own icon and label) wherever it is described; an entry queued again keeps its sound-only route; one clock parser; a guid-less, enclosure-less episode keeps its id when the feed grows | JVM unit | `:app` `TorrentsAreShownAsTorrentsTest`, `PlayingEntryAdoptsRoutesTest` (1 new); `:lib:common` `ClockTextTest`; instrumented `RecentSearchesTest` (a long press forgets a chip); `:core:data` `DefaultPodcastRepositoryTest` (changed expectation, seen failing first) |
| Consistency fixes 2026-11-01: an undated queued video and its download learn the date from the watch page; dates asked only near what plays and never for songs or dated rows; a home row kept at home says it stays there; Copy offered when finished and not on the phone, not while copying, and when the phone has only the sound | JVM unit | `:app` `SharedMetadataRepairTest` (2 new, seen failing first), `HomeRowTest` (3, seen failing first), `HomeDownloadsTest` (the space used and free at home, seen failing first) |
| AI service and home health (ADR 113): a completion over HTTP comes back structured and is counted with its tokens, not signed in travels as not signed in, an unreachable service fails fast, usage summed per day and caller with the median; the Pi names low disk, a missing or signed-out AI service, a silent Jellyfin and a download stalled for ten minutes, and clears it when it moves; the phone shows home problems and tells each new one once | JVM unit | `:cli` `AiServiceTest`, `HomeHealthTest`, `ClaudeCodeBrainTest` (unchanged, through the new seam); `:app` `HomeDownloadsTest` (problems, seen failing first) |
| 🏠 Send home from the share sheet: a YouTube link goes home with the remembered choice (best video when none), a magnet is prepared at home and each playable file sent, text with no link and a phone with no home server send nothing and say why | JVM unit | `:app` `SendHomeTest` (5); checked on the emulator against the real Pi ("Me at the zoo" sent home as sound) |
| 🏠 Keep the next N at home: the next N after what plays in the group (from its start when not playing), finished items passed over and ones already there counted, nothing sent twice while a job is on its way | JVM unit | `:app` `HomeAheadTest` (4); checked on the emulator against the real Pi (the radio's next two songs sent home) |
| ✨ Ask about anything: the message carries earlier replies and the taste; a radio, latest and song answer parse with a reply; a radio searches each seed; the answer is tidied (years, followed podcast to latest, no links); taste ranks the songs and channels played most in 90 days and finds a followed channel by name; the view model sends the taste, keeps and carries the reply, looks up latest and vets no music | JVM unit | `:cli` `ClaudeCodeBrainTest` (2 new), `:core:data` `AskCopiesTest` (2 new), `:app` `AskTasteTest` (2), `AskViewModelTest` (2 new: the taste and reply; a chat kept, reopened with its copies looked up again, and left among the recent ones by a new chat); dry runs against Haiku recorded in ADR 109 |
| 🏠 Move or copy a phone download home: the phone copy's variant goes home, a move deletes the phone copy only once home has it (kept at home, not copied back), a copy stays on both; a YouTube video finishing at home is offered to the filer by title and channel, a sound-only copy and podcast episodes are not | JVM unit | `:app` `HomeDownloadsTest` (1 new, its race seen red: a move released before home listed the job), `:cli` `HomeFilingTest` (1 new, seen red); filing dry runs in ADR 111 |
| 🗣️ Speech-aware boost: today the loud music sets the level and the quiet speech stays quiet; measuring only speech lifts it; lifting only speech leaves the music at 1x and lifts the speech; a late detector still gets there; no model boosts as before; nothing clips. On real speech over music, the bed at 1.00x and the voice 8.2x (LIFT), and the first seconds after a loud intro 3.5x louder than today (MEASURE) | JVM unit + audio quality | `:core:sound` `SpeechBoostTest` (6), `audioquality/RealSpeechOverMusicTest` (3, with the real Silero model) |
| Subtitles and problem reports: English text tracks chosen (an untagged one only alone), sidecars named and never colliding, ASS styling stripped, a real MKV with an ASS track becomes a clean SRT (skips without ffmpeg); a caller's problem is logged as a failure with its reason, an answer that does not fit is reported back; a refused filing plan is reported and subtitles are made after the move; a torrent result at home offers the copy back | JVM unit | `:cli` `SidecarsTest`, `SidecarMakerTest` (real ffmpeg), `AiServiceTest` (2 new), `LibraryFilerTest` (1 new); `:app` `TorrentAtHomeTest` |
| Home torrents (ADR 168): a job keeps the phone's address, a retried failure is waiting with its plan and the strip stays, a torrent read outlasts a stall and a failure resets TorrServer, a film is MAIN with featurettes EXTRA (the Spinal Tap listing), posters by title, a paused indexer is quiet, Move to Phone deletes at home only after a same-size copy, an unwritable folder is skipped for a fresh one, a late-Tracks MKV is remuxed, the event tail survives a restart | JVM unit + instrumented | `:cli` `HomeTorrentJobsTest`, `MkvRemuxTest`, `PosterRepairTest`, `LibraryFilerTest`; `:core:data` `TorrentRolesTest`, `TorrentPlayablesTest`, `CinemetaTest`, `ProwlarrSearchTest`; `:app` `HomeRetryingJobsTest`, `PhoneMovesTest`, `TorrentAtHomeTest`, `SendHomeTest`, `SharedMetadataRepairTest`, `EventTailTest`, `EpisodePickerTest`, `HomeJobsScreenTest` |
| Back and forward (ADR 114): the trail walks what played like a browser, a new play drops what was ahead, a replay moves to the end, it is kept and capped; the AI service says it is not signed in before anyone calls it | JVM unit | `:app` `PlayTrailTest`; `:cli` `AiServiceTest` (1 new). Checked on the emulator |
| Kid mode (ADR 76): locked, what the icon started loops (its group, or the item) with auto-play on and Explore off; speed held at 1x and silence skipping off, restored on unlock | JVM unit | `:app` `KidModeTest`. The tap badge and brightness slider checked on the emulator |
| Filing at home into Jellyfin: episode names however written, the listed and real libraries, rules into an existing season folder or a new "Title (Year)", the context from both libraries, plans refused when they escape the library, lose the extension or name another episode, folder names snapped to what exists; a real move with Jellyfin told (and the full refresh when that fails), a failing brain filed by rules, leave, non-videos, taken names, unwritable folders; a finished torrent filed and its record following it, only torrents, a stale record path pointed at its file, a record the store cannot write logged while filing carries on with the next one, embedded subtitles pre-extracted once after filing (never before moving) and on startup for already-filed torrents | JVM unit | `:cli` `FilingTest`, `LibraryFilerTest` (a stand-in Jellyfin on a local HttpServer), `HomeFilingTest` (7). Quality is measured against the real library with `totum file-check` (ADR 111). A `:cli` test that runs background work on a real dispatcher owns it through `OwnedScope` (`testsupport`): it joins the work before its temp folder goes and fails the owning test, not a later `runTest`, when that work threw (`HomeFilingTest`, `HomeTorrentJobsTest`, `YouTubeGateTest`) |
| Downloads at home (the Pi side): jobs accepted under their canonical id, refused with 507 and a reason, files served whole and in ranges (206/416/404), the sign-in handed over and forgotten; the JSON store across restarts; the phone's decoders choosing the format; torrent addresses rewritten to TorrServer; the CLI engine's download progress, refusal and challenge solving; streamed runner lines and failures | JVM unit | `:cli` `HomeRoutesTest` (a stalled file read must not block `/jobs`, ids that are URLs in `?id=`, suffix ranges: both seen failing first), `RewritesTest`; `:core:data` `JsonDownloadStoreTest`; `:core:video` `PhoneCodecsTest`; `:lib:ytdlp-process` `ProcessYtDlpEngineTest`, `SystemCommandRunnerTest`. End to end on the laptop by hand (a real YouTube job through the signed-in route; ADR 110) |
| Saved files and callbacks on the Pi (ADR 213, 2026-12-04): an unreadable download list is kept aside and the first new job does not overwrite the only copy, one bad row loses only that row (the original kept), nothing is copied for a healthy list or twice for the same bytes, a list that is not an array is kept and starts empty; an unreadable saved queue is kept aside; the token file is replaced rather than rewritten in place, leaves no temp file, stays `rw-------`, and a token read failure never logs the token; an item ending when the next start throws leaves the deck standing with a "couldn't play" problem, a throwing `onEnded`, `onLost` or look-ahead leaves the server's plain `coroutineScope` alive, a sound change restarts from the saved place when the player cannot say where it is, a cancelled start stays a cancellation | JVM unit | `:core:data` `JsonDownloadStoreTest` (five new), `:lib:common` `ReplaceFileTest`, `:cli` `FileTokenStoreTest`, `DeckStoreTest` (one new), `TargetDeckResilienceTest`; each seen failing first against the old code except the cancellation guard and the `ReplaceFileTest` cases. Not covered: a crash mid-write (a JVM test cannot kill the process between the write and the move), the Pi's real `downloads.json` with its 33 jobs |
| 10-bit x265 first within a seeder band, never above a healthier copy, not on a phone without the decoder; the name spellings; the quality chip | JVM unit | `:core:data` `TenBitHevcComesFirstTest` (three of five seen failing first against the old order and a stub detector) |
| Casting: a torrent read that fails after a seek is the film's end only after 3 times over 30 s at one place; a missing sound decoder is recognised anywhere in the cause chain and named on the strip | JVM unit | `:core:cast` `EarlyEndsTest`, `SoundDecodersTest` (new classes, so not seen red against old code; the silent-after-seek and endless-loading faults were seen on the stand-in with films #2 and #8 of the torrent matrix) |
| Casting: while casting, a torrent result named XviD/DivX/AVI/AV1 says sound only on the TV; not casting, nothing | JVM unit + instrumented | `:core:cast` `SoundOnlyByNameTest`, `:core:playback` `TorrentSoundOnlyOnTheTvTest` |
| YouTube progress: a signed-in player answer's resume point and account-list progress bars feed the rows and resume, and beat history's rounded percent | JVM unit | `PlayerResponseParserTest`, `VideoTileParserTest`, `AccountResumePositionsTest` |
| YouTube progress: watched positions are read from three pages of the account history | JVM unit (MockWebServer) | `HttpYouTubeWatchHistoryTest` "watched positions come from the first three pages…" |
| Live YouTube tests skip, with the reason, when YouTube refuses the address (bot check or 429), probed once per run or met part-way; any other failure stays red. Since 2026-10-29 the JVM live phase too (`video.live`, six classes): it had been red every night from at least 25 Oct on "LOGIN_REQUIRED: Sign in to confirm you're not a bot". The rule lives in `app/src/sharedTest`, compiled into both test source sets | instrumented + JVM rule + preflight (both sets) | `support/YouTubeAnswers` on all 15 unattended live classes; preflight `check_live_tests_skip_when_youtube_refuses` |
| One-off alarms: set for a date, ring with their title, never ask, survive midnight, refuse a gone time, leave the list once rung, keep recent titles; the ➕ sheet sets one in three taps | JVM unit + instrumented | `:lib:dailyalarms` `OneOffAlarmTest`, `OneOffWhenTest`; `DailyAlarmControllerTest` (5 one-off cases; this said 4); `NewAlarmSheetTest` |
| Reminders and the one-tap page: a reminder never asks, is set from midnight, nags every N minutes up to six, Done/Snooze/overnight put-away, the late-start grace, kind switches mid-question and mid-nag, board row and no herald, old JSON reads as an alarm; retime moves day times and choices, ±15; the fridge seeded once and never back after a delete; nags go through the reminder port, never the alarm clock; new repeating ones start on; retime moves or (when gone) cancels today; one-offs moved and renamed; delete and undo; on the device: tap the time opens the clock (and typing), ±15, day toggles, delete + Undo, the sheet makes an every-day reminder, a one-off renamed | JVM unit + instrumented | `:lib:dailyalarms` `ReminderTest` (15), `RetimeTest` (3); `DailyAlarmControllerTest` (8 new; the gone-time cancel seen failing first); `AlarmPageEditTest` (7) |
| Big queues: the list layout is one pass and matches the old scan; collapsing never hides the playing item (its run keeps a header); bulk add, play next, remove and move match one-at-a-time; gapless does not walk the queue per tick; metadata repair gives up after five spaced tries; InnerTube parses off the caller's thread | JVM unit | `QueueLayoutTest`, `QueueBulkEditsTest`, `GaplessArmerTest`, `SharedMetadataRepairTest`, `ParsedOffTheCallerTest` |
| Repair and shield logging (ADR 171): every metadata lookup runs off the caller's thread and only the adoption returns to it; the poster lookup reads the catalogue's reply off the caller; thirty files of one torrent are one lookup; a long list is repaired 20 rows at a time with a pause; Dewi's 5,857-row queue is eight poster lookups and a few lines; a pass is one summary line; five hundred rows shown are one spoiler `faces:` line; an item seen again is not counted again; only a rule override is a per-title spoiler line | JVM unit | `:app` `SharedMetadataRepairTest`; `:core:data` `CinemetaTest`, `SpoilerShieldLoggingTest` |
| Casting: an ordinary MP4 (index at the front or the end) is remuxed into fMP4 segments, every frame in order and the timeline whole; a ranged source still names its address between ranges | JVM unit + instrumented | `:core:cast` `Mp4RemuxTest` (fixtures `avc-bframes-moov-faststart.mp4`, `avc-bframes-moov-end.mp4`, ffmpeg testsrc), `ChunkedDataSourceTest` "a source between two ranges still says where it is reading from" |
| Casting: the TV is given the Wi-Fi (else Ethernet) address, never a VPN's; a TV that fetches nothing is reported, the item queued behind the playing one never trips it | JVM unit | `:core:cast` `CastAddressTest` (all three seen failing on the old first-Wi-Fi rule), `CastReachTest` |
| Playback cache: what is cached and under which key (a YouTube stream keeps its key across re-resolves; live, SABR, local and manifests never cached); played spans for the seek bar | JVM unit | `:core:playback` `PlaybackCacheKeysTest`, `:app` `PlayedSpansTest`; cache reads checked on the emulator by hand |
| Casting: the TV is offered up to three qualities in one codec family it decodes, codecs read from the streams; the manifest is one switchable adaptation set | JVM unit | `:core:cast` `CastLadderTest`, `CastRungsTest` (seen red: AV1 + H.264 offered to an Ultra), `DashLadderTest`; on the Ultra by hand |
| Casting: while the receiver loads, the item asked for shows as loading, never the one before, and nothing is held once it arrives, after 30 s, or when nothing was asked for | JVM unit | `:core:playback` `CastLoadHoldTest` |
| Silent casts (ADR 179): an unrecognised model gets H.264 at the same height, the measured ones keep VP9; a TV that fetches the picture and no sound in 8 s is moved to the next codec, at most twice, never when nothing else is left, remembered per model only once the other codec plays; a begun relay request is logged and one that never ends is visible; the receiver's state and errors are named; a route with no session callback in 5 s is reported | JVM unit | `:core:domain` `CastScreenCodecCapsTest`; `:core:cast` `CastBestRungOnlyTest`, `CastStreamServerCodecStepTest`, `TvStartWatchTest`, `CodecRefusalsTest`, `RelayLogTest`, `ReceiverLogTest`, `SessionStartWatchTest`, `TvVideosTest`. **Not run against a real generic Chromecast** (the watchdog's 8 s, the strip line and the Retry were never seen on a device) |
| `NoTracksWatch` says nothing while the file is playing with its position moving, and still speaks for a stuck or paused one | JVM unit | `:core:playback` `NoTracksWatchTest` (the Spinal Tap case, 5.2 s to 7.7 s, seen red against the old check) |
| A DNS failure waits for the network, never runs yt-dlp through every client, and is never called "unavailable"; an offline resolve waits first | JVM unit | `:core:video` `ADnsFailureWaitsForTheNetworkTest`, `SignedInTvPlayerTest` (seen red: yt-dlp run once after the signed-in ask threw an unreachable host) |
| Listen and Watch for anything with a picture (YouTube, a torrent's video file, a video podcast); Listen switches the picture off when there is no audio-only address; torrent file names keep `#` and `?` | JVM unit | `:core:domain` `PictureTest`; `:app` `TorrentListenModeTest` (torrent and video-podcast cases seen failing on the old code); `:core:data` `TorrentEpisodesTest` |
| Listen offers the picture when you start something (play now, play all, a queue tap; never music, the app's own start, or when watching); the strip stands while the queue is on the item, Watch switches | JVM + instrumented | `:app` `ListenOffersThePictureTest`, `PictureOfferStripTest` (both seen red first) |
| No speech left ends talk early: a downloaded file, and an audio-only stream on an unmetered network once it has played 10 s (ADR 58) | JVM + instrumented | `:core:playback` `TailSourceTest` (red first), `NoSpeechLeftTest`, `TheTailIsScannedForSpeechTest` (incl. over HTTP from a local range server) |
| A resume rewind plays from the buffer: lands on the keyframe at or before its target, an ordinary seek stays exact; a rewind does not fetch the captions again (ADRs 57, 72) | instrumented | `:core:playback` `AResumeRewindLandsOnAKeyframeTest`, `ARewindDoesNotFetchTheCaptionsAgainTest` (both seen red first) |
| Repeat group: the group's last item ending goes back to its first; mid-group or outside a group the queue carries on | JVM unit | `:app` `RepeatGroupTest` |
| Group feeds merge newest first for real (ADR 94): feed dates win, ages fill in without breaking a channel's own order, Shorts/live from the feed kept, older videos take their real publish day; checked live against RSS + watch pages (60 items, 0 wrong days, 0 inversions) | JVM unit + device probe | `:core:data` `GroupDatesTest` (4), `GroupFeedTest` (2 new, both seen failing first) |
| Group news (ADR 95): first look announces nothing, a new video is notified once and counted, opening clears and returns since when, a failed post is retried; on the device: create, add by search, rename, 3 new found and notified from a back-dated last look, the tile, divider and 🆕 markers, a notification plays its video | JVM unit + emulator | `:app` `GroupNewsTest` (8, three seen failing on a stub first; 2026-11-20: a group opened before its first check announces what was published since it was opened, and not what was published before). Not yet a Compose test of `GroupScreen` or the pulse; both checked on the emulator (badge within 5 s of a cold start) |
| A group's watched marks (ADR 96): each member's channel browsed as the account and its progress seen; every member asked, a failure there loses no items; on the device the Travel Group showed ✓, a bar and the 10% dot from Dewi's account | JVM unit + device | `:lib:innertube` `HttpYouTubeFeedsTest`; `:core:data` `GroupFeedTest` |
| A channel page's watched marks (ADR 96, finding 95): the Videos tab asks the account for the channel on opening and on a stale refresh, not on a fresh reuse; a failed read loses only the marks | JVM unit (seen failing first) | `:app` `ChannelAccountProgressTest` (4) |
| Clear all recent searches offers Undo (ADR 108): the cleared slots come back in their old order, an empty history offers nothing | JVM unit (seen failing first) | `:app` `SearchViewModelTest` (3 new) |
| The subscriptions feed (ADR 97): the All tab's token, not a channel tab's; a next page over a reload; the date grid without Most relevant; other feeds keep every shelf; on the device 96 of RSS's newest 100, 2,700 paged distinct and in date order | JVM unit + device | `:lib:innertube` `ContinuationsTest`, `HttpYouTubeFeedsTest` |
| A feed never moves rows already loaded (ADR 98): default sort As listed, late Shorts into the next page or at the bottom, the on-screen move log; the queue's 🎯 lands on the row the list draws, on the phone and on a device's remote page | JVM unit + instrumented | `:app` `VideosPagingTest`, `ShortsReachTheFeedTest`, `RowsMovedTest`, `PlayingRowIndexTest`, `RemotePlayingSpotTest`; instrumented `JumpToPlayingLandsOnItTest` (seen failing on the old row count), `RemoteQueueTest` (not run on a device) |
| Quick alarm (ADR 99): presets used/added/renamed/deleted, seeded once; a quick alarm at the next 9:26, tomorrow if gone; the screen sets the chosen preset, adds and edits presets | JVM unit + instrumented | `:lib:dailyalarms` `QuickPresetsTest`; `:app` `DailyAlarmControllerTest` (4); instrumented `QuickAlarmScreenTest` (3) |
| Exsurge off stays off and reminds once when active hours start | JVM unit | `:app` `ExsurgeControllerTest`, `:lib:exsurge` `OffReminderTest` |
| A live YouTube stream plays a manifest (YouTube's HLS, or one Totum builds from the live head), starts at the edge, and is known as live | JVM unit | `:app` `ALiveStreamPlaysItsManifestTest` (seen failing, both tests), `:lib:innertube` `LiveDashTest`, `:core:playback` `ResumeRewindTest` live case (seen failing: expected 0 but was 179449, the device's own number), `:core:domain` `WithStreamFromTest` live case; on the emulator a 24/7 stream played at real time with no stalls (the `Range`-header hang was found and proved from the laptop) |
| Back on a podcast page returns to the list | instrumented | `:app` `BackFromPodcastPageTest` — it quit the app |
| Show artwork parsed, inherited by episodes, filled by refresh; preview stores nothing | JVM unit | `:core:data` `RssParserTest`, `DefaultPodcastRepositoryTest` |
| Instrumented test names are dex-safe | python | `tools/ci/preflight_dex_names_test.py` — an apostrophe fails the whole androidTest build |
| A release is promoted to Latest only when every job passed and its number is higher than Latest's (ADR 202): green, red, cancelled, skipped or missing job results, an older run finishing after a newer one, equal, no Latest, an uncomparable Latest tag, and the command line (`promote=true\|false` written, a bad tag or unreadable results refused) | python | `tools/ci/promote_release_test.py` (23; seen red with the no-backwards guard disabled: 3 failures, `True is not false`) |
| Releases are prereleases and only the gated `promote` job changes Latest: `gh release create` needs `--prerelease --latest=false`, a Latest change sets prerelease and make_latest and checks the decision, `promote` needs every other job, never uses `always()`, and is limited to a push to main | python + preflight | `tools/ci/preflight_release_channels_test.py` (11, one per rule plus the real `ci.yml`) and `check_release_channels` in `preflight.py`. The workflow itself is not run until pushed; its promote shell was run against a stub `gh` |
| The shared row keeping every action through a restyle | instrumented | `:app` `MediaItemRowKeepsActionsTest` — ten screens depend on it |
| The player keeping every control through a redesign | instrumented | `:app` `PlayerKeepsEveryControlTest` — written BEFORE the redesign, which is the whole point |
| AVI whose MP3 is a byte stream cut across frames (zero first frame, chunks straddling frames): re-framed for the decoder, timed from the chunk its first byte arrived in, restarted at a seek, other codecs untouched; plays to the end on a device | JVM unit + instrumented | `:core:playback` `AviMp3FramingTest`, `AnAviWithMp3CutAcrossFramesPlaysTest` (fixture from `tools/avi/unaligned-mp3-avi.py`; fails with `DECODING_FAILED` without the fix) |
| Download labels: anything outside the YouTube pillar is "the whole file", picture or not | JVM unit | `:app` `DownloadLabelsTest` |
| Home-server tokens: a device token passes and a stranger does not, a token in a link is refused, the old shared one until retired, signing in again retires a device's old token, 30 days unused expires, a revoke from the CLI is seen at once, only hashes stored, sign-in only through the gated host; the app sends the header to the home server only (player and OkHttp), and signs out | Python + JVM + instrumented | `server/totum-auth/server_test.py`; `:lib:common` `HomeServerAuthTest`; `:core:data` `HttpHomeTorrentServerTest`, `HomeServerAuthInterceptorTest` (a redirect to another host arrives without the token); `:core:playback` `TheHomeServerIsSentThisDevicesTokenTest` |
| A page opened over a list keeps the list's place (row 40 stays row 40), and system back closes the page | instrumented | `:app` `ListThenDetailTest` (seen failing against a pass-through: back at row 0) |
| Search results streaming per section | JVM unit | `:app` `SearchStreamsPerSectionTest` — incl. the reported case, a slow torrent search not blocking YouTube |
| What each search section state looks like | instrumented | `:app` `SearchSectionStatesTest` |
| The facts under every video title (maker, publisher, views, date — one per line) | JVM unit | `:app` `MediaItemSubtitleTest` — testable at all only because `@Composable` came off the formatter |
| A show's name AND its publisher, never one instead of the other | JVM unit | `:core:data` `DefaultPodcastRepositoryTest`, `RssParserTest` — the assertion pinning the old `author ?: feedTitle` was seen to fail before it was rewritten |
| A played row is washed cyan and an unplayed one is not, in BOTH themes | instrumented | `:app` `PlayedRowIsTintedTest` — reads a pixel inside the card's top padding (it read the corner until rows became inset cards, 2026-09-25), because a test of the colour function stays green if the modifier is dropped. Mutation-proven both ways, and again after the move |
| Nothing in the app truncates text | preflight (grep) | `tools/ci/preflight.py` — deliberately not a Compose test: a truncated `Text` reports its whole string to the semantics tree, so no text assertion can see it |
| The truncation guard's own holes (a `"*/*"` literal blinding it, a second `Ellipsis` spelling, a count-based allowance) | python | `tools/ci/preflight_text_test.py` — the guard is the only thing enforcing the rule, so it is guarded too |
| Compose tests never build a coroutine scope on `Dispatchers.Default` or `IO`: the (v1) test rule resumes Compose's collectors, and racily its recomposition, on whichever thread emits, so a worker-thread scope put composition on that worker and `PlayOnPickerTest` crashed CI at 48e556f1 (slot-table `ArrayIndexOutOfBoundsException` at activity destroy, after a `CalledFromWrongThreadException` in composition). The app's own scope is `Dispatchers.Main`, so a phone cannot do this | python + instrumented | `tools/ci/preflight_compose_scope_test.py` (6) and the guard in `preflight.py`; `StateReachesComposeOnTheMainThreadTest` (1; seen red 20 of 20 with a `Default` scope, 10 at 320x640@160 and 10 at the default size, the collector ran on `DefaultDispatcher-worker-N`; green 20 of 20 with a `Main` scope; the original `PlayOnPickerTest` passed 10 of 10 locally on the old scope, so only this test shows the fault deterministically); the five tests that had a worker scope use `mainThreadScope()` |
| A CHANNEL's rows surviving the v22 repair untouched | instrumented | `:core:database` `DownloadsMigrationTest` — both podcast tables hold channels too, and the episodes repair was scoped by nothing |
| A restored subscription keeping its publisher | JVM unit | `:app` `BackupServiceTest` |
| v22 repairing pre-existing podcast rows (and leaving video rows and orphaned episodes alone) | instrumented | `:core:database` `DownloadsMigrationTest` — `author` changed MEANING, so additive-only would have mislabelled every queued episode for ever |
| A feed's own publisher surviving storage | instrumented | `:core:database` `RoomSubscriptionStoreTest` |
| A refresh teaching an existing subscription its publisher | JVM unit | `:core:data` `DefaultPodcastRepositoryTest` — refresh re-saved the STORED source, so `toMediaSource` was reachable only by `subscribe` |
| The publisher surviving an export/restore | JVM unit | `:app` `BackupServiceTest` — the sixth persistence format, and the one v22 missed |
| The diagnostics line telling the two "no publisher" cases apart | JVM unit | `:core:data` `DefaultPodcastRepositoryTest` — its first version reported the opposite of the truth in the commonest case |
| Both names crossing the media session (`artist` + `albumArtist`) | instrumented | `:app` `PlayerMetadataTest` |
| The player page naming the show AND the network on screen | instrumented | `:app` `PlayerKeepsEveryControlTest` — the formatter test would stay green if `PlayerHeader` stopped passing it |
| What a resolution may change about an item | JVM unit | `:core:domain` `WithStreamFromTest` — the rule that stops views/dates being destroyed at play time |
| Views + dates on a **page-2** feed video | JVM unit | `:app` `VideosPagingTest` — where "scrolled down" can actually break |
| Views + dates crossing the media session | instrumented | `:app` `PlayerMetadataTest` — extras written but never read compile fine and deliver nothing |
| Views + dates on a row 60 deep, the last row, and one scrolled back into view | instrumented | `:app` `ScrolledRowMetadataTest` |
| Views + dates surviving the **database** | instrumented | `:core:database` `ItemFactsSurviveStorageTest` — queue and history; the boundary where they were dying |

| SABR carrying every content type it can | instrumented, live | `:app` `SabrPlaysAcrossVideoTypesTest` — five shapes through the real `SabrResolve` seam; 1080p30 VOD, 1080p25 kids, 480p30 on a 4K60 upload, live refused by name |
| How far SABR actually serves | instrumented, live | `:app` `SabrKeepsServingTest` — **bytes, not position**: this emulator's software decoder cannot hold 1080p, so a position bar would measure the machine. Measured 11.3MB in 6 fetches |
| Which formats SABR will really serve | instrumented, live | `:app` `WhatSabrWillServeTest` — re-measures the 60fps/webm refusals rather than trusting the recorded table, and is how live's missing `lastModified` was found |
| A live stream is refused, a VOD without `lastModified` is not | JVM unit | `:app` `ALiveStreamIsNotRefusedBySabrTest` — both halves, so relaxing one gate cannot silently hand live to a path that fetches and never plays |
| A SABR-only response surviving the gate | JVM unit | `:app` `InnerTubePlayerStreamsTest` — the response with no direct URLs is the one SABR exists for, and it was being discarded before SABR was asked |
| The queue fetching its own audio | instrumented, live | `:app` `AutoDownloadFetchesTheAudioTest` — queue it, touch nothing, find audio-ONLY on disk. The loop had unit tests; nothing proved the parts agree on a device |
| Casting fixes of 2026-11-13 (ADR 164): one starvation is one stall, a frozen picture steps down after 12 s (also one that began after a seek), two bufferings 0.6 s apart count once | JVM unit | `:core:cast` `CastStallJudgeTest`, `StallsBeforeStepDownTest` (the 0.6 s and 67 ms cases seen failing on the old counter) |
| Casting: the relay reads the next range ahead and serves it from memory, within a memory bound; a failed read-ahead falls back; every video request is logged (range, first byte, bytes, time, speed, aborted), the first three, every slow one or abort, a 30 s summary | JVM unit | `:core:cast` `VideoRelayTest` (a control with no read-ahead shows the same second request waiting 300 ms for the slow source), `ReadAheadStreamTest`, `RelayLogTest`. Not tested: `CachedUpstream` (needs a device `Uri`), the real throughput on a TV |
| Casting: a manifest that fails three times tells the user why and the stage is not marked done; a file with no tracks is told as its track list being at the end; the player says so for a local file (once per item, never while casting) | JVM unit | `:core:cast` `CastFailuresTest`, `CastManifestFailureTest`; `:core:playback` `NoTracksWatchTest`, `TrackSummaryTest`, `NoLostTailWhileCastingTest` (control: the phone's own player still claims the lost tail) |
| Casting: SubRip sidecars reach the TV as WebVTT; a downloaded film's two saved subtitle tracks are both listed; a slow torrent file list keeps being fetched and is waited for longer next time | JVM unit | `:core:cast` `CastStreamServerVideoTest` (2 new), `:core:data` `TorrentSidecarSubtitlesWaitTest` |
| PC screen: seek back/forward/next/previous are accepted, the seek bar's position reaches the phone only from a screen that said hello, stale reports are logged once per pair and ten in a row ask for the load again | JVM unit | `:core:playback` `ScreenCommandsTest`, `:core:cast` `ScreenLinkTest` (2 new), `StaleReportsTest`. The page itself and `PcScreens.seek` are Player/browser glue, checked on the stand-in |
| What Media3 does with an MKV whose Tracks come after its Cluster | instrumented | `:core:playback` `TracksAtTheEndOfAnMkvTest` (a control with the track list first, and the observed answer) |

## Verification reflexes (learned the hard way)

- **Verify on a device, not just the JVM.** The podcast RSS bug (Android's Expat
  parser rejecting `DocumentBuilder` bean toggles) passed every JVM test and only
  surfaced on the emulator. Same for the Cast crash (only when the full player
  opened) and the queue being inert in the mini player.
- **Check the source of truth**, not the surface: read the DB / prefs / session
  state (`dumpsys media_session`, SharedPrefs) after driving the UI.
- **kotlinx JSON present-null gotcha:** `obj["k"]?.jsonArray` throws on a JSON
  `null`; always `(obj["k"] as? JsonArray)`. Cover parser paths with a
  null/missing-key fixture.
- **Never reimplement the rule in the test.** Copying a decision into a test so it can stay a
  pure unit test makes a second implementation, and it is the *copy* that gets asserted. On
  2026-08-17 `PreloadOnWifiOnlyTest` held its own version of "which stream will play", pinned the
  wrong answer, and four green tests certified a bug the app had been logging on every item for two
  weeks (`preloadsWasted = 12` of 12). If the real rule needs Android to reach, extract it as a pure
  function and test *that* — do not retype it.
- **A threshold is a claim about what "working" means — make it one that can fail.** The three live
  YouTube tests all passed on 2026-08-18 while nothing in the app would play, because they asked for
  **1 second** of playback (`SabrPlaybackTest`), a **10KB** file (`LiveSabrDownloadTest`), and used a
  **19-second** fixture whose entire download fits inside the cap that had just been imposed. A bar
  that low cannot tell working from broken. `SabrCarriesAWholeStreamTest` asks for 80% of a 37-minute
  video instead, as a proportion of the stream's own declared length so it cannot rot.
- **Some breakage arrives without a commit, and no push-triggered test can catch it in time.** YouTube
  changed; the app did not. That needs a clock, not a pipeline: `tools/ci/youtube-canary.py` runs
  hourly on the Pi and reports state changes. See
  [youtube-requires-attestation](../todos/youtube-requires-attestation.md).
- **Live tests share one device, and the state they share is bigger than you think.** On 2026-08-18
  three separate contaminations surfaced within an hour of adding one live test:
  `SeekDeepIntoALongVideoTest` left a **97-minute download running** (`playNow` queues an item and the
  queue auto-downloads it); `LiveDownloadedVideoOfflineTest` left the **radios off**; and it leaves a
  **downloaded copy of the same video id** `LiveStreamPlaysToItsEndTest` streams, so recovery correctly
  played the file and a streaming test stopped testing streaming. Each passed alone. Each fix is a
  precondition — establish the network, delete the fixture's copy, cancel the download — never a
  loosened assertion.
- **Passes alone, fails in the suite ⇒ shared SAMPLED state, and confirm before calling it flaky.**
  `MeteredAudioSwitchDeviceTest`'s blip case failed only after its sibling (2026-08-17). `@Before`
  reset the visible setting, but `MeteredAudioSwitch` accumulates metered time on a **5-second
  sampler** and zeroes it only on a tick that *observes* an unmetered network — so the sibling's
  deliberately-banked 15 seconds carried, and the 6-second blip fired instantly. Running the class
  in isolation (green, 2/2, 70 seconds) is what told ordering apart from a real regression. The fix
  establishes the precondition (`awaitRearmed()`) rather than loosening the assertion.

## Adversarial audit

The whole codebase can be swept with a fan-out audit workflow
(find → multi-lens verify → synthesize). The targeted version has repeatedly
found real HIGH bugs; keep it in the toolkit for pre-release hardening.

## The core loop, on a device (2026-08-01)

`app/src/androidTest/…/playback/AutoAdvanceLoopTest` is the only test that exercises invariant
I1 — *when an item finishes, the next one starts* — with a real `ExoPlayer` reaching the real
end of real media. It exists because all three autoplay bugs of the previous week passed the
JVM suite: each component was correct against its fake, and the composition was not.

It plays a one-second silent WAV, generated at run time rather than committed, through the app's
own container and the `PlayHandle.Podcast` route — a local file handed straight to the
controller, so a failure is a failure of the loop and not of YouTube. Two cases: an item
finishing starts the next, and an item played a SECOND time advances again (report 0.1.258).

Run it with:

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.dewijones92.totum.playback.AutoAdvanceLoopTest
```

**The screen must be on and unlocked.** Android denies audio focus to a background app, and a
suppressed player never ends, so the test would be measuring nothing. It says so when it fails.

## Live-YouTube tests run through home broadband (2026-08-01)

`SabrPlaybackTest` talks to the live service, and a GitHub runner is a datacentre IP that gets
bot-checked — its first CI run came back `Unplayable`. It now runs through a WireGuard peer on
Dewi's Pi (dot-files `vpn-stack`, `wg-home`), so YouTube sees a residential IP, driven by
[`tools/ci/live-test-via-home.sh`](../../tools/ci/live-test-via-home.sh).

Three things about it are deliberate:

- **The peer can only reach the internet.** `wg-home` clients normally get full LAN access, and
  this key lives in a public repo's secrets. The Pi firewalls it
  (`vpn-stack/wg-home-init/10-ci-peer-lockdown.sh`), and the script **asserts** both that egress
  is the expected residential IP and that two LAN hosts are unreachable — failing the build if
  the lockdown ever stops holding, rather than proceeding quietly.
- **Neither the IP nor the key is ever printed.** This repo is public, so its logs are; the
  expected IP is itself a secret and only a verdict is logged.
- **It says whether it RAN or skipped.** "Finished 1 tests" and "BUILD SUCCESSFUL" look
  identical either way, so the one question the tunnel exists to answer was unanswerable from
  its own output until the script read the result XML and said which.
- **The tunnel is the runner's only road, so the script keeps GitHub off it and watches it (2026-11-27).** The peer's
  default route is the home connection, runner control traffic included, and the job was lost mid-phase on seven of
  thirteen nights. GitHub's runner-service ranges are routed round the tunnel after the egress and LAN checks, the tunnel
  MTU is 1380, a heartbeat line every 30 s reports tunnel bytes, handshake age, whether `api.github.com` answers, load and
  memory, and each live gradle run is under a `timeout` (25 and 15 minutes). That the tunnel was the cause is a hypothesis
  until a nightly's heartbeat lines say so.

It runs inside the emulator action's `script`, because that action kills the emulator the moment
the script returns — and as a file, because it rewrites backslash line-continuations inside
`script:` (its own log shows `sh -c \yes | sdkmanager`), which turned a wrapped gradle command
into a task named backslash.

## Test the wiring, not just the part (2026-08-01)

The recovery fix shipped with two tests of `VideoResolver.forget` — and neither covered the bug.
Removing the one line in `PlaybackQueue.replayCurrent` that calls it leaves both green while the
defect returns in full. Demonstrated, not argued: with the fix reverted, 39 tests ran and exactly
one failed, and it was the new one.

This is the same shape that let three autoplay bugs ship in a week. A component tested against a
fake proves the component; it says nothing about whether anything calls it, and "nothing calls
it" is the more common defect. **When a fix is one line of wiring, the test belongs where the two
pieces meet** — here, `PlaybackQueueTest`, counting real extractions through a real resolver.

The habit that catches it: after writing a regression test, delete the fix and watch the test go
red. If it stays green it is testing something else, however true that something is.

## Every flow that matters has an e2e in CI (2026-08-06)

Dewi: *"make sure you have e2e of all these flows (copyright free stuff for torrents ofcourse) in
the ci/cd please"*. Not a nicety — this app is used on a phone that is not in front of anyone, so a
flow with no e2e is a flow whose next regression is found by Dewi on a plane.

| Flow | Test | Runs |
|---|---|---|
| Downloaded podcast plays offline | `OfflineQueuePlaybackTest` | every commit |
| Downloaded **video** plays offline | `OfflineQueuePlaybackTest` | every commit |
| Offline, the queue skips what it cannot play and reaches what it can | `OfflineQueuePlaybackTest` | every commit |
| Torrent: search → prepare → queue → stream from the home server | `TorrentQueuePlaybackTest` | every commit |
| Torrent: downloaded → radios off → plays from the file | `TorrentQueuePlaybackTest` | every commit |
| Preload nominated, the held source PLAYED when its item starts (ADR 13), and released otherwise | `PreloadCommandReachesServiceTest` | every commit |
| Real yt-dlp download → radios off → plays from that file | `LiveDownloadedVideoOfflineTest` | residential-egress tunnel |
| The app fetching a stream ITSELF (SABR) → radios off → plays from that file | `LiveSabrDownloadTest` | residential-egress tunnel |
| SABR playback against live YouTube | `SabrPlaybackTest` | residential-egress tunnel |
| Auto-advance, stall recovery, metered switch | `AutoAdvanceLoopTest`, `StalledStreamRecoveryTest`, `MeteredAudioSwitchDeviceTest`, `AHeldPauseStartsPausedTest` (a pause during a rescue holds on the real player) | every commit |
| Smart skip-silence: the speech detector (Silero VAD in Kotlin) matches ONNX Runtime; Smart cuts noise Standard keeps, never loud non-speech, and works when switched on mid-stream | JVM unit | `:core:sound` `SpeechModelTest` (6), `SmartCutTest` (15, incl. dense and occasional dropped-chunk gaps, a detector started mid-speech, the withheld count, the detector's own thread, late chunks, switching on mid-stream at a non-zero offset, and a replaced track going quiet); on real speech in the opt-in suite, `RealSpeechSmartTest` (6) |
| **Audio quality on real speech** (opt-in, runs in CI only when this area changes): the silence cutter and the volume boost on a public-domain LibriVox reading, as mastered and 6-30 dB down with hiss; pauses removed vs speech energy lost, a quiet guest after a loud host, words after a burst, equal loudness at every level, never a clipped sample, how cleanly the gain changes (first second, settled, whole minute), claps over quiet speech, cut then boost, chunking, stereo = mono, no clicks | `:core:sound` `…playback.audioquality.*` (32): `RealSpeechCutTest`, `RealSpeechBoostTest`, `RealSpeechChainTest`, and, since 2026-10-31, `RealSpeechLagTest` (5: speech within 4 dB of its settled loudness 100 ms after an item's first word and after a long pause in Auto and Even out, a passage 20 dB down lifted within 400 ms, starting up never clips, the first word stays clean). Run with `./gradlew :core:sound:test -Ptotum.audioQualityTests` (needs `ffmpeg`). Mutation-checked: no look-ahead, over-cutting, under-cutting, no boost warm-up, an unsmoothed limiter and a doubled target each fail 2-5 tests | `.github/workflows/audio-quality.yml`, on a push touching `Silence*`, `*Boost*`, `Lookahead*`, `Speech*`, `Vad*`, the fixture, the suite or `build.gradle.kts`; preflight fails if a source the suite imports would not trigger it; a run that executes zero tests fails |
| **Exsurge et Disce** (opt-in, runs in CI only when this area changes): the state machine (every state and event, active hours across the weekend and the clocks going back, escalation, snooze cap, steps and counter resets, the break and its cue, pause once a day), stats, streak and ranks, the codec, the controller end to end on fake ports; on the device, clips decode, the summons and banner notifications (Off actions, re-post, boot/update re-arm and foreground-to-idle handover), disabled one-off reminders through persistence/snooze/steps/skip/miss, the destination launch, the faces, and GO/Just walk/Continue Totum/Skip from the real takeover; the break length is fixed at GO (a mid-break setting change does not move it) and the takeover's chips set it; the Exsurge screen's status card shows the banner's text and buttons in each state; Continue Totum resumes a paused podcast or keeps video playing at the same position during the walking break, and respects a later manual pause | `:lib:exsurge` (144 on 2026-11-20), `:app` `…exsurge.*` JVM (41) and instrumented (26; run them at 320×640 too, the CI emulator's size). Run with `./gradlew :lib:exsurge:test :lib:exsurge:koverVerify :app:testDebugUnitTest -Ptotum.exsurgeTests` and `connectedDebugAndroidTest -Ptotum.exsurgeTests -Pandroid.testInstrumentationRunnerArguments.package=com.dewijones92.totum.exsurge` | `.github/workflows/exsurge.yml`, on a push touching `lib/exsurge`, any `exsurge` package or resource, or the seams it leans on; preflight fails if one would not trigger it; a run that executes zero tests fails. `PlaybackInterruptionTest` (8) is in `:core:playback` and runs in the ordinary gate |
| Fast switch to video (ADR 11): a resolve is reused until 30 min before its URLs expire (query or path `expire`), and keeps 10 min when they say nothing; a YouTube video playing from its audio copy (queue or Library) has its picture readied, a podcast or a streamed or fully downloaded video does not, and nothing is spent on a metered network; the bridge logger notes the player build so older solver caches are pruned, and times each extraction step | `AResolveLastsUntilItsUrlExpiresTest` (4), `AnAudioCopyReadiesItsPictureTest` (5), `SponsorBlockRunsAlongsideExtractionTest` (1), `ReadyAheadTest` (8), `InteractiveFirstEngineTest` warm-up forwarding, `totum_ytdlp_test.py` step/build tests | every commit (the Python suite via preflight) |
| Lookups survive restarts (ADR 11 item 10): a saved lookup is reused after a restart with no extraction and no SponsorBlock call, one near expiry is not, and a damaged file is removed; the store keeps the newest 30 | `LookupsSurviveRestartsTest` (5) | every commit |
| V8 challenge solver (ADR 12): the generated JS runs in a real engine (node) — full solve keeps the player, the next solve comes from memory, a third build evicts the oldest in the isolate too, an error keeps nothing, a failure resets everything; yt-dlp asks V8 before QuickJS, falls back on a V8 failure, preloads the newest cached players at warm-up; the device's V8 gives node's answers for a real player | `V8ChallengeRuntimeTest` (8, needs node), `V8ChallengeRuntimeFailureTest` (2), `totum_v8_provider_test.py` (9, real yt-dlp), `V8SolvesLikeNodeTest` (instrumented) | every commit (Python via preflight, which CI gives yt-dlp) |
| Fast-path extras (ADR 11 items 11-13): every extraction shares one request director and cookie jar and closing one keeps the pooled session; caption translations are kept only for the app's languages and the spoken ones, and a pruning failure never breaks the extraction; the video starts while the account session is still opening; a play reads the account's positions ahead without a second fetch | `totum_network_test.py` (3), `totum_captions_test.py` (5), `TheAccountSessionDoesNotHoldUpPlaybackTest` (1), `AccountResumePositionsTest` refresh-ahead (2) | every commit |
| Playback start (ADR 13): a 403 on a URL under 15 s old is retried when YouTube accepts it, a real player plays it promptly while Media3's default policy fails the same URL (control), a replay that will use the copy on disk does not extract first (red first), a finished download takes over the stream at the same place unless it would drop a watched picture, and recent routes are kept for reports | `AYoungStreamUrlIsWaitedForTest` (6), `AYoungUrlPlaysWhenYouTubeAcceptsItTest` (2, instrumented), `ADeadStreamWithACopyPlaysTheCopyAtOnceTest` (2), `AFinishedDownloadTakesOverTheStreamTest` (3), `RecentRoutesTest` (1) | every commit |
| A failed side-loaded subtitle load does not send the item back to the start (report 0.1.597): with the first subtitle fetch timing out, a real player jumps to 0 (control) and the guard puts it back | `UnaskedRewindTest` (2), `ASubtitleFailureDoesNotRestartTheItemTest` (2, instrumented) | every commit |
| Batch 4 (2026-10-14): a group asks before downloading; shuffles can start at random points; queue next/previous in the app (notification and media keys built, not covered by a test); the video page blacks out when idle; the radio is endless and labelled; song rows and Details; four downloads at once | `GroupDownloadsTest` (4), `QueueAutoDownloaderTest`, `RandomStartsTest` (3), `QueueGroupPlaybackTest`, `MusicRadioTest` (8), `EndlessLabelTest` (3), `SongFactsAndDetailsTest` (4), `DefaultDownloadManagerTest`; device: `GroupDownloadAskTest` (2), `QueueSkipAndBlackoutTest` (4), `ShuffleAllActionTest` (4), `GroupHeaderShufflePlayTest` (4), `AnOriginalLanguageTrackShowsCuesTest` (2) | every commit |
| A subtitle refused with 429 does not freeze the picture and sound (report 20261014T181056): the refusal loads an empty subtitle, so a WAV plays 25 s with no rebuffer (before: stuck at 6.0 s); a dubbed video offers `en-orig` over a translation into English | `ARefusedSubtitleDoesNotStarveThePlaybackTest` (1, instrumented), `SubtitleRefusalTest` (3), `SubtitleParsingTest` | every commit |
| Background playback (ADR 14): a pause longer than Media3's 10 minutes keeps the service in the foreground for two hours; a stopped or empty player, or one that never played, is not held; whatever Media3 asks for is granted | `AForegroundHoldOutlastsMedia3Test` (5); on the emulator, `dumpsys activity services` shows the paused service still foreground past 10 minutes (manual, 2026-10-07) | every commit |
| Learned young-URL window (ADR 13 item 1, 2026-10-07): with no evidence it waits the measured 4.8 s; a later refusal moves the wait just past it; an acceptance at or above the latest refusal caps it, an earlier one does not pull the wait under the refusals; evidence older than 6 h is forgotten; it never waits past the young limit; the retry schedule follows it (red first against the fixed window) | `TheYoungUrlWindowIsLearnedTest` (9), `AYoungStreamUrlIsWaitedForTest` (6) | every commit |
| Sponsors on disk (ADR 16): a new download is not cut and records it, one asked to cut says so; the finished download is handed on to store its segments; a 404 is "none", a failure to ask keeps what is stored; a file cut before v25 is never looked up; an uncut full or audio copy plays with its stored segments and picks up newer ones (mutation-checked); migration v25 marks existing downloads cut; segments survive a state rewrite | `EngineDownloadStrategyTest` (+2), `DefaultDownloadManagerTest` (+1), `SponsorBlockSegmentSourceTest` (+3), `SkipSegmentsOnDiskTest` (4), `DownloadedMediaTest` (+3), `ADownloadedVideoSkipsSponsorsLiveTest` (2), `DownloadsMigrationTest` (+1, instrumented), `RoomDownloadStoreTest` (+2, instrumented) | every commit |
| Before/after soak of real playback (CLAUDE.md, "soak it against the build before"): ten videos from past reports played as shared links on `totum-api35`, previous build vs the change — start time, quality, video decoded, 403s, stalls, underruns, the 360p/TV fallback, disk fallback | `tools/emulator/soak.py run` + `compare` | before every playback/extraction push (manual; needs the signed-in emulator) |
| UI frame cost while playing (ADR 61): frames, frames over 16/50 ms, worst frame and main-thread time over 15 s, with the full player open over an 1,800-item Queue or flinging through it; run the previous build into the same directory to compare. A row redrawn by another item's progress or download: `RowReadsOnlyItsOwnStateTest`; five position ticks with the Queue under the full player redraw no screen: `PlaybackTicksRedrawNoScreenTest` (counts from `CountRecompositions`, also in every 30 s snapshot); a seek-bar drag survives a tick: `SeekSurvivesATickTest` | `tools/emulator/ui-perf.sh <apk> <player\|scroll> <out-dir>`; `RowReadsOnlyItsOwnStateTest`, `PlaybackTicksRedrawNoScreenTest`, `SeekSurvivesATickTest` (instrumented); `PlayingEqualiserTest` (paused frame clock), `PlayingSignalTest` | by hand before a UI push that touches the shell, the player or rows; the test in `connectedDebugAndroidTest` |
| Start latency: a start is timed from play() to first sound and first picture, and from the user's tap when there was one (switch to video/audio, from the row or the player); said once per play; a stale or used tap is not blamed | `:core:playback` `StartLatencyTest` (4, JVM) | every commit; the emulator measurements of 2026-10-06 are in `docs/todos/slow-switch-and-channel.md` |
| How an item ended: `item-end` reports how much sooner than real time the last 10 s finished (silence cut, SponsorBlock seek, short stream), paused time and speed excluded; an item left early says so; the last five kept for the report | `:core:playback` `ItemEndWatchTest` (8, JVM) | every commit; the emulator evidence run of 2026-10-06 is in `docs/todos/queue-items-feel-early.md` |
| Skip-silence really cuts: WAV/MP3/AAC podcasts, after a seek, at 2x, video, the drawn frames follow the sound, a boosted quiet podcast is still cut, and the sound breaks up at no more than two separate points | `SilenceIsReallyCutTest` (device; since 2026-11-28 it pins PlaybackMode.VIDEO in setUp so a metered or not-yet-validated network cannot route the video as sound only, seen red on the emulator with `listen=true`), `SilenceCutterTest` (JVM: PipePipe's 150ms/40ms rule, bit-exact sound, faded join, exact skip count, chunk-size independence, heard-time accounting); `RadioRecoveryTest` and `DeviceRadios` (`goOnline` and `goUnmetered` share one `RadioRecovery`; `goUnmetered` returns whether it worked and prints nothing, and no test calls it now) | every commit |
| A quiet podcast is made loud with ZERO samples clipped, incl. across transients; an onset keeps its shape (look-ahead limiter); 30 dB too quiet comes up to the target; speech is at its loudness within a tenth of a second of the first word; the boost holds the sound back at most 20 ms | `LoudnessBoostTest` (JVM maths), `BoostingAudioProcessorTest` (Media3 buffers) | every commit |
| Screen brightness set by swipe survives going fullscreen and coming back | `BrightnessSurvivesFullscreenTest` | every commit |
| A video with an auto-dub plays in your language, and the track menu overrides it | `AudioTrackTagTest`, `AudioLanguageSelectionTest`, `VideoQualityTest`, `AudioTrackSelectionTest`, `AudioTrackMenuTest` | every commit |
| Fullscreen survives an auto-advance, including a stream that fails and re-resolves | `VideoPresenceTest`, `FullscreenSurvivesTheNextVideoTest` | every commit |
| The swipe brightness applies in fullscreen and nowhere else | `ChosenBrightnessTest`, `BrightnessIsFullscreenOnlyTest` | every commit |
| Speed, quality and audio track are still what you chose on the next video | `ReportedSpeedTest`, `StreamChoicesTest`, `ChoicesSurviveTheNextVideoTest` | every commit |
| The CLI parses what you type, picks the right stream and calls the player correctly | `CommandParsingTest`, `CliBehaviourTest`, `PlayerCommandTest`, `ProcessYtDlpEngineTest` | every commit |
| The CLI against real python, real yt-dlp and live YouTube | `LiveExtractionTest` | `RUN_LIVE_EXTRACTION=1` only |
| YouTube Music search parses, maps and reaches the screen above videos | `MusicSearchParserTest`, `InnerTubeMusicSearchSourceTest`, `SongSearchSectionTest` | every commit |
| YouTube Music against the live API | `LiveMusicSearchTest` | `RUN_LIVE_MUSIC=1` only |
| A YouTube video played from a download still reports to the account | `PlayedPillarIsTheItemsTest`, `WatchHistorySyncTest` | every commit |
| Search is attributed when signed in, and never worse when it cannot be | `AuthenticatedSearchTest` | every commit |
| The account token is attached to every client that accepts one, and no others | `AuthAttachedByIdentityTest` | every commit |
| A video whose stream keeps failing is retried afresh when you tap it again, rather than skipped on sight | `StreamRecoveryTest`, `TappingAFailedItemAgainTest` | every commit |
| A failure for an item the queue has moved on from is dropped, never replayed onto the NEW item | `StreamRecoveryTest` | every commit — seen twice in CI as `StalledStreamRecoveryTest` buffering forever at the previous item's position |
| SABR resolves from the embedded player first and falls back to ANDROID with a reason; the session declares the client its endpoint came from | `InnerTubePlayerStreamsTest`, `SabrSessionDeclaresItsClientTest`, `PlayerTimestampScaleTest`, `EmbedHostFlagsTest`, `VisitorIdSourceTest` | every commit |
| The stream echoes server contexts, honours a requested backoff (bounded), and treats an empty answer before the first byte as a handshake, not a gap | `TheStreamEchoesServerContextsTest`, `TheStreamHonoursBackoffTest`, `AHandshakeIsNotAGapTest` | every commit |
| The SABR request's playback rate is a float on the wire and a sticky resolution goes in fields 16/21 only when set | `VideoPlaybackAbrRequestTest` | every commit |
| A queue row is removed from its ⋮ menu — exactly that row — and put back by Undo, with the playing item still playing; a swipe removes nothing | `QueueRemoveTest` (instrumented), `PlaybackQueueTest` | every commit — the swipe was withdrawn on 2026-09-15 after it twice removed several rows at once, so the gesture being inert is itself asserted |
| A grip on the REAL queue screen drags its row, about one place per row of travel | `QueueRowDragTest` (instrumented) | every commit — `ReorderAutoScrollTest` drives a synthetic list, so nothing watched where `Modifier.reorderable` is attached in the screen itself, which is exactly what broke on cbf9916 |
| The dragged row staying within 24dp of the finger across group headers (red on the hand-rolled drag at 88–90dp) | `QueueRowDragTest` (instrumented) | every commit — ADR 40; steps every frame, because skipping frames showed a spike the screen never draws |
| A group header dragging its whole group; a drag held at the bottom scrolling past a screenful; a drag surviving the queue growing under it | `QueueRowDragTest` (instrumented) | every commit — the auto-scroll case caught a 1dp top spacer stalling the library's edge scroll |
| Group menu: Move to top and Play next move the whole group; Shuffle the order of groups keeps each group together | `QueueGroupMenuTest` (instrumented) | every commit |
| Group blocks, move to top/bottom/next, shuffle inside, shuffle order, and drag keys to queue moves | `:app` `QueueGroupMovesTest` (JVM) | every commit — pure functions in `queue/QueueGroupMoves.kt` and `queue/QueueDrag.kt` |
| Music ⇄ talk: where a tap goes (left last, next, nearest above, Recently, nowhere), and the switcher end to end incl. the notification tap | `:core:domain` `SwitchTargetTest`, `:app` `ListeningSwitcherTest` (JVM) | every commit — ADR 42; the notification button itself checked by hand on totum-api35 |
| Stats: what counts as a listen, totals, periods, bars and their drill-down, top lists, heatmap, streaks, Exsurge/nudge/alarm/app-use totals, the log codec | `:lib:stats` `ListenStatsTest`, `SideQuestStatsTest` (JVM) | every commit — ADR 44 |
| Stats recording and page: heard time and pauses, a play recovered after the process dies, periods and both drill-downs | `:app` `ListenRecorderTest`, `StatsViewModelTest` (JVM) | every commit — the page itself checked by hand on totum-api35 |
| Phone use: settling usage events once and in halves, first app, screen sessions, today/hour/day buckets across DST and local midnight, the gap, trend, first apps, the unlock-nudge decision and every block | `:lib:stats` `PhoneUseStatsTest`, `UnlockNudgeTest` (JVM) | every commit — ADR 160 |
| Phone use hub and page: sync idempotence and the seven-day first reach, no Usage access, the nudge shown or held back by each block, listening only while on, the Stats section and its drill-downs, Android event types | `:app` `PhoneUseHubTest`, `UsageEventKindsTest`, `StatsViewModelTest` (JVM) | every commit — the screens and the real unlock broadcast checked by hand on totum-api35; no instrumented test |
| A stale Undo does not put an entry back that has since been queued again | `PlaybackQueueTest` | every commit — two rows under one LazyColumn key is a crash, not a cosmetic fault; found by an Astra review of the removal change |
| The n-solver keeps yt-dlp's preprocessed player between solves and prunes old builds; answers are memoised per build | `SolverPlayerCacheTest` (Python, via preflight), `MemoisedNSolverTest` | every commit |
| The SABR reader claims the header end time of what it holds contiguously, and re-asks the same time when an answer was spent on another format or was a resend of our own | `TheClaimFollowsTheHeadersNotTheByteRatioTest`, `AnAnswerSpentOnAnotherFormatIsNotAGapTest`, `AResendOfOurOwnFormatIsNotAGapTest` | every commit |
| A row's date is an anchored instant that ages with the clock, YouTube's wording parsed both long and short, a resolution fills a missing date, and a shared row learns its facts | `PublishedAgeTest`, `WithStreamFromTest`, `BridgeJsonTest`, `MediaItemSubtitleTest`, `PlaybackQueueTest` | every commit |
| The tracking TV call declares the signature timestamp on the TV scale (20697001), and the stream-giving downgraded TV call the web scale with SmartTube's agent and `isInlinePlaybackNoAd` (ADR 49: on the TV scale its links all 403), as does the WEB call | `PlayerTimestampScaleTest`, `SignatureTimestampTest`, `HttpYouTubeWatchHistoryTest` | every commit |
| Progress the account could not be told about is HELD and sent the moment a sender works — offline listening included | `ProgressOutboxDrainTest`, `RoomAccountProgressOutboxTest` (emulator) | every commit — the send used to be fire-and-forget and 0.1.477 shows sixteen minutes of offline listening end `fin=true -> NoSession` and vanish |
| A row shows a video watched elsewhere as watched-so-far, by the same rule resume uses | `AccountAwarePlayStateTest` | every commit — the Sutton report: half-watched on the website, blank row here |
| Resuming never waits on the account for long, and not at all offline — so the next item plays | `AccountResumePositionsTest` | every commit — report 0.1.477 "why the next video not playing??": six plays, no transition, the account read hung with no network. Proven to fail with the bound removed |
| Giving up on a failed stream does NOT move the queue on when "auto-play next" is off | `StreamRecoveryTest` | every commit — end-of-item advance and the stall watchdog honoured the setting; recovery did not |
| A row given no download callbacks still downloads through the app-wide actions | `MediaItemRowKeepsActionsTest` (emulator) | every commit — Related, Notifications and Search drew a control with `{}` behind it |
| A shared link that cannot be resolved is queued by its id, not lost; a non-video link is dropped with a line | `SharedLinkTest` | every commit — report 0.1.477: shared offline, 53s of retries, vanished |
| A share with no link says "No link in what was shared"; the log describes a share by type, stream and text length only | `SharedLinkTest` (`describeShare`, `shareFeedback`) | every commit — finding 151 |
| The screen stays on for a playing video, and for a paused full-screen one only while charging | `ScreenAwakeTest` (the rule; the helper and the Shorts reel need a device) | every commit — Batch B |
| Exsurge keeps the last 20 settings changes with source, diff and time, across a restart, and notices a change made behind its back | `:app` `ExsurgeControllerTest`, `:lib:exsurge` `SettingsLogTest` (opt-in exsurge phase) | `-Ptotum.exsurgeTests` — finding 160, ADR 162 |
| Restart clock from the Exsurge summons page | `ExsurgeTakeoverFlowTest` (instrumented, compiled not run) | owed on a device — ADR 117 |
| Exsurge: five steady minutes of walking are a finished break (each minute at least the threshold from the stretch's first step; a slow minute, a gap or fewer than five minutes is not; a counter reboot is rebased; an older reading is ignored), credited in the day tally and laurels, never while Off, Paused, Dormant, summoned, rising, on a break or with a manual one-off and the schedule off; the walk reset remembers when; the banner line, chip, ring and mood say walking for two minutes; old saved state and settings still decode | `:lib:exsurge` `SteadyWalkTest`, `ExsurgeMachineTest`, `ExsurgeSupportTest`; `:app` `ExsurgeControllerTest` (readings in, a credited break out; a gap; schedule off; a summons drops the stretch; the diagnostics line); `ExsurgeStatusCardTest` (instrumented) | `-Ptotum.exsurgeTests` — ADR 181. The tracker, machine and line tests were seen red against stubs |
| Exsurge summons sliders: the break slider reaches every old chip and every settings value; the snooze slider moves in fives and falls back to ones for an off-grid length so it shows the real number; a moved slider writes the one setting and the snooze that follows uses it | `:app` `SummonsSlidersTest`; `ExsurgeTakeoverFlowTest` (instrumented, `SetProgress`) | `-Ptotum.exsurgeTests` — ADR 181 |
| Exsurge history notes an `enabled` flip within two seconds of the last one, with the gap, the previous source and the state | `:app` `ExsurgeControllerTest` | `-Ptotum.exsurgeTests` — ADR 181 |
| On a video a long silence cut is released as clock jumps of at most 400 ms; audio-only is not capped | `HeardSilenceAudioSinkTest`, `HeardClockTest`, `SilenceCutStatsTest`, `SilenceCutPauseFramesTest` (and `SilenceIsReallyCutTest` on a device for the picture) | every commit — finding 129, ADR 163 |
| A share plays when shared and never when Android replays it (Recents, or a rebuilt activity) | `SharedLinkTest` (the rule), `ReplayedShareIsIgnoredTest` (instrumented, drives `MainActivity`) | every commit — reports 0.1.346 and 0.1.514; the instrumented test is red against the 0.1.514 build |
| Every report carries SABR, media filter, skip categories, home-server presence outbound-sync state, and how many reports are waiting on the phone (and their size) | `DiagnosticsContentTest` (emulator) | every commit |
| State dump (ADR 159): gzip with backup, state and preferences; no home-server, Prowlarr or YouTube token, cookie or home host survives (seeded in preferences, event text and the backup); credential files left out whole; the backup in it restores with the live queue; the dump read back from a real signed-in emulator held none of its four secrets | JVM unit `StateDumpTest` (6); by hand on `totum-api35` with `DEBUG_DUMP_STATE` | every commit; the emulator check by hand |
| Report upload rules: the "send to my home server" setting off posts nothing and keeps the file (red when its check is removed), a person's send bypasses it, signed out, test run, non-fatal reports bring no dump, "Send my state" results; since 14 Nov 2026 (ADR 159) the state carries its report's id (`X-Totum-Report-Id`), a failed or ungathered state keeps the report and its `.receipt` pending together, the retry sends only the state, nothing is sent twice, two reports in a run share one gathered dump, a 413 or 400 is not retried and is logged with its code, five failures give up loudly, a dump over 31 MB is not posted, a reply with no id sends an unlinked state, an unreadable receipt never reposts the report | JVM unit `DiagnosticsUploaderTest`, `ReportReceiptTest` (5), `ReportSinkTest` (real MockWebServer) | every commit |
| Reports reach the Pi on their own (ADR 206, 4 Dec 2026): a send that failed goes later with no launch and no tap once the network is back (a fake scheduler, then a BACKGROUND drain; both a bad-link timeout and no network), reports go before states newest first, a pass whose reports got no answer builds no state, a timeout on one report does not stop the others, a pass stops at its time budget and says how many it left, attempts made offline do not use up a state's five, a saved state is sent without being built again and is deleted when nothing is owed, a report whose reply was lost goes again with the same key, the gz path is `/ingest/gz` with a key header and an old sink's 404, a 200 with no report id or a redirect is not trusted, 503 and 413 are not read as "no gz path", the gz path is tried again after an hour, a delivery by a non-tap drain is announced and a tap's is not, Settings counts waiting reports and says when nothing will send them by itself, the background verdict, the unique-work decision, the network-return nudge (baseline, flap gap, nothing waiting), the store's 50 / 40 MB / 14 day caps with every drop logged, the call budget's floor and ceiling | JVM unit `DiagnosticsUploaderTest`, `ReportSinkTest`, `ReportDrainTest`, `StateCacheTest`, `DiagnosticsStorePruneTest`; sink `tools/crashlog-server/tests/test_ingest_gzip_and_keys.py` (13: gz body, bounded gunzip, a repeat key returns the first id for reports and unlinked states, no key stores as before, the old plain post unchanged) | JVM tests every commit; the sink's Python tests are run by hand (`python3 -m unittest discover -s tools/crashlog-server/tests`), CI does not run them; the unique-work policy and WorkManager itself are NOT exercised off a device |
| Crash screen: a crash is recorded with its whole trace and causes and the report's name, an unreadable record is no crash, a newer replaces an older, no screen in a test run; the GitHub body keeps the whole trace and the link the part that fits | JVM unit `CrashRecordsTest` (7), `GitHubReportTest` (5 new); the screen itself by `DEBUG_CRASH` and a screenshot on `totum-api35` | every commit; the screen by hand |
| `tools/emulator/load-state.sh`: refuses a device that is not `totum-api35`, a build without the receiver and a file that is not a dump; loads a dump through the app's own restore and leaves the YouTube sign-in file in place | by hand against `totum-api35` (a modified dump's playlist, queue and setting read back in a fresh dump) | by hand |
| The crashlog server's state dumps: unlinked ones keep only the newest five, reports untouched, bad gzip, wrong kind, oversize and path-climbing names refused, `/ingest/state`, `/api/states`, `/state/latest`; linked dumps (ADR 159, 14 Nov 2026): a dump is stored under its report id (header or `?report=`), kept while the report is unconsidered however many others arrive, deleted the moment a finding is added or judged, the report triaged or a whole exception triaged (and the log names which dump and why), not stored for an already-considered report, a duplicate is kept once, an unknown report is 404 and a malformed id 400, an old upload with no id keeps the newest five, the size budget drops the oldest loudly and never the newest, a pruned report's dump and a start-up sweep, `/api/considered` says `has_state`, `/api/report/<id>/state`; screenshots and note counted at ingest and backfilled at start-up, `/api/report/<id>/brief` and `/screenshot/<n>` (`test_report_brief.py` 12) | `tools/crashlog-server/tests/test_states.py` (20), `test_state_endpoint.py` (5), `test_report_states.py` (21); the last two need fastapi and httpx | by hand in a python venv or the server's image (see the server README); not in CI |
| The crashlog server's findings: a report is considered only when every finding is judged, a shared verdict becomes the report's, an update keeps what it was not given, pruning takes findings with it; `/api/considered` with `unconsidered=all` lists every unconsidered report whatever its age, and its server-wide `unconsidered_total` / `unconsidered_hidden` ignore the window; `triage.sh considered` with no date asks for all of them, a date is only a window, the footer gives the server-wide count and a `🚨` line when a window hides one, and an old server is called out (against a fake `ssh`) | `tools/crashlog-server/tests/test_findings.py` (10), `test_triage_script.py` (5) | by hand, in the server's image on the Pi (see its README); not in CI |
| A video whose stream will not play falls back to the copy already downloaded, rather than being skipped | `PlayRouteTest`, `StreamRecoveryTest` | every commit |
| Taps during a slow extraction start playback once, and the newest one wins | `OnlyTheNewestPlayWinsTest` | every commit |
| A resolve that lands late cannot take playback off a file it has already started — whatever route the newer play took | `AStaleResolveDoesNotClobberPlaybackTest` | every commit |
| A 403 on a URL whose lease is still good is a refusal, not an expiry, and gets one retry rather than three | `StreamLeaseVerdictTest`, `ARefusedStreamStopsRetryingTest` | every commit |
| A download that fails is tried again by itself, without waiting for the queue to change | `AFailedDownloadIsTriedAgainTest` | every commit |
| Several queued items download at once, and never more than the lane limit | `QueueAutoDownloaderTest`, `AutoDownloadFetchesTheAudioTest.severalQueuedItemsAreFetchedAtOnce` | every commit + live phase — the unit test proves the scheduler hands out lanes, the live one that the real graph acts on it (the failure if it does not is invisible: everything still downloads, just one at a time) |
| Two callers claiming the same item start ONE download | `DefaultDownloadManagerTest`, `SeveralSharedLinksAllLandTest` | every commit + live phase — needs a store that commits a moment late, as Room does; against a synchronous one the race is unreachable and the test passes against broken code |
| Several links shared into the app in quick succession all land, each fetched once | `SeveralSharedLinksAllLandTest` | live phase — asserted from the app's own `[download] start` trail, because two downloads of one item leave exactly one row behind and the damage is invisible afterwards |
| A download interrupted by the app being killed is retryable, not deleted | `DefaultDownloadManagerTest` | every commit |
| A `Downloading` row with nothing running it is restarted at run time (at most twice, then Failed), never while it is really running or being cancelled, and once when two recoveries race (ADR 197) | `StrandedDownloadsTest` (5) | every commit |
| Every auto-download skip is counted in one summary line per pass, a 6,164-item queue is one line, and a stranded row is recovered and named (ADR 197) | `QueueAutoDownloaderSkipsAreCountedTest` (6) | every commit |
| A part-fetched download is continued, and never corrupted by continuing it | `AnInterruptedDownloadResumesTest` | every commit — the range asked for, progress counted from what is on disk, a server that ignores the range, a 416, a dropped connection keeping its bytes, and the non-resumable route |
| Downloads hold the process open, as a real foreground service, and let it go afterwards | `DownloadsHoldTheProcessOpenTest` | every commit (emulator, no network) — Android's own rules about which processes keep running; a JVM test can say nothing about it |
| Automatic downloads stop the moment the network or the setting says so, mid-pass | `QueueAutoDownloaderTest` | every commit |
| The auto-download pass asks the network gate only before a fetch, never for each item it passes over (the 0.1.762 two-second freeze); a stalled main thread is logged with where it was (ADR 100) | `QueueAutoDownloaderTest.the network is asked about only before a fetch…`, `MainThreadStallsTest` (7), `QueueAutoDownloaderTest.a failed item waiting on a disallowed network keeps its retries`; `MainThreadWatch` itself, the `flowOn` moves and the channel parse are untested | every commit |
| A podcast feed is parsed off the thread that asked for it | `PodcastFeedParsedOffTheCallerTest` | every commit |
| Torrent results carry trust chips (uploader standing from apibay merged by info hash, YTS official, release group, health, red flags), flagged ones sorted down before the cap, and a program among prepared files is named | `TorrentTrustTest` (9), `ApibayTest` (4), `HttpHomeTorrentServerTest` (merge), `TorrentSearchSourceTest` (2); device: `TorrentTrustChipsTest` | every commit |
| A torrent result shows what you watched (by hash, or another copy by name), a tap resumes at the file in progress or the next unwatched, the episode picker marks files, a quality chip is read from the name | `TorrentProgressTest` (10), `TorrentsSeenTest` (3), `TorrentTrustTest` (quality, and title words raising nothing), `PlaybackQueueTest` (start part-way); device: `TorrentTrustChipsTest` (2) | every commit |
| A rescue for B that is still waiting on a bad link never replays B after you went back to A (ADR 210): the hung refresh is cancelled, a refresh that ignores the cancel is still refused at `play`, a rescue asked about an item that is no longer current is dropped before it asks the source to refresh, and a rescue for the item still playing replays it as before | `AStaleRescueDoesNotReplayAnItemYouLeftTest` (4); `APauseDuringARescueSurvivesItTest` (8), `ReplayRefreshesTheSourceTest` (3) and `StallWatchdogTest` still hold; a torrent stream still fetching subtitles never starts over a podcast tapped after it: `ASlowSubtitleFetchDoesNotStartTheStreamOverANewerPlayTest` (2) | every commit |
| A stalled torrent holds its place; an HLS playlist is never held by the preloader; the stall watch reports it is alive | `StallWatchdogTest`, `DefaultDownloadManagerTest` (2), `PreloadUrlTest` (2), `MainThreadStallsTest` | every commit |
| A bad network pauses a download and never fails it: a timeout pauses and later lands, only one retry mechanism fires per item, attempts with no connection do not use up the allowance, a permanent error still fails, a hand-started download goes on over mobile data and an automatic one waits for Wi-Fi when only Wi-Fi is allowed, Retry tapped on a paused row tries now, and the held bytes survive a timeout and are dropped on success, a permanent failure, a full disk or when stale (ADR 212) | `ABadConnectionPausesADownloadTest`, `RetryPolicyTest` (6), `AnEngineDownloadKeepsItsBytesTest` (6), `DownloadFailureCauseTest` (10), `StrandedDownloadsTest`, `AFailedDownloadIsTriedAgainTest` (5), `QueueAutoDownloaderTest` | every commit |
| A download says why it is not moving: waiting for a slot (how many ahead), looking up the stream, waiting for signal or Wi-Fi with the bytes kept, trying again in N; a paused row is not hidden as "waiting for a free slot", a batch's strip counts those waiting for signal, and the Pi lists a retrying row as waiting (ADR 212) | `TransferTest` (+4), `DownloadNoticeTrackerTest` (+1), `APausedDownloadIsNotWaitingForASlotTest`, `EpisodeBatchProgressTest` (+1), `APausedDownloadShowsAsWaitingAtHomeTest`; device: `TransferTextTest` (+3) | every commit (device: with the nightly) |
| yt-dlp is given the bad-link options (retries, fragment retries, socket timeout, resume, retry back-off) by the bridge, for the phone and the Pi alike (ADR 212, ADR 189) | `totum_ytdlp_test.py` `BadLinkDownloadOptionsTest` (4) | every commit |
| The Downloads page shows one section at a time (In progress with waiting and retrying, Failed with Retry all / Clear all, On the phone) and opens at the section a notification names; each running download has its own notification | `DownloadNoticeTrackerTest`, `DownloadManagementTest` (retry all, clear all); device: `DownloadsSectionsTest` (2) | every commit |
| A group page shows its last list at once while it refreshes, the load finishes even if the page closes, and a reopen joins it | `GroupFeedTest` (2) | every commit |
| Torrent results filter by resolution and trusted uploaders, and "play the best copy" picks an unflagged, seeded copy preferring 1080p and trust | `TorrentPicksTest` (3); device: `TorrentControlsTest` | every commit |
| Audiobooks in one section: best match first, free and torrent taking turns; a looser free search when the strict one finds little; a merged torrent keeps its whole title | `AudiobookPicksTest` (2), `ArchiveBooksTest` (+1), `OnePerTorrentTest`; device: `AudiobookSectionsTest` (2) | every commit |
| Cast: a film's own SRT and WebVTT subtitle tracks are extracted in one single-pass `ffmpeg` invocation in numeric stream order, with per-track fallback when one track is corrupt and no `done` marker when `ffprobe` or every track fails; ffprobe's listing read | `EmbeddedSubtitlesTest` (3, incl. real-`ffmpeg` multi-track MKV), `MediaToolsTest` (9); stand-in: cue shown from a test MKV | every commit |
| Cast: a downloaded MKV is cut on demand through the same probe as a stream; the strip names the cast stage | `VideoProbeTest` (2); device: `CastStageLineTest` (3); stand-in: manifest 882 → 104 ms on a 150 MB HEVC MKV | every commit |
| A download hold released before its service starts lets go without crashing the app | device: `DownloadHoldReleasedAtOnceTest` | every commit |
| Skip-silence survives an app restart: a fresh controller plays with the saved choice and saves a change | device: `SkipSilenceSurvivesARestartTest` | every commit |
| BBC programmes: a programme's episodes read as a feed (show, channel, newest first, link, first broadcast, length, end date), a programme with nothing on iPlayer is a failure with a reason, search keeps programmes and leaves episodes out, a feed address names its programme, BBC answers cached 15 minutes (failures never, oldest out first), an iPlayer item is an external handle with every route saying open elsewhere and nothing to download, the handle persists, the queue opens it for a deliberate play only and never holds it, availability facts age (days left, gone), the BBC glyph | `BbcProgrammesTest` (9), `TimedCacheFetcherTest` (5), `OpmlExporterTest` (+1), `DefaultPodcastRepositoryTest` (+2), `IPlayerEpisodesTest` (9), `AnIPlayerEpisodeOpensElsewhereAndNeverQueuesTest` (6), `IPlayerEpisodesAreShownTest` (7); device: `RoomSubscriptionStoreTest` (+1), `DownloadsMigrationTest` (+1) | every commit |
| Audiobooks: Internet Archive search (each word in title or creator, most-downloaded first, LibriVox marked), a book item read as chapters in order in the speech format, a book previews as AUDIOBOOK chapters, book tuning (speed kept, silence never skipped), audiobook torrents asked of the indexers carrying 3030 and apibay cat 102 without Torrentio, audio torrents in natural order with no remuxed audio, resume shared with torrents, a book queued as one group from where you were, the two search sections | `ArchiveBooksTest` (8), `DefaultPodcastRepositoryTest` (+2), `MusicPlaysPlainTest` (+2), `ProwlarrSearchTest` (+1), `ApibayTest` (+1), `HttpHomeTorrentServerTest` (+1), `TorrentSearchSourceTest` (+1), `TorrentEpisodesTest` (+2), `TorrentPlayablesTest` (+2), `WhereToResumeTest` (2), `BookPlayerTest` (3), `SearchStreamsPerSectionTest` (+3); device: `AudiobookSectionsTest` | every commit |
| Torrent posters: the site's poster or the IMDb id (Prowlarr, apibay), merged copies keep them, a copy of the same film or show borrows one, queued files carry it, the row shows it | `SharedPostersTest` (2), `TorrentSearchSourceTest` (+1), `ProwlarrShapeTest` (+1), `ApibayTest` (+1), `TorrentPlayablesTest` (+1); device: `TorrentControlsTest` (+1) | every commit |
| Tab badges: new episodes since the tab was looked at (chapters and undated never count), none before the first look, none on the tab you are on | `TabNewsTest` (3) | every commit |
| A video opened by link or notification is dated: the player's microformat time, else the watch page's relative wording when under two days old, else its day at noon UTC (one rule for every day-only date) | `TheWatchPageDatesTheVideoTest` (+3), `PublishedAgeTest` (+1), `VideoResolverFastPathTest` (+1), `BridgeJsonTest` (noon) | every commit |
| Consistent item facts (2026-10-31 audit): one date format in the player card and details sheet; a live stream by link is LIVE and its replay is not; a queue row learns chapters; a failed publish-day lookup is asked again; the latest upload line names a title whatever its date; the channel fallback keeps views and members-only; backups keep date, wording and views; search results are LIVE/SHORT as in the feed; posters fit whole; one watch-URL builder | `SongFactsAndDetailsTest`, `VideoResolverFastPathTest` (+1), `PublishedAgeTest` (+1), `PublishDaysTest` (2), `LatestUploadLineTest`, `DefaultChannelRepositoryTest` (+1), `BackupServiceTest` (+1), `SearchResultsParserTest` (+1), `ThumbnailScaleTest`, `WatchUrlTest` (+1) | every commit |
| Consistent actions (2026-10-31 audit): every download through the chooser, the label from the remembered choice, a torrent film fetched whole without asking; pinned torrent films open the player; a paused film with a picture track keeps fullscreen; every Listen/Watch switch says which mode; torrent rows have no follow mark; a show hit wears the follow mark; one nearly-finished rule for the app and the YouTube account | `DownloadLabelsTest`, `DownloadChooserTest` (+1), `PinsTest` (+1), `VideoPresenceTest` (+1), `ModeSwitchUsesThePlayingItemTest`, `BookChaptersHaveNoFollowMarkTest` (+1), `ShowHitFollowMarkTest`, `WatchHistorySyncTest` (+1) | every commit |
| A selection's download uses the remembered choice and asks only when nothing is remembered | `DownloadChooserTest` (+1) | every commit |
| "The tail is not coming" is only said when the stop actually left playback unable to continue | `LoadStopIsAFaultTest` | every commit |
| The stream held for the next item is the stream that then plays — not a second guess at it | `ThePreloadIsTheStreamThatPlaysTest` | every commit |
| Subtitle tracks reach the player and a choice sticks | `SubtitlesArriveAndRenderTest` | live phase — the plumbing was unit-tested at both ends and the middle (a real resolve handing tracks to a real ExoPlayer) by nothing |
| A degraded extraction explains itself | `DurableUrlsOnDeviceTest` | live phase — asserts a durable URL **or** yt-dlp's reason; asserting the URL alone was testing YouTube's per-session policy |
| Durability outranks codec preference but never decodability, incl. at 4K | `TheLadderPrefersDurableStreamsTest` | every commit |
| Sound plays on every content type — short, long, made-for-kids, live | `PlaysAcrossContentTypesTest` | live phase — asserts the position ADVANCES (a player stuck at 1ms reports playing) and reports the picture per type rather than demanding it, because whether a picture survives is YouTube's choice |
| Seeking an HOUR into a 97-minute video plays on from there | `SeekDeepIntoALongVideoTest` | live phase — the sharpest test of the 2026-08-18 cap: ~30MB in, 30x past the ceiling, and it asserts playback CONTINUES rather than merely arriving |
| The phone's own QuickJS produces a URL with a deciphered `n` | `DurableUrlsOnDeviceTest` | live phase — a fix measured with node on a laptop would otherwise be a no-op on the device with a green JVM suite |
| SABR delivers the window it is offered, and stops only when the server SAYS so | `SabrCarriesAWholeStreamTest` | live phase — deliberately asserts our own machinery, not YouTube's policy: a test demanding 80% of a stream would be red every run until a PO token exists, and a permanently red build is what taught everyone to wave the last skip through |
| The claimed SABR position never outruns the bytes in hand | `ClaimedTimeFollowsTheBytesTest` | every commit |
| A refused stream tries SABR before giving up the picture — and the sound still saves it when SABR refuses too | `TheSabrRungKeepsThePictureTest` | every commit — incl. that a copy on disk still wins, and that hour-deep SABR is not offered at all (it cannot seek, and "succeeding" from the top would throw away your place) |
| Every format `SabrResolve` is willing to choose actually delivers bytes | `SabrServesWhatWeChooseTest` | live phase — asserts ours, PRINTS what YouTube allows beyond the 1080p/30fps caps. A test that went red because YouTube RELAXED a restriction would be failing on good news |
| A SABR stream opened part-way through asks for the matching media TIME, not the byte offset | `OpeningAtAnOffsetAsksForThatTimeTest` | every commit — and the opposite: sequential reading must NOT re-estimate, or the claim can move backwards and be read as a seek |
| Whether YouTube serves a cold mid-stream jump | `SabrServesWhatWeChooseTest.sabrCanBeOpenedPartWayThrough` | live phase — a PROBE: asserts only that the request aims at the right time, and measures what was served **on the wire** (it wraps the transport), so ~1KB responses cannot be a reader defect |
| Whether a WARM jump is served | `SabrServesWhatWeChooseTest.aJumpInsideAnEstablishedConversation` | live phase — ⚠️ **an unsound instrument for a negative result**, and it published one: it judges at the reader, asks for a mid-segment byte `read` can never key, and aims past the ~1MB ceiling. Session continuity is REOPENED; see `docs/todos/sabr-cannot-seek.md` for what a sound version needs |
| A stalled SABR read is a FAULT, not the end of the video — and does not spend the stream it stalled on | `AStuckStreamIsNotTheEndOfTheVideoTest`, `APrematureSabrEndIsNotTheEndTest` | every commit (the second on the emulator) — the second door into the premature end `APrematureEndIsAFailureTest` guards |
| A warm cached stream can rewind to byte 0 and play on | `AWarmStreamCanRewindToTheStartTest` | every commit — the fake answers from what the request actually said, BOTH the claim and the ranges, because a fake reading `player_time_ms` alone passed a broken rewind |
| Bytes we discarded never move the claimed position | `DiscardedBytesDoNotMoveTheClaimTest` | every commit — incl. the other track's itag, whose byte space this format does not use |
| A failed round trip is not an empty answer — the claim stays, and it is logged once | `ANetworkErrorIsNotAnEmptyAnswerTest`, `AFailedRoundTripCostsNoMediaTest` | every commit — the first drives the real transport against a loopback socket, because the defect is in what `HttpURLConnection` does on a 4xx |
| Which recovery wins when a SABR stall and a dead network are the same event | `SabrStallOutranksTheNetworkTest` | every commit — pins a deliberate trade (a stall gets a fresh resolve, not a wait) that had no test at all |
| Raising the quality cap actually reaches the ladder, and 4K arrives with picture and sound | `FourKActuallyPlaysTest` | live phase — asserted on BOTH paths, so a regression that stopped the setting working cannot hide behind YouTube refusing the stream |
| What the signed-in TV client's ladder contains | `WhatTheTvClientWillServeTest` | live phase, needs `TOTUM_ACCESS_TOKEN` — reports, never asserts; skips without a token because "no credentials here" is not a finding about the app |
| A few empty SABR answers spread over a long stream do not end it | `EmptyRunsDoNotEndTheStreamTest` | every commit |
| Every SABR request tells the server which segments we already hold | `BufferedRangesAreSentTest`, `TheStreamTellsTheServerWhatItHoldsTest` | every commit |
| A refused download is tried by a DIFFERENT route, not the one that refused it | `DownloadFailureTest` | every commit |
| YouTube still serves a whole stream at all (no commit needed to break this) | `tools/ci/youtube_canary_test.py` + the hourly Pi timer | hourly, off-CI |
| The subscription list is not fetched twice in a session | `SubscriptionsFetchedOnceTest` | every commit |
| A report's own numbers survive minification and reset per item | `PlayHandleLabelTest`, `AnalyticsResetPerItemTest` | every commit (the second on the emulator) |
| Hold the top-right corner: a hold of 1.5 s in the 48 dp corner fires, a tap, a drift, a second finger or any other spot does not, a fired touch is not also a click, it can be held again; trigger to a report with the screenshot and the note against a fake uploader; a second report after the first (Settings row and the sheet); a report never blocks the next and a throw cannot wedge the counter; two concurrent uploads post a waiting report once | JVM unit `CornerHoldRecogniserTest` (20), `QuickReportTest` (10), `ReportSubmitterTest` (5), `DiagnosticsUploaderTest` (`two sends started together…`, seen red: 4 requests where 2 were right); instrumented `CornerHoldTest` (the modifier lets button taps through and swallows a fired touch), `QuickReportOverlayTest` (real window copy, sheet, note, report file with its screenshot, twice), `DiagnosticsNoteBoxTest.aSecondReportCanBeSentAfterTheFirst` (seen red: `diagnostics-note` not displayed on the second tap) | ADR 190. Not covered: the haptic tick, PixelCopy of a live video surface |
| What you type into "Send diagnostics" reaches the report, and the row says it is saved on the phone (never "Report sent") while it only waits | `DiagnosticsNoteTest`, `DiagnosticsContentTest`, `DiagnosticsNoteBoxTest` | every commit |
| A repeated heartbeat is collapsed, and how long it repeated is still stated | `ActivitySnapshotterTest` | every commit |
| Channel, views and date each get their own line — in a list and on the video page — so a long channel name cannot hide them | `MediaItemSubtitleTest`, `FactsOnSeparateLinesTest` | every commit |
| Each fact wears its own emoji, no two alike, and never a bare glyph with nothing to label | `MediaItemSubtitleTest` | every commit |
| Shorts reach the feed tagged, without the videos waiting on them | `FeedWithShortsTest`, `SubscriptionShortsTest`, `ShortsReachTheFeedTest` | every commit |
| The channel line is a channel — never the view count, never a separator | `VideoTileParserTest` | every commit |
| Tapping a Short opens the reel on that Short, with the rest of the feed's Shorts around it | `ShortsReelTest` | every commit |
| A video watched on another device resumes where you left it, and the watching device keeps its exact position | `ResumeChoiceTest`, `AccountResumePositionsTest`, `VideoTileParserTest` | every commit |
| A rewind sticks — an account figure that cannot move no longer out-ranks it for ever | `ResumeChoiceTest`, `AccountResumePositionsTest`, `RoomReconciledAccountProgressTest` | every commit — report 0.1.496 "rewind … is not working"; proven to fail with the rule removed, `expected:<0> but was:<77700>` |
| A rewind reaches the store at once, and below the five-second floor | `RoomPlaybackProgressStoreTest`, `RewindIsRememberedTest` (real player, real Room) | every commit — proven red: `expected:<1144> but was:<11273>`, and `stored position never became at least halfway` with the seek save removed |
| A chosen position says WHERE, never whether finished — so a seek or an adopted account figure neither creates nor clears Played | `RoomPlaybackProgressStoreTest` | every commit |
| Opening an item at its resume point is not recorded as a choice (`setMediaItem` does not mask as a seek) | `RewindIsRememberedTest` | every commit — verified on the emulator rather than read off the ExoPlayer source |
| One video YouTube will not track does not block everything behind it in the outbox, and is given up on | `ProgressOutboxDrainTest`, `RoomAccountProgressOutboxTest` | every commit — report 0.1.496: the same three ids retried 37 times while 120 updates waited |
| Signing out forgets the account figures already acted on, and the identity-bearing tracking sessions | `YouTubeAccountTest` | every commit — covers a revoked refresh token, not only the button |
| An item finished HERE starts again whatever the account says, and marking it unplayed undoes that | `AccountResumePositionsTest` | every commit |
| Setting an item unplayed sticks: the account's old position (or its "finished") cannot win it back on the next play or in its row, while watching further elsewhere still wins; marking played leaves the account figure alone (2026-11-20) | `AResetStaysResetTest` | every commit |
| Whose fault it is that a response carried no tracking — and an odd shape is a null, not a throw | `PlaybackTrackingParserTest` | every commit — the classifier that replaced a design which would have deleted the outbox |
| The downloads menu names "Delete downloaded file", only when there is a copy | `MediaItemRowKeepsActionsTest` | every commit |
| A test run does not post to the diagnostics sink, a hand-sent report still does, and this emulator is recognised as one | `EmulatorsDoNotUploadTest` | every commit — September was 100 emulator reports to 6 real ones; all three cases red-checked on their own mutation |

**Nothing copyrighted is ever fetched.** The torrent tests use a stand-in that speaks Prowlarr's and
TorrServer's protocols, media generated by this repo (a silent WAV, or `clip.mp4` — 90s of black
H.264 made with ffmpeg), and titles naming genuinely public-domain films. No magnet is resolved, no
peer is contacted, no swarm exists.

**Two things are deliberately NOT covered, and are named rather than left looking covered:** Listen
mode's remuxed torrent audio (real HLS, which a stand-in cannot serve honestly), and anything about
the real Pi — CI's tunnel peer is firewalled to internet-only egress and the home services are behind
a Google login the app cannot complete unattended yet.

## A constant input cannot test anything that only happens during a CHANGE (2026-08-08)

The volume boost shipped with **eleven** JVM tests and a distortion bug Dewi heard within the hour.
Every one of those tests fed it a **constant tone**, so the gain had always finished settling before
anything was measured — and the defect only existed while the level was *changing*. Real speech is
quiet and then somebody laughs; not one test played that.

Three things to take from it, all cheap:

- **Test the transition, not the steady state.** Any component with memory — a gain, a buffer, a
  cache, a retry counter, a smoothing filter — behaves differently while it is catching up than once
  it has caught up, and the interesting failures live in the catching up. `quiet → sudden loud` found
  it in one line.
- **A threshold in an assertion is a claim about what is acceptable; make it what you actually
  mean.** The clipping test permitted 5% of samples pinned to the rail. The real clipping came to 3%,
  so it passed. There was never a good reason to accept *any* — the assertion should have been zero
  from the start, and once the design guaranteed zero, zero is exactly what it asserts.
- **The fix produced a second bug the same tests would have missed.** Replacing the fixed levels with
  an automatic one introduced an absolute noise floor, which made the *quietest* recordings measure
  as silence and get **no** boost — the whole point of the feature, inverted. It was caught only by a
  test that swept several input levels and asserted the relationship between them
  (`the quieter the recording, the more gain it gets` → `[1.0, 6.7, 1.9, 1.0]`). **Where behaviour
  should vary with an input, test the trend across several values**, not one value in isolation.

## Some bugs live in the ORDER, not in any function (2026-08-08)

The brightness bug — gesture-set brightness wiped every time you entered fullscreen — had no wrong
line in it. Applying the remembered level when a stage appears is right. Releasing the override when
a stage goes away is right. The defect was only that Compose runs the first during **composition**
and the second during the **effects** phase, so across a subtree swap the release always landed last.

**Every unit test passed, before and after.** There is no single function to point a JVM test at,
because no single function is wrong. That is the signature of this bug class:

- **State that lives in a shared resource** — the window, the audio session, a system service, a
  file — rather than in the component that sets it.
- **Two components with overlapping lifetimes**, where "the old one tidies up" and "the new one sets
  up" race. Any swap of a subtree does this: navigation, a fullscreen toggle, a list item recycling.

Two rules follow, both cheap:

- **Make the answer order-independent rather than getting the order right.** Counting owners and
  releasing on the last one is immune to which way round the calls arrive; a boolean or a
  "did I set it" flag on either side is not, and cannot be, because neither side knows about the
  other. The JVM test then asserts *both* orders explicitly.
- **Test it against the real composition.** `BrightnessSurvivesFullscreenTest` drives the real
  `VideoStageWithControls` through the real swap and reads the real `window.attributes`. It failed on
  the first run with `expected:<0.87> but was:<-1.0>`, before any fix existed. Nothing cheaper than a
  real composition would have caught it — and the doc closing this area had already predicted the
  test was needed, then shipped without it, which is exactly how the wrong claim survived three days.

## A test host activity is not the app's activity (2026-08-09)

Every assertion in a new instrumented test failed with *"No compose hierarchies found in the app"*,
which reads like `setContent` was never called. It had been. Entering fullscreen rotates the
screen, and the activity `createAndroidComposeRule<ComponentActivity>()` launches — from
`ui-test-manifest` — handles **no** configuration changes, so it was destroyed mid-test and took
the composition with it. The real `MainActivity` has always declared `configChanges`; the test host
inherited none of it.

Fixed with `app/src/debug/AndroidManifest.xml` overriding that activity with the same list. Note
**debug**, not **androidTest**: the host activity is declared in the app-under-test's manifest, and
an override placed in the androidTest source set merges into the wrong manifest and silently does
nothing — which cost a run to work out.

The general lesson: when a UI test fails in a way that says the content is missing, ask whether
something in the code under test *restarted the activity*. Rotation, locale changes, night-mode
switches and window-size changes all do, and all are invisible in the test's own code.

## Fixing the chooser is not the same as fixing the choice (2026-08-09)

The wrong-language bug had an obvious culprit: a stream picker that sorted by height and never
looked at the audio language. It was fixed, six new unit tests went green against it, and the
end-to-end test through the launcher **still played the German dub**.

The picker was one of five. The one that actually decided was the *quality ladder* that fed it:
it offered 1080p — which existed only as the dub — and the auto-pick takes the tallest. The unit
tests could not see that, because each was true about the function it tested.

Then the corrected rule was wrong in the other direction, and again a test found it: asking for
German kept a 720p English entry, because the bar it compared against was the best **audio-only**
track rather than the best sound available anywhere on the video.

Two rules from one afternoon:

- **Where several components answer the same question, test the ANSWER, not each component.**
  The launcher test — "does an English talk play in English?" — is the only one that could fail
  while every unit test passed. Write that one first.
- **When you find one place with a rule, go and count the others.** Five pickers answered "which
  stream?" and four of them were wrong; the one already fixed (in July, for the same bug) is what
  made it look handled. A grep for the sibling call sites is minutes, and it is the difference
  between fixing a bug and fixing an instance of it.

## A stand-in must BEHAVE, not merely claim (2026-08-06)

`TorrentQueuePlaybackTest`'s fake home server advertised `Accept-Ranges: bytes` and then ignored
every `Range` header, answering 200 with the whole file. It passed locally — the player opens at zero
and never notices — and **failed in CI**, where the slower emulator rebuffered, asked for a range,
got the whole file with a 200, and never started playing. A flake that passes here and fails there is
the worst kind, because the natural response is to re-run it.

The lesson is not "raise the timeout" (that was also needed: CI's emulator is far slower, so 60s):
it is that a stand-in claiming a capability has to implement it, or it tests the app against a server
that does not exist. It now serves real 206 responses with a `Content-Range`.

## An intermittent failure is a race, not a flake, until proven otherwise (2026-08-07)

`PlayerMetadataTest` failed on CI, passed on the next run, then failed again on a commit that
touched only test files and docs. The tempting reading is "flaky test". The real one was that the
production channel was unsound: the view count rode in `MediaMetadata.extras`, which a
`MediaController`'s copy of an item does not dependably carry, so whether the page showed the
numbers came down to timing. On a device it would have shown them and then dropped them.

Fixed by holding the values on the controller, as the skip segments and subtitles already were.
Then run five times consecutively — because "it passed once after I changed something" is how a race
gets declared fixed while still being a race.

**That fix was real and it was not the whole story** (2026-08-19). The same test failed the emulator
job twice more today, and this section — which reads as though the matter was closed — is part of why
the second reading was "flaky" again. There was a SECOND race, in the test rather than the product:
the item's URI is unreachable on purpose, and how long that takes to discover is a property of the
machine. Locally DNS and connect take long enough that the poll loop still finds the state; with no
route the load fails in **73ms**, the player goes idle, the session lands on nothing, and `state.value`
has already been torn down. Turning the emulator's network off reproduces it every time.

A transient value has to be **collected from the stream, not sampled after the fact** — buffered, so
StateFlow cannot conflate the publication away — and the wait has to be for a state that carries what
is being asserted, because the queue's path publishes a bare state for the id first. Both halves were
races the poll loop could win on one machine and lose on another. See also [a test can measure the
environment].

## The app can change the precondition you just set (2026-08-19)

`SubtitlesArriveAndRenderTest` failed CI as *"no subtitle track reached the player"*. It passes in
isolation on the emulator, so it was never YouTube and never the caption path. The trail said
`listen=true` **eight lines after the test set `PlaybackMode.VIDEO`** — and `audioPlaybackPreferred()`
returns `false` for an explicit VIDEO, so the mode genuinely was not VIDEO when the route was taken.

The first guess was `MeteredAudioSwitch`, which PERSISTS its decision (`setPlaybackMode(AUDIO)`) and
samples on a clock, so on a metered connection it can fire between a precondition and its measurement.
**That guess was wrong**, and the fix built on it did not fire in CI: the mode genuinely was VIDEO. The
trail's `listen=` field is `forceAudio || pictureGivenUpOn || audioPreferred()`, and what had actually
happened was the **recovery ladder degrading a stream YouTube refused** — the attestation wall — leaving
an audio-only route. Three different causes, one observable, and only the observable is worth testing.

An audio-only route has no picture, no captions and no quality ladder. So every test that measures one
of those can be told a lie by the app doing exactly what it is designed to do.

`PlaysAcrossContentTypesTest` met this on 2026-08-18 (three items read as "no picture") and fixed it by
restating the precondition per measurement — necessary, but not sufficient: it does not help when the
switch fires *during* the measurement. So the question "did the app route this without the picture?" now
lives in one place, `audioOnlyRouteTaken()` — asking the recorded DECISION rather than the setting, which
is what makes it right for all three causes — and the tests that measure the picture consult it and say
so rather than asserting, printing the route line as the evidence. `FourKActuallyPlaysTest` needed it for the same reason: an audio-only
route picks no video height, so its one assertion would have read "picked 0p" and blamed the cap.

The general shape, and it is not only about this switch: **a precondition that the code under test is
allowed to change is not a precondition, it is a race.** Either take the ability away for the duration,
or check it still holds at the moment you measure — and when it does not, report *that* rather than the
thing you were trying to measure. Same family as [a test can measure the environment].

## A timeout is not a diagnosis (2026-08-19)

`ShortsReelAdvanceTest > endingRepeatedly_walksTheWholeReel` failed on main (run 32239962730) on a
**docs-only** commit, and the entire report was
`ComposeTimeoutException: Condition still not satisfied after 5000 ms`.

That one line is consistent with at least four different causes — the advancer never heard the end,
it heard it and the queue refused every remaining item, it advanced onto the wrong short, or nothing
was playing when the test ended it — and it separates none of them. So the investigation had to run
on code-reading and elimination. Two plausible theories died that way: a stale `nowPlaying` racing
the advance (impossible — `_nowPlaying` is committed *before* routing) and connectivity making
`routeNow` refuse (impossible — `FakeAppContainer.isOffline()` is hardcoded false). A third, that
`waitForIdle()` can return before the reel has started because the first short is started by a
coroutine rather than by composition, is **reachable in the code but did not reproduce** in 10
probe runs under host CPU load, nor in a full 104-test suite run.

So the cause is not proven, and nothing here claims to fix it. What changed is that a recurrence
will now say what happened:

- **The wait reports.** Every wait in that test goes through `waitForPlaying`, which on timeout
  raises what is playing, what is queued, where the cursor is, and the `advance`/`queue`/`playback`
  breadcrumb trail. The trail was always being recorded — it just was not in the failure.
- **`FakePlaybackController.endCurrent()` no longer no-ops.** It built its event from `state.value`
  behind a `?.let`, so ending before anything played emitted nothing and left no trace: the advancer
  heard nothing, and 5s later the symptom read as "the reel does not advance", the opposite of the
  truth. It now fails immediately and names itself (`EndingNothingIsATestBugTest`), and `openReel()`
  waits for playback to have started rather than trusting `waitForIdle()`.

The rule: when a test can fail for several reasons, its failure has to say which one. An assertion
that reports only *that* a condition was unmet is the test equivalent of an unlogged branch. And a
`ComposeTimeoutException` is a fact about the wait, not about the product — the same trap as reading
an empty capture as an empty world.

## When an environment disagrees about a NUMBER, believe it (2026-08-07)

CI reported exactly 1 move for a drag test where the local emulator reported 10. It was written off
as frame timing and the test was moved to the JVM. Dewi then reported from his phone: *"i am only
able to drag the items in the queue by 1 position"* — the same number. CI had found a real bug on
the one configuration whose timing let a frame through mid-gesture, and it was overruled.

A flake is a test that gives *different* answers to the same question. A test that reliably gives a
different answer in another environment is describing that environment, and one of them is your
users'. The cost here was shipping a broken dragger and writing a doc claiming it worked.

## A passing e2e is not the same as a reproduction (2026-08-06)

Reverting the fix and watching the test fail is the only thing that tells you what a test covers, and
on this fix it overturned the diagnosis.

`StreamPlaysToItsEndTest` (generated WAV over localhost) and `LiveStreamPlaysToItsEndTest` (a real
YouTube stream) both play an item resumed seconds from its end through the real queue, session,
service and player — the whole flow behind Dewi's *"buffers towards the end of the video"*. **Both
pass with the fixed defects deliberately reinstated.** The WAV result had an explanation that
predicted the live one would fail; it did not, so the explanation was wrong as well.

What *does* fail without the fix, at two levels each: `ChunkedReadTest` (6 of 18 cases) and
`ChunkedDataSourceTest` (2 of 6 on the arithmetic, plus the read-cap assertion tripping on the
infinite loop). Those are the tests that prove something.

The lesson is not "write more e2e". It is that **an e2e passing either side of a change tells you
nothing about the change**, and reporting it as coverage would have shipped a wrong root cause with a
green tick beside it. Full write-up: `../todos/stalls-near-the-end-of-an-item.md`.

Full write-up: `../todos/stalls-near-the-end-of-an-item.md`.

**Dripping ranges (2026-10-14, ADR 33):** `DripWatchTest` (JVM, 8: the CI drip, grace, a slow network
judged against itself, the re-ask cap, the median) and `ChunkedDataSourceTest` "a range that drips is
asked for again from where it reached" (failed with re-asking off: the second request started at byte
1024, not 300) plus "a slow local file is never re-asked". The live proof is
`AnHourLongItemDoesNotRebufferTest` on CI, red on every run from 0.1.603 to 0.1.606.

## A test whose name is broader than its coverage hides the gap (2026-08-06)

`OfflineSkipsUnavailableTest` had *"offline, a video is declined without resolving"* — true, and
the reason the missing case was never noticed: read as a rule, it says videos cannot play offline,
which is what the code did and precisely the bug. There was **no** test for a video that HAD been
downloaded, and the whole offline feature is about downloaded things.

So: **name a test for the case it actually covers**, and when a rule has an obvious other half,
write both halves or neither. The renamed one now says *"a video **with no copy**"*, and the four
tests beside it cover the copy. Nine tests across two tiers go red if the fix is reverted.

Where the tiers landed for that fix, as a worked example of the pyramid:

| Tier | Count | What only this tier can prove |
|---|---|---|
| Unit (`:core:domain` `PlayRouteTest`) | 17 | every combination of pillar × copy variant × offline × Listen, instantly |
| Integration (`app` `OfflineSkipsUnavailableTest`) | 11 | the queue really consults the store and really advances past what it cannot play |
| Instrumented (`OfflineQueuePlaybackTest`) | 3 | radios genuinely off, real Room, real Media3, on a device |
| Instrumented + live (`LiveDownloadedVideoOfflineTest`) | 1 | yt-dlp fetching a real YouTube video, then playing that file offline |

The live one runs only through the residential-egress tunnel, which is allowed to skip — so it
adds proof but can never be the only proof. Both, not either.

## A measurement in a `const` is a fact with no expiry date (2026-08-18)

`SabrResolve` refuses to pick any format above 1080p or 30fps, and both numbers are measurements of
YouTube's behaviour taken on 2026-07-31 and then frozen into a constant. Nothing re-checked them, and
they can rot in **two opposite directions**:

* **Stricter** — a format we still pick stops being served, so playback breaks while our picker
  behaves exactly as designed. No unit test can see this; the code is right and the world moved.
* **Looser** — 60fps or 2160p start being served and we refuse them forever, so a 4K60 upload plays
  at 1080p30 with nothing anywhere saying why. This is the shape of the "works great in SmartTube" gap.

`SabrServesWhatWeChooseTest` (live, JVM) closes both. It **asserts only our half** — every format our
own picker chooses must actually deliver bytes — and *prints* what YouTube allows beyond the caps
without asserting it. A test that went red because YouTube RELAXED a restriction would be failing on
good news, which is the same mistake as asserting someone else's policy; this repo made that one three
times in a day, so the pattern is now explicit: **assert ours, report theirs.**

Its printed line is as much the deliverable as the green tick, because it is the only place that says
what quality YouTube would serve today versus what we ask for. Run 2026-08-18, live:

```
[sabr] our own picks: audio 474KB, video 115KB
[sabr] confirmed still refused: itag 401 2160p60 served 0KB. Our caps remain correct.
```

## Two ways a live test measured the environment instead of the app (2026-08-18)

`PlaysAcrossContentTypesTest` reported `sound=YES picture=no` for two fixtures and a bare
`UNEXPLAINED: sound=NO` for the live stream. Neither was true of the app. Both were the test.

**1. Forward motion is not playback.** Liveness was `positionMs > from + 1500`. A live stream's
position is an offset into a window that *slides*, so when the manifest expired and re-resolved the
position went from 14120ms to **11523ms** — backwards — and the test called a stream it could see
playing "silent". The measure is absolute movement, not increase. Any assertion of the form
`value > previous` on a quantity that can legitimately fall is measuring VOD-ness, not liveness.

**2. "No picture" has three causes and only one is ours.** The emulator's Wi-Fi reported METERED, so
`MeteredAudioSwitch` — working exactly as designed — dropped the picture about five seconds into every
item, racing the picture measurement and making the column move run to run while nothing changed.
Separately, YouTube refused the 19-second clip's video stream (403 from `ANDROID_VR` with 21577s of
lease left) and the rescue ladder kept the sound, which is also correct. So the report now names the
cause instead of printing a boolean:

| Reported as | What happened | Whose fault |
|---|---|---|
| `downgraded` | mobile data held, the app dropped the picture on purpose | nobody — a feature |
| `rescued` | YouTube refused the video stream, the app kept the sound | YouTube, handled |
| `no` | absent and nothing explains it | **ours** |
| 🐢 The Pi shares the phone's YouTube gate (ADR 51, 2026-11-07): a download's extraction holds a permit until bytes flow and reports a bot check or 429, solves take a permit, `Politeness.gated` wires one gate to the engine and the client; on the Pi a speaker resolve, a TV resolve, a home download, a progress report and the live lookup each wait behind one single-permit gate and run holding it, and a bot check from any of them (live lookup, extraction, download, InnerTube's player answer) stops yt-dlp for all; `/health` and the home problems show the back-offs in the banner's words | JVM | `:core:video` `PoliteDownloadTest`; `:cli` `YouTubeGateTest`, `HomeHealthYouTubeTest`, `HealthYouTubeGateTest` |
| 📡 The Pi plays to targets (ADRs 152-154): the phone's cutter and boost as one chain (passthrough is exact, chunking changes nothing, a pause is cut and counted, a boost lifts without losing frames); the pump reads ffmpeg's bytes through it in whole frames and stops when told; a deck plays, moves on, jumps, removes, sets volume, restarts at the same second when the sound changes, starts at an item and second, plays now after what plays, remembers who added what across a restart; progress is reported for the owner's phone only (never someone else's, never signed out, never without a length); a target's colour is stable and an edited one is kept; Send to takes the playing item and the rest of its group; the cast wire and content types; Jellyfin's listing is read with the Pi's key, a parent is validated, a ranged stream is passed through | JVM unit | `:core:sound` `PcmChainTest`; `:core:data` `TargetRulesTest`, `TargetEntriesTest`, `JellyfinItemTest`; `:cli` `TargetDeckTest`, `TargetStreamsTest`, `YouTubeProgressTest`, `PcmPumpTest`, `CastWireTest`, `JellyfinRoutesTest`; `:app` `TargetsRepositoryTest`. Review fixes of 2026-11-07 are covered by: the selection ending with the Queue tab (since ADR 169 the choice outlives it), the Pi's real answer and the phone fallback (`TargetsRepositoryTest`); local-only plays (`PlayLocallyTest`); send is an insert (`TargetRulesTest`); the owner is the handover phone (`TargetDeckTest`, `YouTubeOwnershipTest`, `SignInHandoverTest`, `RequesterIdentityTest`, `HomeRoutesTest`); skip silence by kind on the Pi (`TargetDeckTest`, `MediaContentKindTest`, `MusicPlaysPlainTest`); a Chromecast retried and stale ends ignored, against a fake helper process (`CastControlTest`); Pi copies stop at two goes and remember them (`TripPlanTest`, `TripModeTest`); Jellyfin errors, paging, ids and key redaction (`JellyfinRoutesTest`, `JellyfinItemTest`, `TargetStreamsTest`, `ApiKeysTest`); Kid TV across a restart and on failure (`KidTvTest`); Exsurge and alarms leaving the TV alone (`PlaybackInterruptionTest`). Owed: the real-device day pass and the app-side tests listed in the todo. ADR 155 adds: repeat off / this one / the queue on a deck (same item again, wrap to the top, never after a failure or an end within 2 s, next still skips, saved and restored, an unsupported mode refused), `problem` for a passed-over item or failed player in words and cleared by the next play, STOP or a new request (`TargetDeckTest`, `TargetRepeatTest`); the `file:///sounds/<name>` rule refusing `../`, encoded dots, nesting, other schemes and hosts, symlinks out, missing files, directories and hidden names, and leaving ordinary paths alone (`SoundFilesTest`, `TargetStreamsTest`); repeat in the list, the answer and a control, and Home Assistant as a requester that never reports to YouTube (`TargetRoutesTest`); mpv's failure reason without keys (`MpvPlayerTest`); the hermes-audio adapter's URL-to-request mapping and `/status` from a sample `/targets` (`tools/handoff/hermes-audio/test_audio_ctl.py`, `python3 -m unittest`). Seen failing against no-op stubs; the 'never repeat a failure' and 'too soon to repeat' guards were written as guards and passed against the stub too. 2026-11-07 (ADR 152, 155, 156 amendments): the magic packet bytes, MAC parse, broadcast list and a real UDP send (`WakeOnLanTest`); a wake with a fake sender and fake clock (nothing sent for a TV that answers, four packets then waiting, resent every 5 s, 25 s then "didn't wake", one wake for two callers, a refresh that leaves a wake alone: `TvWakeTest`); wake-then-play through a deck, a link and a Chromecast player (the play waits, the state is WAKING meanwhile, a failed wake is the problem, WAKE control: `WakeThenPlayTest`); the MAC in `TOTUM_CAST_TARGETS` (`CastWireTest`); the wake on the phone's strip (`TargetsRepositoryTest`) and chip (`TargetChipLabelTest`); STOP quits only the app Totum launched (`chromecast_helper_test.py` `HandbackTest`, `CastControlTest`, `CastWireTest`, `TargetDeckTest`); a live item has no length and says it is live (`TargetDeckTest`, `ChromecastPlayerTest`, `TargetRulesTest`); live on a speaker takes the HLS manifest, falls back to DASH, and mpv's reason and a persisting problem (`YtDlpLiveHlsTest`, `LiveForSpeakersTest`, `MpvPlayerTest`, `TargetDeckTest`). ADR 158 (13 Nov 2026): a request accepted at once and a slow link that does not hold the answer (`TargetDeckStartTest`, `TargetRoutesSlowStartTest`, `TargetsRepositoryTest`: the phone watches a start, plays here and takes the items off the Pi only when the Pi did not, and reads the Pi before believing a timeout); an unreachable target is not asked for a stream (`TargetDeckStartTest`, seen red against the old order); a lost TV connection stops the deck asleep with its place and Play wakes and resumes (`WakeThenPlayTest`, `CastControlTest` against a fake helper, `chromecast_helper_test.py`); a 20 s stall and its recovery; stop-then-play, a restart and a live item resume rules; edits by id and the 409; the structured problem kinds and the phone's words (`TargetsRepositoryTest`, `TargetWordsTest` instrumented, not run); audio extensions only (`SoundFilesTest`, seen red); one kit under concurrent asks (`TargetDecksTest`, seen red against `getOrPut`); the cut-end race (`CastBrainTest`, seen red); the hand-back across a restart (`chromecast_helper_test.py`); the adapter waiting for a start (`test_audio_ctl.py`). Not run on the real TV or speaker. ADR 158 second review, ADR 165 and 166 amendments (14 Nov 2026, each seen red first): a start waiting on a link is called off by stop, pause, removal, lost connection, and goes to the item by id after another removal; a withdrawn current item stops instead of moving on (`TargetDeckStartTest`, `TargetsRepositoryTest`); a speaker whose sink has gone stops the queue with its place and the new words (`TargetDeckStartTest`, `TargetsRepositoryTest`, `TargetWordsTest` instrumented, not run); a fade never raises what is heard, restores the raw level, restores before the unlink, is not put right through mpv when the speaker is gone, and an in-flight step cannot land after the put-back (`SpeakerVolumeTest`, `TargetDeckVolumeSafetyTest`); a slow busctl write or read does not hold the deck (`TargetDeckVolumeSafetyTest`); the wake packet also goes unicast and every address is logged (`TvWakeTest`). Owed on the real Pi: the TV waking from the container with a static ARP entry. |

A data-saving feature working perfectly must never read as a missing picture; reading it that way
would have sent the next session hunting a video bug that does not exist. Unmeter an emulator with
`adb shell cmd netpolicy set metered-network '"AndroidWifi"' false`.

The general lesson, and the reason this sits next to the assert-ours-report-theirs rule: **a test
whose result is dominated by an environment condition it does not control or state is not evidence.**
It was reported as "sound and picture verified across four content types", and one of those columns
was really measuring the emulator's metered flag.

## A probe of the premise is worth more than another test of the fix (2026-09-20)

Report 0.1.496's outbox held 123 updates behind three videos YouTube would give no tracking for.
The obvious fix was to write a row off after a few failed attempts, and it was built, tested four
ways and green.

Then a throwaway live probe asked YouTube about those three ids directly:

```
[probe] Dewi's stuck #1 hgQONOM15HI -> 200 tracking=true refusal=null
[probe] Dewi's stuck #2 ZONm_FuGF5g -> 200 tracking=true refusal=null
[probe] Dewi's stuck #3 86S2CePsIvQ -> 200 tracking=true refusal=null
```

All three had started working. The refusal was **temporary**, so the write-off would have destroyed
real listening — and no amount of testing it would have said so, because every test asserted the
behaviour was correctly implemented, not that the premise was true. The feature was deleted and
replaced with ordering, which loses nothing.

`OneUntrackableVideoDoesNotBlockTheOutboxTest` is what the probe became. Its untrackable id is a
**made-up** one rather than one of the three, precisely because the three can change their minds and
a test built on them would quietly stop testing anything.

### What the rewind work leaves uncovered, deliberately

`RewindIsRememberedTest` drives the real player and the real Room store, but with a **podcast**, so
the account is never involved. `AccountResumeSurvivesTheProcessTest` uses both real Room stores but
a **fake** frozen history. So the full chain — a real video, a real account read, a real seek, and
the adopt — is covered in two halves and not in one test. That is an accepted layering, not an
oversight; it is written here so nobody reads the two green tests as covering the whole seam.

## A wait must name what it is waiting for (2026-09-20)

`SeekDeepIntoALongVideoTest` failed in CI with *"the fixture should be long enough for an hour-deep
seek to be nowhere near its end, but it reported 1330245ms"*. Every word of that was true, and the
diagnosis it invited — the fixture changed — was wrong.

22:10 is not NASA's "Cosmic Dawn" (96:45, checked). It is the length of *School Stories That Sound
Fake But Actually Happened*, a video **the app had started by itself**: `LiveStreamPlaysToItsEndTest`
drives an item to its end, and an end with an empty queue is what makes autoplay go and find
something related. That happened 1.2 seconds after the class finished — after its teardown, which is
why teardown could never have caught it. The stray video was still playing, and downloading, 37
seconds later, and resolving Cosmic Dawn took **27 seconds**. `while (state.isPlaying != true)` was
answered instantly by the wrong video, and the duration read a line later was its duration.

So: **a wait scoped to "something" is not scoped at all.** `PlaybackWaits.awaitStateOf` takes a
`MediaItemId` and `whatIsActuallyPlaying()` names the impostor, so the same leak now fails as "it is
playing something else" — which is a sentence somebody can act on. The cause is fixed too: both
`PlaysToItsEnd` tests turn `autoPlayNext` off for their duration.

Fourteen instrumented tests still read `controller.state.value` without checking `itemId`. They are
listed in `../todos/instrumented-tests-read-the-wrong-item.md` and converted as each is touched,
because they are live tests this laptop cannot verify and a blind conversion is a red build nobody
can tell from a real one.

## The permission dialog is another activity, and it pauses yours (2026-09-20)

The live CI suite had been red for five days on *"rendered only 9495ms in 60000ms, so it stopped"*,
which reads as a stream failure and is not one. The captured logcat (`build/ci-logs/logcat.txt`,
uploaded with the instrumented reports) shows `START … REQUEST_PERMISSIONS`, then
`video size=0x0 hasVideo=false`, then `MainActivity in: PAUSED`, **four milliseconds apart**.

The app asked for `POST_NOTIFICATIONS` at first play. On a phone somebody taps the dialog; on a
runner emulator nobody does. It was a **real user bug** as well as a CI one: press play on a fresh
install and the picture stops.

**The first attempt at covering it covered nothing, and an adversarial review is what said so.**
That is the part worth remembering:

- The defect was at the **call site** — *when* `AppShell` invokes the composable. Three tests that
  drove the composable directly all stayed green with the gate put back in `AppShell`, and green
  with the call deleted from `AppShell` altogether. "Asserts the timing" was a claim about a test
  that asserted nothing of the sort.
- The test written beside the logcat bound — a tail bigger than a pipe — **passes against the
  previous commit**, because the drain it replaced was unbounded but perfectly correct. The bound
  was new; a test that cannot fail against the old code is not a guard on it.
- The commit message and a KDoc both attributed a `waitFor`-before-drain deadlock to shipped code.
  It had never been committed: it was a wrong first attempt made in the same session. A comment
  that invents a past defect is worse than a stale one, because it is what the next person trusts.

| Test | Guards |
|---|---|
| `NotificationPermissionTimingTest.theShellAsksWithoutWaitingForAPlaybackState` | the CALL SITE. Goes red when `AppShell` puts the gate back, verified on the emulator. |
| `NotificationPermissionTimingTest` (3 other cases) | the composable: it asks when ungranted, asks nobody when granted, does not re-ask per recomposition. |
| `BoundedDrainTest` | the logcat bound — a read that never answers is given up on, one that throws is reported as no answer, one that answers passes through. |
| `TotumTestRunner` | grants POST_NOTIFICATIONS in `onStart` — NOT `onCreate`, which has already called `start()` and so races the suite — drains the shell command to EOF because `executeShellCommand` is asynchronous, and then asks the PACKAGE MANAGER whether it worked rather than reading stdout, because `pm grant` reports failure on stderr and exits 0. Reading its output cannot tell a refusal from a success, which is exactly why the earlier `pm grant` in `live-test-via-home.sh` was useless. Proven by revoking the permission and watching the runner report it granted. |

| Test | Guards |
|---|---|
| `PathTakenTest` | which route a play took. The route is now RECORDED by `Media3PlaybackController` at play time (`[route=…]`) and only read back here, because working it out from the trail shipped FIVE versions and four were wrong — the last because `sabrStreamFor` serves downloads too, so a play from a local file read as "sabr". Each broken version is pinned as a case. |
| `PlaybackRouteTest` | the other half: deciding the route from the uri, and that the `[route=…]` spelling the app reads back is the one core:playback writes. The pair live in different modules, so changing one alone is what this catches. |
| `AskingForVttTest` | the caption URL asks for WebVTT whatever it asked for before. Four of its five cases are red against the `replace("fmt=srv3", …)` it replaced, which no-oped on the `baseUrl` InnerTube actually hands out. |
| `AskingForNotificationsTest` | whether a launch may ask, with all THREE previously-wrong predicates pinned. |

**A live fake control worth knowing about:** the only PASSING execution of
`AnHourLongItemDoesNotRebufferTest` in the three archived runs never touched SABR at all — its
`@Before` sets `sabrPlayback = true` but does not clear the resolve cache, so it took a cache hit on
an ordinary-route resolution from ten minutes earlier and played a direct URL. The other two audio
executions `assumeTrue`-skipped. So the SABR **audio** path has zero passing evidence across all
three runs while the suite reads green-or-skipped. `pathTaken()` now prints the route in the
assertion message and in every diagnostics report; asserting it (or assuming on it) would turn that
into a real control.

**Still uncovered:** the `MainActivity` call site. `AskingForNotificationsTest` covers the predicate
and `NotificationPermissionTimingTest` covers `AppShell`, but nothing routes through `MainActivity`
— so re-inverting the `if` there would be green everywhere. The share-intent path had the same gap
and the same lesson, the bug at the call site both times; `ReplayedShareIsIgnoredTest` closed it
for shares on 2026-09-23, after 0.1.514 replayed one with a unit-tested rule fed the wrong input.
`MainActivity` refuses to ask while anything is playing, buffering or suppressed-but-about-to-play — checking BOTH the arrival and the controller, because
a recreation is a replayed share (`ShareArrival.RESTORED`) and would otherwise ask over a video
already running — but no test drives an `ACTION_SEND` launch against the permission state.

## Three narratives that were wrong, in one day (2026-09-20)

Worth its own heading because it happened **three times**, the second and third after being caught
the first:

1. A commit and a KDoc said the previous code deadlocked on a `waitFor` before draining a pipe. It
   never shipped — `git show HEAD~1:<path>` was a plain unbounded `readText()`. The `waitFor` was a
   wrong first attempt made in the same session, uncommitted. (The commit correcting it then
   *overstated* its own evidence: `git log -S waitFor` repo-wide has ~20 hits; the claim is true for
   that one file, which is the claim that mattered.)
2. The SABR replay commit said a rewound stream "discarded every byte it re-fetched as one it
   already held". `read(from)` sets `served = from` immediately after re-aiming, so that guard is
   inert for the read in question. The `0B kept` lines it quoted are the
   `header.itag != format.itag` branch — the answer was spent on the audio requested beside the
   video — and `97% wasted` counts that same deliberately-requested audio, which `bytesDiscarded`
   cannot credit to a video track. The fix stands on a narrower claim; the evidence quoted for it
   did not support it.

3. The replacement for (2) said the hour-long video stalls because the embedded player refused it and
   SABR fell back to a capped ANDROID client. Disproved by the runs already downloaded: the run where
   the video **did** resolve as EMBEDDED failed the same test the same way, and ANDROID served
   **11,315,189 bytes** in the very run cited as proof it "cannot serve past its first hundred
   kilobytes". The evidence now lives in `../todos/sabr-cannot-seek.md`, which had documented this same
   failure — same video, same bytes — a fortnight earlier, with a hypothesis my "cause unknown"
   replacement had quietly discarded.

All three were found by an adversarial review, not by the tests, and none would have been caught by
running anything. Two checks catch all of them, and both cost about a minute:

- **Read `git show <sha>~1:<file>` before writing "it used to"**, and check that a quoted log line is
  produced by the branch you think it is — a log line proves that branch ran and nothing else.
- **Find the control before naming a cause.** Ask "is there a run where my proposed cause is absent
  and the failure still happens?" In all three cases the answer was yes and the run was already on
  disk. A story that only ever meets evidence consistent with it is not a diagnosis.

## Reading the results without downloading anything (2026-08-11)

Dewi asked whether GitHub has a GUI for test pass/fail history. It does not: Actions shows ✅/❌
per **job**, never per test, and does not parse JUnit XML at all. Ours was worse than it needed
to be as well — unit-test HTML was uploaded only **on failure**, so a passing run left no way to
ask "how long does this take now" or "did that flaky one skip again".

Now every run's page carries a table: totals, and each failure named with its message, for unit
tests and for the emulator job. Failures also become run annotations. `tools/ci/test-summary.py`
reads the XML the test tasks already write — no third-party action, no extra token permissions,
and nothing that can break because somebody re-tagged a release.

Two details worth keeping:

- **"No results" is reported explicitly**, and is the reason the script exists in this shape. A
  test task that silently stopped running renders identically to a clean pass otherwise, which is
  the worst possible green.
- **It can never fail the build.** It exits 0 always; the test task is what decides. A summariser
  that turns a green build red is a summariser people delete.

It has its own tests (`tools/ci/test_summary_test.py`, run as part of the same CI step), and they
earned it immediately: run as a step with the real `GITHUB_STEP_SUMMARY` set, they appended two
bogus "No test results found" blocks to the actual job summary — the tests writing into the thing
they were testing.

**Still missing: history.** This is per-run. Trends across runs — pass rate, durations, which test
fails intermittently — need the XML kept somewhere. The cheapest durable option is the Pi, which
already runs the crashlog server with a SQLite index behind Google auth; that pattern would make
"is `SearchSectionStatesTest` flaky?" answerable, which it currently is not.

- **Transcripts and radio mixes (2026-10-15):** `TranscriptParserTest`, `TranscriptLoaderTest`, `RssParserTest`
  (podcast:transcript), `PlayerTabsForTest`, `RadioMixTest`. The tab was checked by hand on totum-api35 (a captioned
  video: 60 lines, a tapped line seeks and is highlighted); a podcast transcript was not.
- **New uploads and the silent tail (2026-10-15):** `NewUploadsTest` (a group gets new uploads next, once; Shorts
  follow the shuffle; a group that left is forgotten; an older group is adopted; the inbox's first look adds nothing;
  a covered source feeds its group, not the inbox; a manual pull checks one group), `AddedToGroupTest` (next while the
  group plays, head otherwise, end; a group wholly behind the cursor, 1,290 rows included, gets its uploads at the end of
  its own section and never next, 2026-11-20), `SilentTailTest` (the meter and the tail window), `OneTimeDefaultsTest`. The
  worker, the RSS fetch, the group menu and the channel page's 📥 were checked by hand on totum-api35; the Settings
  sheet and a real new upload arriving were not.
- **Rewind on resume and per-show skips (2026-10-15):** `ResumeRewindTest` (the start rule and every pause path,
  pure, no Media3), `SourceSkipsTest` (segments, the show key, the stored map), `PreferenceBackupTest` (the new
  settings in a backup), `NextEpisodesTest` (a podcast's Explore order). The Media3 listener and the controller's
  ordering are glue around those rules and are not unit-tested; the Details section was checked by hand on
  totum-api35.
- **Explore and the queue's place (2026-10-15):** `ExploreModeTest` (unit, fakes) and `AnExcursionKeepsTheQueuesPlaceTest`
  (the real `PlaybackQueue`, offline with copies on disk); the device round trip (Explore on → related → off → Next)
  was run by hand on totum-api35, not in CI.
- **Whole-playlist delete and History clear offer Undo (2026-11-06, ADR 128):** `LocalPlaylistStoreTest` and
  `PlayHistoryStoreTest` (delete/clear returns what was removed; restore keeps id, items, place in the list or the
  order, never duplicates and respects the cap), `PlaylistRemovalsTest` and `HistoryClearingTest` (`:app`, the held
  snapshot, an Undo asked before the delete finished, nothing chosen). Written but **not yet run on a device** (the
  emulator was not touched): `MultiSelectTest` (bulk delete needs no confirm and Undo restores the playlists with their
  items) and `RoomUndoTest` (`:core:database`, the Room side of both restores). Still owed: the playlist's own page
  Delete → Undo (instrumented), and the screenshot of the snackbar over each screen.
- **The All subscriptions row wears the live tag (2026-11-06, ADR 132):** `AllSubscriptionsListTest` (instrumented, not
  yet run on a device): from the registry, from the saved kind, an ended stream, and an ordinary upload with no tag.

## Batch A testing stretch, part A (2026-11-07)

The tests owed by the code-first items of Batch A. Each area had at least one test seen failing with the code it covers
briefly broken, then the code put back. Instrumented classes were compiled (`:app:compileDebugAndroidTestKotlin`,
`:core:playback:compileDebugAndroidTestKotlin`) but **not run**: an emulator soak was in progress.

| Area | Kind | Tests |
|---|---|---|
| Undo everywhere, playlist and history Undo | JVM | `PendingDownloadDeletesTest`, `AskChatUndoTest`, `LocalPlaylistDetailUndoTest` (with `PlaylistRemovalsTest`, `HistoryClearingTest`) |
| Already queued, no duplicate queueing | JVM + instrumented | `AlreadyQueuedNoticesTest`; the notices' wording in `BatchAWordsTest` |
| Not for me | JVM | `NotForMeTest` (`:core:data`), `NotForMeSurfacesTest`, `AskNotForMeTest` |
| Queue tidy-up and its undo | JVM + instrumented | `QueueTidyTest`, `TidyUndoStoreTest`; the line's wording in `BatchAWordsTest` |
| Next in the notification, why is this playing | JVM + instrumented | `NextLineTest`, `PlayReasonsTest`, `PlayReasonPhraseTest`; `TheNotificationSaysWhatIsNextTest` (`:core:playback`), `BatchAScreensTest` (the dialog and menu), `BatchAWordsTest` |
| Share link everywhere | JVM + instrumented | `ShareLinkTest`, `HttpUrlTest` (`host`); `shareListMessage` in `BatchAWordsTest` |
| Offline-playable chip | JVM | `PlaysWithNoSignalTest`, `UnavailableOfflineNowTest`, `ItemFiltersTest` |
| Carry on row | JVM + instrumented | `CarryOnTest`, `CarryOnViewModelTest`; `BatchAScreensTest` |
| Time left per group | JVM + instrumented | `TimeLeftTest`, `PlaysAtSpeedTest`, `GroupTimesLeftTest`; `BatchAScreensTest`, `BatchAStoresTest` (the speed store's `chosen`) |
| 🔴 LIVE registry, live check, refresher, all-subscriptions line | JVM + instrumented | `LiveKindsTest`, `LiveTagTest`, `TheLiveCheckSaysWhatIsHappeningTest`, `TheResolverTellsTheLiveRegistryTest`, `LiveRefresherTest`, `MusicPlaysPlainTest`; `BatchAScreensTest` (the badge), `AllSubscriptionsListTest` |
| Bedtime sleep timer and fade | JVM | `BedtimeSettingsTest`, `BedtimeHubTest`, `SleepTimerFadeTest` |
| Sleep fade policy, and a target's sleep timer on the Pi (ADR 166) | JVM | `SleepFadeTest` (`:core:sound`), `SleepTimerFadeTest` (the perceived curve, steady steps, logged once each end), `TargetDeckSleepTest`, `MpvPlayerTest` (fade base) (cli), `TargetRulesTest` (the control on the wire), `TargetsRepositoryTest`, `TargetSleepStateTest` (app). Not covered: the audible fade on a real speaker, TV or Chromecast, and the sleep tile on a target's page on a screen |
| Work-app quiet hours, groups, change notices | JVM + instrumented | `WorkAppsSettingsTest`, `WorkAppsQuietHubTest`; `BatchAStoresTest` (`SnoozedKeys`) |
| 🎥 Recorder pure pieces | JVM + instrumented | `RecorderPureRulesTest`; `BatchAStoresTest` (`RecorderChoiceStore`) |
| Kid TV | JVM + instrumented | `KidTvTest`, `KidModeTest`; `KidTvWordsTest` |
| ▶️ Play next stacks (ADR 195, 27 Nov 2026): A, B, C play in that order, with nothing playing, in bulk, as a group, from Move up, from a group header, on a Pi target; the chain starts again when the playing item changes, the last one is removed or sits behind the playing item; Play now on a target never lands behind the chain. 11 of the first 13 failed against the old rule (`expected:<[playing, a, b, c, x, y]> but was:<[playing, c, b, a, x, y]>`), 5 of 8 on the phone; the guards for the resets passed against it too | JVM | `:core:data` `PlayNextStacksInOrderTest`; `:app` `PlayNextStacksOnThePhoneTest`, `QueueBulkEditsTest` (its one-at-a-time oracle now plays next in order); `:cli` `TargetDeckPlayNextStackTest` |
| ⏭️ Bulk plays ask where they go (ADR 203, 2 Dec 2026): Now, After this one and End of queue on the phone and on a Pi target (with and without a Play-next chain, nothing playing, an empty run, an already-queued item, a group, a shuffled order); the chooser remembers the last pick, cancel does nothing, no chooser on screen still plays as last chosen; the placement enum round-trips through preferences; the dialog offers the three choices with emoji-free spoken labels, marks the last one, and calls through; shuffle-all asks once, After and End shuffles leave the playing item alone. New behaviour, so the tests failed first only by not compiling (`Unresolved reference: PlayPlacement`); no old-code assertion could fail. Follow-ups (2 Dec 2026): nothing playing starts the run for After and End on the phone and on a deck (`startsRun`; an ended item and an empty queue count as nothing playing, a paused item only queues); the pick round-trips through the settings backup and an older backup or unknown name leaves it alone; Radio, Mix and Discover stations go where told, Cancel starts and fetches nothing, a named placement is not asked, a top-up keeps appending and never asks; a station pin honours its placement and a shortcut stays Now; a channel shuffle is one dialog with the Shorts tick shown only when offered. Those tests were seen red (compile errors for the new API, then assertions). Follow-ups (3 Dec 2026): a paused Pi deck is loaded, not idle (After and End only queue and it stays paused; Now still starts; a deck whose last item ended starts the run; the deck agrees with `PlayPlacement.somethingLoaded` for every combination) seen red in `TargetDeckPlacementTest` (3 of 12 failed, at lines 133, 145 and 188, e.g. `nothing new was started: [https://sound/r1]` and `AFTER_CURRENT on a paused deck expected:<false> but was:<true>`); `somethingLoaded` / `loadedReason` in `PlayPlacementTest` (written with the code, not seen red); the Include Shorts tick is remembered ticked and unticked, left alone by a dialog without it and by Cancel, round-trips the preferences and the backup, and an older backup leaves it unticked: `PlacementChooserTest` failed at line 146 (`assertTrue(prefs.settings.value.shuffleIncludeShorts)`), but `PreferenceBackupTest` was red only by not compiling (the preference API did not exist), no assertion could fail first. Instrumented tests are compiled here and run in CI (`PlacementChoiceTest`: the tick opens as last left, is carried between dialogs, Cancel leaves it; `PlayPlacementPreferenceTest`: unticked fresh, kept across instances) | JVM + instrumented | `:core:data` `PlayPlacementTest`; `:app` `PlaceAllWhereTheListenerChoseTest`, `PlacementChooserTest`, `PreferenceBackupTest`, `MusicRadioPlacementTest`, `MusicDiscoverTest`, `PinsTest`, `PinMenuTest`; `:cli` `TargetDeckPlacementTest`; instrumented `PlacementChoiceTest`, `PlayPlacementPreferenceTest`, `ShuffleAllActionTest`, `GroupChipShuffleTest` |
| 🧸 The treat button (ADR 196, 27 Nov 2026): the defaults (15 min, switch off, fade), the exact timer request for the defaults and for a this-time override that leaves the saved defaults alone, saved defaults, the stop fall back for a TV that cannot be switched off (and that it is said once), a timer that cannot be set stops the TV, a TV that refuses is not stopped, a TV the Pi does not list, the strip entry with its time left and Stop, stopping from the tile, time up, an early end, a restart; the Pi's stop step (pause, stop, hand back; without the flag it only pauses). Not seen failing: new behaviour with no old code to run against | JVM | `:app` `TreatRulesTest`, `TreatTest`; `:cli` `TargetDeckStopTimerTest`, `TargetDeckTreatEndsEarlyTest` (a film that ends before the timer still runs the end action, only for a treat-flagged timer; seen failing: `handed back, then off, once: [release] expected:<[release, switch off]> but was:<[release]>`) |
| ⏻ A switch off that worked is not reported as "no way to switch it off" (27 Nov 2026, the LG over webOS: `CastLink.switchOff` turned the success `null` into the failure text) | JVM | `:cli` `CastLinkSwitchOffTest` |
| 🎵 A shuffled album stays together and a run keeps the queue's place (ADR 26 and 56, 28 Nov 2026): a run that re-adds the anchor entry (after a peek, or a restored place) lands after the entry before it, not at the head, and `removing` hands the place on when the playing entry goes; guards that only the album's own songs play while it has songs left (radio ahead, music behind) and that the next music in order plays when it ends, passing over talk. The two anchor tests failed against the old `removing` (`expected:<[a, b, c, x1, d, x2, e]> but was:<[x1, d, x2, a, b, c, e]>`); the two guards passed against it | JVM | `:core:data` `RemovingKeepsThePlaceTest`; `:app` `ShufflingAnAlbumKeepsItsRunTogetherTest` |
| 🔖 The place survives every play, and every play says where it landed (ADR 56, second 28 Nov 2026 amendment; report 20261128T071845): seven plays at #78 with a restored play-next chain, across a restart, and after a restored place each land right behind the one before; playing the playing video again keeps it in place (on the v0.1.984 `removing` it went to the head: `expected:<79> but was:<0>`); a refused advance from a peek keeps the remembered place (`expected:<MediaItemId(value=q78)> but was:<null>` on main); one `dewidebug placed play-now …` line per play with the index, the place it was measured from and why (a head landing says no place was remembered, or that it is no longer queued); the carried-over log keeps every queue line through a flood of ordinary ones (`expected:<40> but was:<0>`), a carried line from the same millisecond sorts before a live one (`expected:<[[before restart] carried, live]> but was:<[live, [before restart] carried]>`), update progress logs every ten percent | JVM | `:app` `PlayNowKeepsThePlaceTest`, `EventTailTest`, `UpdateNoticesLoggingTest`; `:core:data` `PlaceHowTest`; `:lib:common` `DiagTest` |
| 🛡️ Cold-start queue-load guard (ADR 56, 29 Nov 2026 amendment): `playNow`, `playAll`, `peek`, `enqueue`, `playNext` and `removeAt` arriving before the saved queue loads wait (showing `⏳ Starting…` and `Operations` progress) and apply in FIFO order on top of the loaded queue; a failed or >10 s timed-out load runs changes in memory, announces `QueueNotice.SavePaused` (`⚠️`), and never overwrites the stored queue (even if the slow load finishes late); `RoomQueueStore.save` refuses `dao.replaceAll` before a successful `load()` (and after a failed `load()`), while `replace` supports backup restore without unlocking `save`. Seen red first: 6 of 6 in `ColdStartQueueLoadGuardTest` (`must not overwrite the store while loading expected:<0> but was:<1>`, `expected:<[q1, q2, next, q3, q4, q5, q6, q7, q8, q9, added]> but was:<[added]>`) and 2 of 3 in `RoomQueueStoreTest` (`expected:<0> but was:<1>`) | JVM | `:app` `ColdStartQueueLoadGuardTest`, `PlaybackQueueTest`; `:core:database` `RoomQueueStoreTest` |
| Trip mode | JVM | `TripPlanTest`, `TripModeTest`, `EpisodeBatchEndTest` (the batch it starts) |
| Frame-rate stamp, WebM/MKV | JVM | `FrameRateFromSampleTimesTest` (whole-millisecond times), `StampsFrameRateTest`, `EvenRefreshTest` |

New instrumented classes to run after the soak: `BatchAWordsTest`, `BatchAScreensTest`, `KidTvWordsTest`,
`BatchAStoresTest` (all `:app`; the last one reads and restores the recorder choices and the playback speed, and adds
and removes its own snoozed-notification keys), `TheNotificationSaysWhatIsNextTest` (`:core:playback`).
`AllSubscriptionsListTest`, `MultiSelectTest` and `RoomUndoTest` are still waiting for their first run.

Deliberately not covered, with the reason: `MediaRouterTvConnector` (real `MediaRouter`, no seam to fake), the recorder's
`Plan` (a private class inside the service), `TapCircles`/`SystemTaps`/`OrphanedRecordings` (device or `adb` grants),
`SnoozedKeys.keepOnly` (would forget the device's real snoozed notifications), and the real `MatroskaExtractor` on a
WebM (its `SparseArray` needs a device).

2026-11-13 additions: JVM `JellyfinNextTest`, `JellyfinIdsTest`, `ItemFiltersTest` (Videos means a picture), `PlayRouteTest`
(a downloaded film is a video file), `DownloadsUseTheBackgroundLaneTest`, `GroupEditMatchesTest`, `TranscriptMatchesTest`,
`NameSortTest`, `PlayTrailTest` (`goTo`), `SoftBreaksTest` (every surface), `ExploreModeTest` (says when nothing follows);
instrumented `UpNextMenuOffersPlayNowTest`, `LiveShowsLiveNotALengthTest`, `AddToGroupFromTheItemMenuTest`, `TrailListTest`,
plus the Pi downloads section and the group page in `ListFilterTest`.

2026-11-14, ADR 176 (📱 On this phone): JVM `PhoneMediaTest` (ids and the path in them, a thumbnail address, a video as a file handle with a picture and a song as one without, a photo never playable, a menu's bare id still playable, routing as a video file offline and the sound alone when listening; seen failing with the picture and follow rules removed), `MediaStorePlanTest` (the query for each kind, folder, search words and wildcards escaped, every sort ending on the id, row to entry), `PhoneMediaAccessTest` (full, partial and none per kind, the gate: ask, Settings, open), `PhoneMediaBrowserTest` (a hundred at a time, appending, de-duplicating, a failed read, an old answer never overwriting a new one), `ImportedPhoneMediaTest` (keys, listing, persistence, a missing file, removal, a damaged index), `GoogleOAuthTest` (the RFC 7636 PKCE vector, the sign-in address, code exchange, refresh and sign-out, the loopback redirect and its state check), `GooglePhotosPickerTest` (needs setup calls nothing, sign-in first, a pick imports with `=d` and `=dv`, skips what it has, names one failure, 403 names the cause, expiry, cancel); `:app` `TargetsRepositoryTest` (a phone file is never sent to a target), `PhoneItemsAreShownTest`; instrumented `PhoneMediaPlaybackTest` (a pushed video plays through the queue from its own file, a song as sound, speed and place, 330 photos read a page at a time) and `PhoneMediaScreenTest` (list, search, photos, viewer and slideshow, ask / Settings / partial / audio-only blocked, Google needing setup). 2026-11-20 additions: `StateDumpTest` ("credential files are left out whole" now includes `google_photos_auth`; seen failing with `"google_photos_auth" is in the dump` before the fix), `:core:cast` `SharedPicturesTest` (a picture served with its type and ranges, unguessable addresses, unknown address 404, only browser-showable types, no address means nothing shared, the latest sixteen) and `ScreenLinkTest` (a show command reaches the page), `:app` `ScreenPicturesTest` (fitting a photo to a screen); instrumented `PhoneMediaScreenTest` (no screen: says how to get one; a chosen screen gets the photo on view and each swiped to until stopped; a screen going away ends it) and `ScreenPicturesAdapterTest` (a 3000x2000 photo becomes a 1920x1280 JPEG and is reused). Not covered: anything against the real Google, the system permission dialog under instrumentation (checked by hand on totum-api35).

2026-11-20, ADR 186 (one fetch per item) and the report 20261120T200136 fixes:
- `:core:domain` `StreamTeeFillerTest` (8): the tee's planner and loop against a fake upstream that counts bytes per range, with a simulated player; a stream played from the start, resumed in the middle or paused is fetched once (nothing refetched, total network equals the file), the margin around the playhead is left to the player, unknown length waits.
- `:core:playback` instrumented `AStreamIsFetchedOnceThoughItIsAlsoDownloadedTest` (4, run with `am instrument` on `totum-api35`, never `connectedAndroidTest`): a real ExoPlayer over the real cache and tee and a counting fake upstream; network total 1.000x the 15.9 MB file in three cases and 1.001x (17,640 bytes refetched, the cache sink's unflushed tail) when the player is released mid-read; the file equals the stream.
- `:core:data` `TeeDownloadStrategyTest` (4): a teeable audio stream is made from its bytes with no download of its own; not teeable, a video download and a failed tee fall back.
- `:app` `AFinishedDownloadTakesOverTheStreamTest` (8; five new, seen failing first: a download landing during healthy playback leaves the player alone, then the next pause, stall or seek swaps, and starting the item again leaves nothing waiting) and `QueueAutoDownloaderTest` (two new, seen failing first: a streaming item is not fetched while it streams and is once it stops; one that left the queue is not).
- `:core:data` `JsonDownloadStoreTest` (two new, seen failing first: a failed write leaves memory where the disk is and tells the caller, and does not block the next write).
- 2026-11-27 (ADR 186 amended, nightly run 46076397579): `:core:playback` `TeeVerdictTest` (9, seen failing first: every route says why its item cannot be teed: HLS, SABR, live manifest, torrent server, local file, a direct url with no audio stream opened, no recorded route, and the teeable case) and `:app` `QueueAutoDownloaderTest` (one new, seen failing first: the "not fetching while it streams" line carries the tee verdict). Live `SeveralSharedLinksAllLandTest` now pauses playback once all three links are queued, because the last share plays as a video over HLS, which the tee cannot cover and the downloader holds until it pauses.
- 2026-11-28 (ADR 186 amended: a video over HLS is fetched beside its stream, and the hold starts when the play is decided): `:core:playback` `StreamHoldTest` (5, seen failing first: `Hold(id=vid)` where an HLS video should be fetched beside its stream, and why; a podcast, SABR, live and the torrent server stay held, a route not recorded yet is held, a teeable item is neither) and `PlayRoutesTest` (3 new, seen failing first: a decided-but-not-handed-over play does not inherit an earlier route, `expected null, but was hls`; recording and forgetting a route tell watchers, `expected:<1> but was:<0>`); `:app` `StreamingIntentTest` (6, seen failing first: an item whose route is decided to stream counts as streaming before the player has it, `expected:<[null, x]> but was:<[null]>`; a pause lifts after the grace; no flicker between the call returning and the player saying it plays; a route that never reached the player is released; a newer decision is not ended by an older call returning; a file route is never streaming), `StreamHoldsTest` (3: the hold turns to "beside" when an HLS route lands, teeable is neither, SABR/podcast/live stay held) and `QueueAutoDownloaderTest` (3 new, one seen failing first: the playing HLS item is fetched first and the `fetching "a" beside its stream, on purpose … [route=hls]` line is said once, `said once: [pass over 2 outstanding …] expected:<1> but was:<0>`; a held item is never announced as beside; an item held while its play is set up is fetched once its route is HLS). **Not run on a phone or the emulator**: the real `route=hls` play, the line and the download completing while the video plays.
- `tools/crashlog-server/tests/test_screen.py` (two new, one seen failing first): the tunnel relay's address is accepted on its host only. `tools/state/test-newest-state.sh`: the newest state dump is never an emulator's `0.1.0-dev`, and both scripts use the one helper.

2026-11-20, ADR 185 (🧘 Long ones): `:core:domain` `LongOnesTest` (the 20-minute line to the second, the 2-per-source cap with the next channel filling the gap, the limit, Shorts by kind and by link, lives, an ended stream, undated, the look-up list newest first, a source at its cap not worth a look-up, duplicates, one channel through two listings, a podcast show as one source); `:app` `LongOnesTest` (lengths from the feed asking nothing, a look-up kept and never repeated, the stored-lookup fallback, newest-first stopping when full, the per-refresh budget, the cap over look-ups, Shorts and lives never asked, a live answer set aside, played / half-played / Not for me left out, mobile data asking nothing, a no-look-up refresh, podcasts capped, one refresh at a time, one video from two listings), `VideoLengthsTest` (kept across a restart, the set-aside windows, a none never kept, a throwing ask, the feed's lengths kept without asking), `PublishDaysTest` (unchanged, now on the shared `KeptFacts`); `:core:video` `TheLengthCheckReadsALengthWithoutSolvingAnythingTest` (every answer, no `n` solved, a bot check backs off, backing off asks nothing), `LookupsSurviveRestartsTest` (a length from a stored lookup after its URLs expired).

2026-11-27, ADR 192 (views everywhere, group news by id, Discover reach, `playing.route`):
- `:lib:innertube` `LockupParserTest` (two new, one seen failing first: `["107K","3d ago"]` is "107K views", with and without a channel line, never the author), `TheWatchPageCountsTheViewsTest` (the short count as written, a long one shortened, "No views" is none, a described video carries them, `videoDetails.viewCount` beats the page's), `TheWatchPageDatesTheVideoTest` (now through `WatchNextParser.facts`).
- `:lib:common` `ViewCountTextTest` (moved from `:core:domain`). `:core:domain` `WithStreamFromTest` (a resolution fills silent views, the listing's own wins), `PublishedAgeTest` (three new, seen failing first: a day-only date is Today, Yesterday, "5 days ago" or "3 months ago", judged against the viewer's own day; an exact time near noon is still hours).
- `:core:data` `ChannelFeedParserTest` (two new, seen failing first: the feed's own view counts per entry; absent or unreadable statistics are no views, not zero), `DiscoverWalkTest` (three new: heard neighbours are read to reach hop two with no song from them, the pass-through is capped at three pages, a dry step says why).
- `:app` `SharedMetadataRepairTest` (four new: views and date from one read, a date-holder asked for views alone, a song gets plays and never a date, Dewi's 5,857 rows ask 36 near rows and write one `pass:` line), `GroupNewsTest` (three new, two seen failing first: a video 47 s before the opening is announced once by a check 54 minutes later; never announced twice; over two days old is counted, not announced, and the log says why), `MusicDiscoverTest` (two new: the credited artist, the song's own radio with a note; the "nothing" end carries its reason), `FacedFromRowTest` (5), `PathTakenTest` (two new, one seen failing first: a "play or pause asked by…" line after the play hides its route; the playing item's own route). `:core:playback` `PlayRoutesTest` (3). `BreadcrumbsKeptLaneTest` (`group` is kept). `NotificationsInboxTest` (four new, seen failing first: reaching the end of New uploads brings the second page behind the first as already seen, a second ask while loading or after the last page asks nothing, a failed page keeps the rows and is asked for again, a repeated video is listed once).

2026-11-27, ADR 193 (played state pushed to and repaired on the account): `:core:domain` `AccountRepairTest` (a Played item at the 10% floor is finished, one the account reads at the end is not, an in-progress item well ahead is re-sent and one only a percent ahead is left to the pings, an account ahead or a figure that moved since Totum acted is left alone, once per figure) and `SegmentSkipDeciderTest` (seen red: a segment ending at 333,341 ms of a 333,333 ms item is clamped to the duration and ends the item, the same skip a third time within 10 s is given up, skips more than 10 s apart are not a loop, a new item resets). `:app` `WatchHistorySyncTest` (+3, two seen red: a video finished again after another played, or replayed from the start, is reported again; one sitting at its end is reported once), `ProgressOutboxDrainTest` (+5, two seen red: three refusals YouTube means for good end the row and say so once, a row already stubborn from thousands of old attempts gets there within a few passes, fewer than three do not, no-tracking-in-a-normal-answer is never ended), `PlayedStateRepairTest` (Played at 10% is finished once through the outbox and not again, in-progress ahead is re-sent as a position, an account ahead or moved is left alone, a test hold, a waiting outbox row and a non-YouTube id are skipped, the read-back and repair lines), `PlayedByHandReporterTest` (a hand mark reaches the account through `AccountPlaybackProgressStore`, an already Played item and a podcast do not, no length known says why, a reset pings 0 only where the account holds a position, a refused video is not queued). `:lib:innertube` `HttpYouTubeWatchHistoryTest` (+6, five seen red: a rewind to the very start is sent, the kept `yt-sync-item` line with pings, last cmt, final, session fresh or reused, age and HTTP status, a claimed-content refusal is `Refused`) and `PlaybackTrackingParserTest` (+2, seen red: claimed content, copyright and private are the video's own fault). `:lib:common` `BreadcrumbsKeptLaneTest` (`yt-sync-item` is kept, `yt-sync` is not).

## Batch C task U (27 Nov 2026)

Playback and queue fixes ([todo](../todos/batch-c-playback-and-queue-fixes.md), [ADR 194](../adr/0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md)). JVM unless noted.

| Test | Covers |
|---|---|
| `UpNextViewTest` (4) | the rows `upNextSkips` marks, a finished song, repeat on, and that the first unmarked row is what the advance and `NextLine` start |
| `PlaybackProblemTest` (+2) | `format_supported=YES` is a stopped decoder, the size and mime are read |
| `WayOutTest` (6) | Pi offers for a torrent, a Pi file and a Jellyfin-only device; the copy at the reach |
| `ADuplicateProblemIsToldOnceTest`, `DuplicateTapsTest` | the doubled toast, dropped at both ends |
| `ABestDownloadIsTheBestThisDeviceDecodesTest` (4) | the capped "best" selector, uncapped on a Pixel, an explicit height wins, `reach` |
| `LandscapeStageCapTest` (5) | the windowed landscape stage cap |
| `EndlessLabelTest` (+2) | a non-live radio block is "📻 Radio", Discover keeps its mark |
| `JobsLogTest` (4) | `home jobs` logged on change plus a periodic count |
| `BreadcrumbsKeptLaneTest` (+1) | the six new kept tags |
| `AnUnplayableVideoSaysWhyWordsTest` (+2, instrumented) | the stopped-decoder and beyond-the-device words |
| `RadioHeaderSaysWhetherItIsLiveTest` (3, instrumented) | the group header says ♾️ Endless only for the live station, 📻 / 🔭 "not topping up" otherwise |
| `StageDragLetsUpwardSwipesScrollTest` (2, instrumented) | an upward swipe on the stage scrolls, a downward one dismisses |
2026-11-27, the nightly instrumented job (see [nightly-ci-red-every-night](../todos/nightly-ci-red-every-night.md)): `ACommandFromAnotherThreadReachesTheControllerTest` (a play reason and the switch button given from a worker thread neither throw nor get lost: seen red with `MediaController method is called from a wrong thread`, the nightly's own message), `RadioRecoveryTest` (3: a network that returns at once costs no second attempt, one that does not is switched off and on again, one that never returns gives up after every attempt and says so; the second seen red against a single attempt). `AnHourLongItemDoesNotRebufferTest` now drives the queue on the main thread like its siblings, `SeveralSharedLinksAllLandTest` shares to `MainActivity` by component (the package alone matches `SendHomeActivity` too, and Android opens the chooser). `DeviceRadios.goOnline` retries the cycle and fails the test that left the device offline, not a later one. `tools/ci/github_runner_routes_test.py` (6) covers the ranges kept out of the live phase's tunnel.

## Batch C task Y: small leftovers (27 Nov 2026)

BBC open marks played ([ADR 184](../adr/0184-bbc-programmes-are-followable-sources-that-open-in-iplayer.md)), Long ones without ended streams
([ADR 185](../adr/0185-long-ones-are-built-from-what-is-cached-and-fill-in-lengths-lazily.md)), two preflight guards, the Home Assistant
jazz station ([todo](../todos/home-assistant-sounds-through-totum.md), [ADR 155](../adr/0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md)),
and the webOS 1008 line ([ADR 177](../adr/0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md)).

| Test | Covers |
|---|---|
| `AnIPlayerEpisodeOpensElsewhereAndNeverQueuesTest` (+3) | a hand-off that worked (tap, Peek) marks the episode played through `markPlayed`; a failed one and an automatic play mark nothing. Red first: `expected:<[bbc:m0033v6x, bbc:m0033jsv]> but was:<[]>` |
| `:core:domain` `LongOnesTest` (+3, 1 reworded) | an ended stream (`WAS_LIVE`) is never chosen; over 4 h left out and counted, exactly 4 h kept; a podcast episode of 6 h kept; a 9-hour video does not use up its channel's cap. Red first: `expected:<[four]> but was:<[practice, four, five]>` |
| `:app` `LongOnesTest` (+4) | a stream the look-up finds ended is out of that refresh and, after a restart, of the next unasked; a Live-tab video is never chosen; a registry-known stream stays out once the registry forgets it; a nine-hour video is left out. Mutation-checked: dropping the in-refresh removal gave `expected:<[talk]> but was:<[practice, talk]>` |
| `WebOsTvTest` (+3) | a 1008 close within two minutes of our own switch off is INFO "closed the connection as it switched off", no "unavailable" warning; a close with no switch off of ours still warns; a close ten minutes later is not part of it. Red first: the warning `webOS control unavailable, it could not be reached: the TV closed the connection (1008)` was logged |
| `test_audio_ctl.py` (+2, 3 changed), `test_audio_ctl_contract.py`, `HermesAdapterContractTest` (+1) | jazz is SomaFM Sonic Universe as a plain `audio=` podcast item, id `station:jazz`, no YouTube; the golden fixtures were regenerated. Red first: `'station:jazz' != 'Dx5qFachd3A'` |
| `YouTubeGateTest` (+1), `MpvPlayerTest` (+1) | a plain http mp3 radio address reaches the speaker's mpv as it is and never touches YouTube or yt-dlp |
| `tools/ci/preflight_conflict_markers_test.py` (13) | the merge-conflict marker guard (a whole conflict, a Markdown underline is not a marker, an opener or closer alone, diff3, prose mid-line, CRLF, the repo is clean) and the Python suite discovery (`server/**`, `tools/handoff/**`, nested, a directory named like a test). The guard was also seen failing preflight on a marker put into `AGENTS.md` for a minute |

## The LG and Kodi on the real devices (28 Nov 2026)

[ADR 177](../adr/0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md), "Seen on the real devices". All
`:cli`, all against the fakes; none was run on the real TV. Each was run red first against the old behaviour (the new API shaped
but doing what the old code did).

| Test | Covers |
|---|---|
| `DevicePowersTest` (+12; three are the sign-of-life guard: a TV with webOS down and the cast port answering, through its own CEC step and through an awake Kodi stick, and a TV webOS says is on standby with the port answering, are never sent a sleep and wake, and the log says why; red: `expected:<[]> but was:<[sleep, wake]>`) | a paired TV whose webOS cannot be reached is asleep even while its cast port answers, and never flips back (red: `expected:<ASLEEP> but was:<ON>`); a TV never paired is still judged by its port; each power change logs what webOS and the port said, once; an awake stick with its TV off has its sleep and wake cycled, with its TV on is left alone; wake-on-LAN first and then, with no answer, the CEC cycle through the stick shown on the TV, and not at all when the wake-on-LAN works; a TV that stays dark gets one cycle, not one per attempt; a TV with no MAC is woken over CEC at once (red: `expected:<[sleep, wake]> but was:<[]>`) |
| `DevicePowersTest` (+2, 1 rewritten; after v0.1.978) | a failed webOS connect while the TV is on and its cast port answers holds ON, logs one "unsure" line and flips nothing (red: `the blip read as ASLEEP expected:<ON> but was:<ASLEEP>`); webOS unreachable with the port silent, and webOS answering `Suspend`, are asleep; a TV already asleep stays asleep when the port starts answering with webOS down |
| `SteppedPowerUnsureTest` (3), `DevicePowersTest` (+1, 1 changed; later 28 Nov) | a play to a TV whose webOS could not be asked but whose cast port answers sends the immediate wake step, logs "unknown, maybe on" and connects at once with no wait (red: `assertTrue(wake.ensureAwake())` failed, the old code waiting out the timeout); a TV that is really off is woken and waited for as before; a TV that answers is not woken; a silent cast port is named by host and port in the power evidence (red: `cast port  silent`) |
| `SteppedPowerDeferredStepTest` (3) | a step with `startsAfterMs` is held back until the device has been silent that long, never run if it answers first, and logged with the silence that led to it (red: `expected:<[cec@5000]> but was:<[cec@0]>`) |
| `CecNudgeTest` (6) | any sign the TV is on sends nothing, logs the sign and does not start the gap; sleep key, six seconds, wake key; a second nudge inside 30 s is skipped and logged; one after the gap goes again; adb that cannot connect sends nothing; a refused sleep key sends no wake key and does not start the gap |
| `ShownOnStepTest` (4) | a TV that did not come on is not called on, in the step's name or the log; one with no way to wake it and asleep is not counted on; the input is not asked for of a TV that is off (red: it dialled webOS anyway); a TV that is on is put on the input and the log says so |
| `KodiUnreachableWordsTest` (4) | a refused sign-in reads `🔑 Kodi refused the sign-in: check its web server password`, no credentials file reads `🔑 Totum has no sign-in for Kodi: check TOTUM_KODI_CREDENTIALS`, a Kodi that does not answer still reads "isn't connected", the link carries the reason and a good sign-in clears it |
| `TargetDeckVolumeRefusalTest` (4) | a volume with nowhere to go is not applied, not logged as set, and the state's `problem` says why (red: `expected:<[]> but was:<[2]>`); the next one that goes through clears it; a Chromecast helper that is not running refuses, through the player and the protocol picker; a control that can always be sent to never does |

Harness trap: the first version of the flapping test passed against the old code, because its listener never accepted a connection and
the port most likely stopped answering once the listener's backlog filled (not measured; the old code was seen answering `true` on a
direct probe, then `false` a few probes later). The listener now accepts and closes each connection, and the test went red as it should.
## `StreamRelayTest`: a released port is not yours, and two ffmpegs do not log in order (2026-11-28)

CI run 46100073263 (f6d97a91) failed `a YouTube sound cast to a TV is decoded by ffmpeg from the Pi's own
relay` with `java.net.ProtocolException: unexpected end of stream` at the fetch helper, once in 899 `:cli`
tests. The fixture picks its Pi port with `ServerSocket(0).use { it.localPort }` (released at once) and the
fake YouTube server asked for `bind(0)` before the Pi server bound that port. If the kernel hands the Pi's
number to the fake, `CastHttpServer.start` falls back to a free port, the manifest still says the number it
was given, and `audio/0.m4s` lands on the fake, which answers a plain GET with 1000 of 5000 bytes. Forcing
the fake onto the Pi's port reproduced the exact stack (`StreamRelayTest.kt:79` via `:217`); a natural
reproduction never came (0 of 100 idle, 0 of 100 under CPU pressure), so the one-off is explained by that
mechanism and not seen to happen unforced.

The loop under CPU pressure (`taskset -c 0-1` plus six `yes`) found a second race in the same test:
12 of 200 runs failed because the two fake ffmpeg processes (decoder, encoder) each logged one argument
per line into one file, so the lines interleaved and `indexOf("-i")` found the encoder's `-i -`. The fake
now logs one line per invocation and the test reads the decoder's line (the one with `-vn`). 0 of 300 after.

The fake upstream now re-binds until it is not on the Pi's port, and `CastHttpServer`'s fallback line says
which port it took instead and that addresses built for the old one reach someone else. Other fixtures with
the same release-then-bind pattern (`CastBrainTest`, `BrowserServingTest`, `CastOutEndToEndTest`) were not
changed; none runs a second listener on `bind(0)` before the first binds.

## Three real-device cast fixes of 28 November (2026-11-28, ADR 156 and 164 amended)

| Test | What it proves |
|---|---|
| `MkvTracksBeyondTheHeadTest` (5, `:core:cast`) | an MKV with Tracks behind a 70 KB Void, or Tracks and Info after the clusters, is probed through the SeekHead with Tracks fetched by range (not the whole file) and cut into the same segments, byte for byte, as the original (red: `UnreadableLayout: MKV Tracks are not in its first 65536 bytes`); a source that will not answer the range, or a file with no SeekHead, is still refused with its reason (`… the source would not give the range at N …`, `… its SeekHead names no position for them`); a file laid out as mkvmerge does reads nothing but the Cues past the head. The fixtures are built by `MkvFixtures` from `avc.mkv`, with the SeekHead and Cues rewritten |
| `CastStreamServerMkvTracksTest` (2, `:core:cast`) | the same two layouts served by a ranged HTTP origin reach the TV with a video AdaptationSet, init and first segment (not sound only) |
| `HlsRelayCaptionsTest` (6, `:core:cast`) | the relayed master carries each caption track as an `EXT-X-MEDIA TYPE=SUBTITLES` group with `SUBTITLES=` on every variant (red: `expected:<2> but was:<0>`); each track's playlist is one VOD segment as long as the item and its `.vtt` is cleaned WebVTT (SubRip converted; red: 404); an item with none, a master that already offers subtitles and a media playlist are left as they were; an index never listed is a 404 and not a cast failure |
| `HlsRelayUnlistedNameTest` (2, `:core:cast`) | Kodi's empty request (the bare session address, trailing slash, an unlisted name) is a 404 that never reaches `tvs.failed`, asks nothing of the source, and the entry still plays (red: `counted as a failure … the source answered 404 for `) |
| `JellyfinSubtitlesTest` (4, `:cli`) | a Jellyfin item's text subtitle streams become `CastSubtitleSource`s at Jellyfin's WebVTT address (language normalised, label from the display title), a picture-based stream is skipped, and no answer, no streams, bad JSON or a bad id offers none without throwing |
| `TargetStreamsJellyfinSubtitlesTest` (3, `:cli`) | a Jellyfin item cast to a picture-showing TV carries the tracks; a speaker is not asked; with no lookup configured it still casts with none |

## YouTube-only-HLS cast: relayed by the one stream server (2026-11-28, ADR 156 amended)

| Test | What it proves |
|---|---|
| `CastStreamServerHlsRelayTest` (9, `:core:cast`) | a googlevideo HLS master given to `urlFor` is answered with `…/c/<token>/relay.m3u8`, never a googlevideo address (red: `the TV was handed nothing but the raw manifest, which it cannot fetch`); master, variant, `EXT-X-KEY` and segments are served from a fake upstream by the real HTTP server with every address rewritten, `.ts` typed `video/mp2t`, and the content type `application/x-mpegURL`; a `Range` is passed on and answered 206 with its `Content-Range`; a playlist is read afresh each time so a live stream lists new segments and old ones keep their names; a refused segment is passed on and three refusals reach `tvs.failed`; release makes the relay answer 404 and a name it never listed is never fetched; a third-party `.m3u8`, a googlevideo `.mpd` and a googlevideo muxed stream are still given as they are; no address means given as it is; `CastFormat.mimeOf`; `HlsRelay.resolve` |
| `ChromecastHlsOnlyTest` (4, `:cli`) | the real failure replayed: a resolved item whose only address is the YouTube HLS manifest, played on the LG, loads a relay address (red: `the LG was handed https://manifest.googlevideo.com/… as video/mp4`) with `application/x-mpegURL`, nothing is asked of YouTube until the TV asks, and the playlist, variant and segments come back through the Pi's server; an HLS-format device gets the same; stop withdraws the relay; a non-YouTube manifest is loaded as before. Ports: the Pi server is bound first (`PiStreams.start()`) and the fixture retries until it holds the port it named, and the fake upstream is a function, so no second listener can take it |

2026-11-27, ADR 189 (casting starts fast):
- `:lib:ytdlp` test fixtures `YtDlpEngineContract` (4), run by `:lib:ytdlp-process` `ProcessYtDlpEngineContractTest` (seen failing against a process-per-call runner: 3 of 4 red), by `totum_engine_policy_test.py` (2, in preflight) and instrumented by `ChaquopyYtDlpEngineContractTest` (`:app` androidTest, because only the app bundles QuickJS: in `:lib:ytdlp-chaquopy`'s own test app every solve answered "no JavaScript runtime bundled" and 3 of 4 failed; run on `totum-api35` with `am instrument` on 2026-11-28: 4 of 4 pass, through the same V8-over-QuickJS path the phone uses).
- `:core:data` `StartPointOnTheWireTest` (5; two seen failing first: an absent start point was sent as 0, and read as 0).
- `:lib:ytdlp-process` `PythonWorkerTest` (5, against a stub script: one process answers every request by its id; a worker that dies mid-request, hangs past its timeout, answers for another request or is killed between requests is replaced by a fresh one; the out-of-step one seen failing with the id check removed).
- `:cli` `TargetDeckStartTest` (7 new: the account's place, explicit zero, a place the phone asked for, a start with no place at all, live and jumps, the look-up beside the link and not repeated, a look-up that threw; the account's place and the look-up beside the link seen failing with each disabled), `PlayerWarmerTest` (5; "not again while it is the same build" seen failing with the memory removed).
- `:app` `TargetsRepositoryTest` (7 new: the place sent, the starting item's place, none known, none for add-to-end, the resolve handed over, none on a metered network, none when nothing starts; the two place tests seen failing with the place never read).
- `:core:video` `ResolveHandOverTest` (8: offer, refusals, a kept resolve, a 403 and an unreachable stream, a newer Pi copy, unreadable, and a Pi that plays a handed resolve without extracting; the refused and unreachable cases seen failing with the probe skipped).

## The signed-in solve runs the TV player first (28 Nov 2026, ADR 12 amended)

- `:core:video` `TheSignedInSolveStartsWithTheTvPlayerTest` (4: `n` is asked of the build's TV script first and a script only the TV one can solve is enough; the web script is asked only for what the TV one left; neither solving anything leaves nothing fetchable and the caller falls back; a ciphered format is signed against the TV script first. Seen failing against the old code: `the TV script solved it, so the format is playable: null`, and `expected:<[…tv-player-ias.js, …base.js]> but was:<[…base.js]>`).
- `:lib:innertube` `SolveAcrossScriptsTest` (6: the first script that answers everything is the only one asked; the next is asked for the remainder only; a throwing script is skipped; a cancellation is not swallowed; each attempt and each hand-over is logged with script, counts and time; nothing solved names every script tried) and `HttpSignatureTimestampSourceTest` (2 new: the scripts are the TV player then the web player of the build; no build known means none). First red as compile failures, the new API not existing.
- `:lib:ytdlp` `EverySolveNamesWhoAnsweredTest` (3: a solve nobody answered names each solver, its counts, time and error and is a warning; the solver that answered is named; a bridge with no `solvers` field says nothing. The first two seen failing: no line named the solvers).
- `lib/ytdlp-chaquopy/src/test/python/totum_engine_policy_test.py` `SolverScriptsTest` (3, real yt-dlp and node, in preflight; fixture `player-b485e332-tv.js.gz`, the TV script of a build whose web script the bundled solver cannot run: it is solved with the known answers; the JSON names the solver, its request count and time; an unreachable script reports its error. Seen failing against the old bridge with `KeyError: 'solvers'`). **Not run on a phone or on the emulator**: the V8 half of the solve (the real isolate) is unchanged and only reached through the same scripts.

## Nearby Wi-Fi discovery and shared pure-Kotlin DLNA & AirPlay (2026-12-01, ADR 201)

- **`:core:cast`** (502/502 unit tests, 91.54% line coverage via `koverVerify`):
  - `AirPlayCryptoTest`: RFC 7748 §5.2 & §6.1 X25519 vectors, RFC 8032 §7.1 Ed25519 vectors 1–3, SRP-6a + HKDF-SHA-512 + ChaCha20-Poly1305.
  - `BplistTest`, `Tlv8Test`, `HapCredentialsTest` (4-part pyatv hex round-trip, redacted `toString()`).
  - `HapPairingAndTransportTest` & `AirPlayControlTest` against in-process `FakeAirPlayServer` over real TCP sockets: Pair-Setup M1–M6, Pair-Verify M1–M4, Video v2 (`SETUP` type 130, `insertPlayQueueItem`, `playbackInfo` `CMTime`, `setRate` pause/resume, `seek` with `item={uuid}`, `itemPlayedToEnd`) and Video v1 (`/play`, `/playback-info`, `/rate`, `/scrub`, `/stop`).
  - `SsdpDiscoveryTest` (loopback UDP responder + `FakeRenderer`), `NearbyDeduplicatorTest`, `AirPlayFeaturesTest`, `UpnpTest`, `DlnaControlTest`, plus `/cast-out` HLS in `PublicCastRouteTest` and `CastOutEndToEndTest`.
  - **Real TV verification (2026-12-01)**: pure-Kotlin `AirPlayControl` verified live against LG OLED65C24LA (`192.168.0.219`, volume held at 2%): parsed existing pyatv credentials, `pair-verify`, opened v2 `streamID=1`, played Apple fMP4 HLS (`0 → 5050 ms`, `dur=600000 ms`), paused (`6133 ms`), resumed (`7667 ms`), sought to `120 s` (`121233 ms`), and released cleanly.
- **`:core:playback`**: `CastControlPlayerTest` (load, `CastReading` state/extrapolated position mapping, pause/resume, seek, DLNA volume, lost-connection recovery).
- **`:app`**: `NearbyDeviceControllerTest` (Chromecast route selection, DLNA direct connect, paired vs unpaired AirPlay, PIN submit/retry/cancel, play item on nearby), `AirPlayCredentialStoreTest` (redacted logs, round-trip persistence).
- **`server/totum-cli/airplay_helper_test.py`**: `WakeGraceRetryTest` (2 tests, seen red before the retry loop was added: transient empty first scan retries once and connects; persistent empty scan fails after `SCAN_ATTEMPTS`). **Not run on a physical phone**: `NsdManager`/`MulticastLock` Wi-Fi discovery and `AirPlayPinDialog` awaiting Pixel 7 install.

## The format matrix (28 Nov 2026)

Step 1 of "support the formats torrents and YouTube use": [format-support](../features/format-support.md), [format-gaps](../todos/format-gaps.md).
A measurement, not a fix, so none of these has a red-first story. The Python suites run in `tools/ci/preflight.py` (`tools/formats/*_test.py` is in its
globs); the two Kotlin measurement classes skip, and pass, when there is no corpus, so CI never runs them.

| Test | Covers |
|---|---|
| `tools/formats/corpus_test.py` (14) | the 89-file table: ids and file names unique, every recipe names a video, audio and subtitle kind that exist and a container that can hold them (WebM holds only VP8/VP9/AV1 and Opus/Vorbis), every recipe builds a command with no blank argument, the committed `corpus-manifest.json` equals what the table says, and the containers, audio codecs and awkward cases the brief named are all there; PGS stream is whole display sets, its first at time 0 (so a muxer does not shift the cues) and its cues at 2, 8 and 14 s |
| `tools/formats/mkv_relayout_test.py` (13) | on a synthetic Matroska file: `tracks-end` and `tracks-after-cluster1` give the claimed element order, the SeekHead points at the right elements and names the Tracks, every Cue still points at a cluster after the clusters shift, the clusters are byte-identical, the Segment size covers the file, the SeekHead and Void keep their combined size, a SeekHead that does not fit its Void is refused; EBML sizes, voids and unknown sizes |
| `tools/formats/pi_cast_matrix_test.py` (21) | the Pi harness against a fake Pi API and, for the start delay, a scripted target on a virtual clock: it refuses with no volume command and sends nothing (`EXIT_USAGE`), names a target with no command, refuses `{host}` for a target with none, **stops before any play when a volume check fails** (`EXIT_VOLUME`, no POST), checks each target's volume with its own host before every play (the source probe included), records a column per target with the right mark for plays / sound only / fails / stuck, stops before anything plays when a target is not listed; **the source preflight stops the run (`EXIT_SOURCE`) after one probe queue when the fake Pi never fetches from the harness, and passes and is stopped before the matrix when it does**; the default serve port is 8888; **a target at 0 for 9 s then ×1.0 is ✅ with a start delay of about 9 s, one that never moves is ⏳ and the wait is capped, one that crawls at ×0.3 after starting is ⏳, the hold runs after the first movement, the delay shows in the JSON and the table**; target and volume-command parsing, byte ranges, classification |
| `tools/formats/photos_test.py` (10) | the 14-photo table (ids and files unique; JPEG, PNG, WebP still and animated, GIF, AVIF, HEIC and a motion photo all there; EXIF orientations 6 and 8 swap the shown size and 3 does not; the manifest carries the expectation); the HEIF writer (ftyp `heic`, ftyp, meta, mdat in that order; the item location points at the first length-prefixed slice; `ispe` and `hvcC` carry the size and the profile read after removing emulation-prevention bytes; a stream with no slices is refused); the motion-photo XMP names the video length |
| `tools/formats/route_report_test.py` (18) | the brain table keeps the five columns of an older result and adds the two HLS ones when the result has them; the join of the phone matrix with the On-this-phone lookup: a file MediaStore never lists is invisible whatever the player does, a video listed as audio is played as sound only, a listed video takes the player's verdict, a no-picture file listed as video is flagged; the photo verdict accepts a scaled viewer, catches an ignored EXIF orientation, a viewer or screen that shows nothing, an animation shown as one frame (and one the platform itself decodes still) and a motion photo shown without its video; `render_results` rewrites only the named block |
| `AFormatMatrixOnThisDeviceTest` (instrumented, `:core:playback`, skips without a corpus) | the phone matrix: every corpus file through the real renderers and extractors, muted, to a throwaway surface; records tracks and their support, decoders, first frame, frames and audio buffers rendered, a seek, subtitle cues and errors; resumes after a decoder that kills the process |
| `AFormatMatrixOnThisPhoneTest` (instrumented, `:app`, skips when nothing is in MediaStore under `format-corpus`) | the On-this-phone route: after MediaStore has scanned the pushed corpus, the app's own `MediaStorePhoneSource` lists each tab, and each row records its MIME type, duration, tab, `PlayHandle`, `Picture`, `routeNow` route, whether the path can be read and whether the grid thumbnail exists; each photo also goes through Coil as the viewer does, the platform `ImageDecoder`, and `AndroidScreenPictures` as "Show on a screen" does |
| `FormatCorpusCastBrainTest` (`:core:cast`, skips without `TOTUM_FORMAT_CORPUS`) | the real `CastStreamServer` over every video and sound of the corpus (the manifest's `files`, not the photos), as a file on this machine and as an address, for seven screens (LG, Ultra, generic Chromecast, Kodi, PC browser, and an LG and a model-less TV over HLS, which is how a nearby AirPlay or DLNA TV is fed, ADR 201) |

## One safe XML parser on Android's Harmony parser (2026-12-02, ADR 201 amended)

- **`:lib:common`** `SafeXmlTest` (20; since the prolog scan, 2026-12-02: CDATA show notes that mention `<!DOCTYPE` / `<!ENTITY` parse, a prolog
  comment that mentions them is no refusal, a PI that opens a `<![CDATA[` cannot hide a real DOCTYPE after it, an unterminated
  comment, PI or DOCTYPE, a second DOCTYPE, `<!ENTITY` or CDATA in the prolog and text before the root are refused, a quoted `>` or `[` in a
  DOCTYPE literal counts for nothing, a BOM and a prolog of comments and PIs are skipped, a DOCTYPE after the root is rejected by the
  parser itself, and the Netscape RSS 0.91 DOCTYPE parses under `DECLARATION_ONLY`. Seen failing first against the whole-text scan:
  `SafeXml$Refused: test: XML refused because it declares an ENTITY` for the CDATA and the prolog-comment cases, and an unterminated
  comment that reached the parser as a plain `SAXParseException` instead of a refusal; `RssParserTest` two new cases failed as
  `RssParseResult$Failure cannot be cast to …Success`): an ordinary document parses on the JDK parser and on `HarmonyLikeDocumentBuilderFactory` (a test
  fixture whose `setFeature` throws `ParserConfigurationException` and whose `setXIncludeAware` throws, installed through the
  `javax.xml.parsers.DocumentBuilderFactory` system property, so production code needs no seam); the refused toggles are counted per
  feature and logged once, naming the caller; a DOCTYPE or ENTITY is refused with and without the toggles; a refusal is a
  `SAXException`; `DECLARATION_ONLY` allows Apple's bare plist DOCTYPE and refuses an ENTITY, an internal subset and
  ELEMENT/ATTLIST/NOTATION; UTF-16 text is refused; the refusal line names caller, reason and size and never the document;
  namespace awareness is the caller's choice.
- **`:core:cast`** `BplistTest` (2 new) and `UpnpTest` (now on the shared fixture): an XML plist decodes on the Harmony-like parser and
  an XML plist declaring an ENTITY is refused. Seen failing first against the old `Bplist`:
  `javax.xml.parsers.ParserConfigurationException: http://javax.xml.XMLConstants/feature/secure-processing` (the production
  crash of 0.1.1009) and `expected org.xml.sax.SAXException to be thrown, but nothing was thrown` (the declared entity parsed).
  **Not run on the real Pixel 7 or the Android runtime**: the fixture imitates the two behaviours in the crash report only.
- **`:core:data`** `RssParserTest`, `ChannelFeedParserTest`, `SubscriptionImportParserTest` (1 new each): a feed, a channel feed and an
  OPML read on the Harmony-like parser, and one declaring an ENTITY is refused there too. Seen failing first against the old
  `hardenedDocumentBuilderFactory()`: `expected null, but was:<[]>` (channel feed parsed) and an `AssertionError` (RSS parsed as a
  success); the OPML case already passed.

## A frozen picture steps down (2 Dec 2026, ADR 204)

- **Seen red first** (against stubs that answered "no step", since new-API tests are first compile failures): `:core:domain`
  `PictureCeilingTest` (11; failed at lines 20, 27, 34, 41, 48, 63, 75, 87, 94), `:core:cast` `PictureStallJudgeTest` (13 when
  written, 23 after the drop-ratio trigger, **37 now**; failed
  at lines 57, 69, 80, 92, 111, 134, 148, 159, 182, 198, 209) and `:core:video` `StreamChoicesTest` ceiling cases (lines 120, 130,
  143, 148, including "the remembered height is unchanged").
- **Written with or after the code, not seen red:** `TheLadderKeepsTheLowerFrameRatesTest` (5), `CastLadderTest` and
  `CastBestRungOnlyTest` frame-rate cases, `CastStreamServerFrameRateStepTest` (4: 60 to 30 then a reload keeps it, 30 to a lower
  height, the bottom returns null, a fresh play forgets), `:core:playback` `CastLadderLinesTest` (4, three- and four-field lines),
  `:cli` `TargetDeckPictureStepDownTest` (5: steps at 10 s, waits a window, a moving picture never steps, a sound-only target never,
  nothing lower asks once), `:app` `AStalledPictureStepsDownTest` (9: fps first then height, never below the lowest rung, per video
  only, the hand-chosen height and the Settings cap untouched, another video's report ignored, a hand pick lifts the ceiling) and
  `PictureStallStepperTest` (3).
- **Not covered:** the service to controller custom commands (`ACTION_PICTURE_STALLED` / `ACTION_PICTURE_HANDLED`) and `PictureWatch`'s
  sampling on a device, and the real AV1 1080p60 at 2x case on the Pixel 7.
- **The drop-ratio trigger (3 Dec 2026, ADR 204 amendment), seen red first** against a stub that carried the new fields and
  answered as before: `:core:cast` `PictureStallJudgeTest` went from 12 to 23 tests with 8 of the 23 failing, at lines 207
  (90% dropped for 10 s: `expected:<STEP_DOWN> but was:<MOVING>`), 219 (80% does not step; null drop ratio), 233 (exactly 85%
  versus 85.8%), 266 (a full ten seconds after buffering: `expected:<STEP_DOWN> but was:<MOVING>`), 287 (skipped frames are not
  drops), 314 (one step per window), 336 (gives up once at the lowest rung: `it said it gave up: [MOVING, …]`) and 369 (a healthy
  window re-arms it). The others of the new cases (a brief burst does not step, too few frames, a replaced decoder) pass on the
  stub because "no step" is what it answers, so they are guards on the new code rather than seen red. One existing test, "any
  rendered frame in the window starts the count again", used 500 drops against 1 rendered frame and was rewritten to light drops
  because the new rule rightly steps on it.
- **Not covered:** the trigger on a device (which counter Skip silences' cuts land in), and any Pi equivalent (the Pi has no frame
  counts).
- **Brief buffering pauses the window (3 Dec 2026, ADR 204 amendment), seen red first** against the unchanged judge:
  `:core:cast` `PictureStallJudgeTest` went from 23 to 37 tests; with the new cases added, 5 of 29 failed, at lines 266 ("ten
  seconds of playing time, not of wall time": `expected:<STEP_DOWN> but was:<MOVING>`; this test replaces "buffering never counts
  as dropping and restarts the window", which asserted the reversed behaviour), 318 (a 93% slideshow with 1 s buffering blips every
  6 s: `it never stepped: [WAITING, MOVING, MOVING, MOVING, MOVING, MOVING, BUFFERING, WAITING, …]`, the verdict cycle of the
  device trace), 329 (the same sampled every 2 s: `it never stepped: [WAITING, MOVING, MOVING, BUFFERING, WAITING, …]`), 350 (no
  frames with blips: `it never stepped: [WAITING, WAITING, …, BUFFERING, WAITING, …]`) and 363 (a 12 s buffering under the cap:
  `expected:<23000> but was:<28000>`). Written after the code and green on the old judge because it already never stepped or
  always reset, so they guard the new one: the 70% slideshow with a 1,500-frame catch-up burst after every blip never steps,
  the 15 s cap (16 s and 17 s reset, exactly 15 s pauses), a seek or new item while buffering, a user pause, leaving the screen,
  a decoder replaced while buffering, buffering before the first baseline, the window notes (paused, resumed, reset: one each) and
  the Pi's frozen-position rule across a buffering. `PictureWatch`'s seek listener and its log lines are not covered (they need
  a device).

## Every video row gets a length (4 Dec 2026, ADR 211)

- **Seen red first** (the bug fixes): `:lib:innertube` `VideoTileParserTest`, with the old first-overlay-with-any-text rule put
  back, failed two of its three new cases: `the length is read from the overlay that carries a clock, not only the first with any
  text` (`expected:<1590> but was:<null>`) and `a zero length is no length` (`expected null, but was:<0>`); `:app`
  `LengthBackfillTest` `the repairer and a row asking about one video at once share one ask` failed with
  `expected:<[vid00000001]> but was:<[vid00000001, vid00000001]>` before `find` kept one in-flight answer per id.
- **Written with the code, not seen red:** `:core:domain` `LengthWantedTest` (5: wants one, already has one, live, a link that is
  not its own watch page, `withLength` fills only silence); `:app` `LengthBackfillTest` (16: the write-back, every ask inside the
  gate's context, never more than four in flight of twelve rows, newest rows first, a row gone before the 400 ms settle is never
  asked, the 60 per window cap on Wi-Fi and the 10 on mobile data and the next window, a free or kept length costs no ask, a length
  is fetched once, a live stream and a row with a length are never asked, a live-now answer writes nothing, a failing write-back
  keeps the length, the player's length is written once and never overwrites, the summary counts rows shown since launch),
  `LengthsFromPlaybackTest` (5), `VideoLengthsTest` (6, moved from `longones/`), `SharedMetadataRepairLengthTest` (3: a queued row
  with a date and views but no length learns it through the repairer; **5,857 queue rows plus one running download ask only the
  36 rows near the playhead and that download**; a length that cannot be learned now is retried later), `:core:data`
  `RssParserTest` (every `itunes:duration` format: seconds, `MM:SS`, `HH:MM:SS`, a decimal, padded; `0`, empty and prose are none).
- **Seen on the emulator** (signed in, rows seeded with no length): the repairer filled the near-window rows, the back-fill filled
  a row 100 places away, one ask each, and the Queue drew the lengths (ADR 211, Evidence).
- **Not covered:** `rowFace()` and `shownLength` (Compose; looked at on the emulator only), New uploads and Carry on rows with no
  length, and the phone itself.
