---
title: Casting
kind: feature
area: playback
status: built — in use with the LG and the Chromecast Ultra (fixed from Dewi's diagnostics of 7 to 11 November, ADR 164); the TV volume, the read-ahead, the 12 s step-down, SubRip on the LG, the Pi's casting and casting from a friend's house, to a Chromecast or a PC screen (ADR 182, built 2026-11-27, PC screen 2026-11-28; the Pi side live since 2026-11-28) are not yet seen on a real TV
updated: 2026-12-31
---

# Casting

> **Status correction (2026-11-14).** The status said `prototype` (the index row still dated it 2026-10-21). It has since been used on the
> real LG and Chromecast Ultra and repaired from phone reports (20261031T100318, 20261101T174143, 20261101T205710 and the diagnostics
> of 7 to 11 November, [ADR 164](../adr/0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md)), so "prototype" understated
> it. Still **not seen on a real TV**, per this doc: the TV's volume (2026-11-06, "Not yet seen on a device"), the read-ahead on a
> throttled link, the 12 s step-down, SubRip captions on the LG, the PC screen's seek bar against a real phone (ADR 164's own
> "needs a real TV" list), the 24 fps on 60 Hz judder (still a suspect), a generic Chromecast taking H.264 and the 8 s start watchdog ([ADR 179](../adr/0179-a-silent-cast-moves-to-the-next-codec-and-an-unmeasured-tv-gets-h264-first.md), nothing run against a real generic Chromecast), and the Pi casting with the same code
> ([pi-plays-everywhere](pi-plays-everywhere.md): the relay is not yet seen on a real TV).

Cast (the button in the player's top bar) sends what is playing to a Google Cast device. Totum stays the brain: the TV
plays a stream the phone serves, so Totum's queue, autoplay, boost and position carry on as they do on the phone
([ADR 68](../adr/0068-cast-a-stream-the-phone-serves.md)).

- **Video:** YouTube's original video packets, relayed by the phone untouched (never re-encoded).
- **Audio:** decoded on the phone, through the same boost and (for talk, audio-only) the same silence skipping as local
  playback, re-encoded to AAC in 4 s segments. With skips on, Totum keeps episode time and moves on at the real end.
- **Speed** plays on the TV at the chosen rate.
- **Seeking** with the TV remote works; **next** on the TV remote moves Totum's queue (while the next item is waiting
  on the TV, its last 75 s); the TV moves to the next queue item by itself at the end of one.
- **Stop casting** hands back to the phone at the TV's position, picture and all.
- **Listen-only on a TV (2026-12-27):** every item with a picture offers **🎧 Listen** in the player's quick strip and item menu while casting
  to any TV (DLNA, CastBay, Kodi, AirPlay, Chromecast, Totum TV, browser screen, and Pi targets via `SoundSettings.audioOnly`), switching the
  TV to sound-only at the current position without changing the phone's saved mode and flipping the button to **🎬 Watch** to bring the picture back.

- **Downloads** cast with their picture: the video track is copied (never re-encoded) into a seekable WebM or MP4
  once and cached.

- **Formats for the TV:** 4K VP9 and HEVC on the LG (H.264 only to 1080p, never AV1), 1080p on the Chromecast Ultra
  (measured); starting or stopping a cast switches the current video to the right stream. The TV is sent only the best
  picture it can show (ADR 122).
- **Everything names the device that plays (28 Dec 2026):** while this device's queue plays on a nearby one, by Google Cast, AirPlay, DLNA or
  Totum TV, a row says "▶️ Playing on <device>" and not "on this phone" (`PhoneNow.castTo`), the Queue tab has a chip "📺 <device>, plays this
  phone's queue", and "➕ Play on…" counts the nearby devices. The history says "Played on <device>" for what began while casting; an item that
  was sent there halfway still says this phone.
- **You can see you are casting:** "📺 Casting to <device>" across the mini player and the full player, with the Cast
  button in it.
- **Sound only, said out loud:** a video the TV cannot show gets Totum's processed sound, and the strip
  says "⚠️ <device> can't show this video (AV1 1080p), so it plays the sound only". A video in a container Totum cannot send (MPEG-TS, M2TS, FLV,
  MPEG-PS, WMV, AVI) is named the same way, on the phone and in the Pi's notice (ADR 258).
- **Subtitles** on the TV come from the player's usual Subtitles button; its menu says they show on the TV.
- **Android 17:** the first Cast tap asks for local network access ("Nearby devices").

- **Torrents while streaming** cast with their picture: the MKV is repackaged into MP4 pieces as the TV asks, nothing
  re-encoded (H.264 and HEVC).
- **Ordinary MP4s** (index at the end, not fragmented) cast with their picture too, repackaged the same way
  (2026-10-28).
- **Said before you pick it:** while casting, a torrent result whose name says XviD, DivX, AVI or AV1 carries
  "🔊 Sound only on the TV (XviD)", since no measured TV decodes those (`soundOnlyOnTheTvByName`, 2026-10-28).

- **Live streams** cast: the phone relays the live segments (the TV cannot fetch them itself); sound as YouTube
  sends it, without Totum's boost yet ([ADR 69](../adr/0069-live-streams-play-a-manifest-totum-builds.md)).

Not yet: Totum's boost on live sound while casting; an opt-in re-encode for a video the TV cannot show; YouTube subtitle fetches
going through the politeness gate when the Pi casts, and in the phone's own player. When the phone casts they do (2026-12-25, `PoliteSubtitles`):
they take a place in the one gate, a 429 slows every YouTube call down, and in such a pause the TV is answered at once, without subtitles, and
YouTube is not asked. Tests: `PoliteSubtitlesTest`, `HlsRelayCaptionsTest`.

Bench: `tools/cast-bench/` (README there). With no TV free, `tools/cast-bench/standin/standin.sh` plays what Totum
would cast in Shaka Player in a private headless Edge and times start, seeks and subtitles.

Diagnostics: every decision logs under `[cast]` (`dewidebug`): the manifest URL and what it carries, each request the
TV makes, audio production from which segment and why, the boost changing mid-cast, the receiver dropping an item and
whether that was its end, `cast status: device=… refused=…`, `the TV gets sound only — its video is …`, `subtitles on
the TV: …`, each producer restart's `source opened/was waiting in`, `seeked to … skipped N packet(s)` and per-stage
`ms spent`, each video range's `upstream 206 in Nms`, `back on the phone 5000ms: rendered=…` after a cast, and `video frames in the last 30s` while
a video plays locally.


## Reaching the TV, and knowing you are casting (2026-10-22)

- **Which address the TV is given.** The phone advertises its Wi-Fi (else Ethernet) address, never a VPN's. A VPN
  network on Android carries the Wi-Fi transport too, and report 20261022T115247 (0.1.662, "casting stuck???") shows the
  TV handed `10.13.13.2`, the phone's WireGuard address, which it can never reach: it fetched nothing and the cast sat
  still. `CastAddress.choose` (pure, `CastAddressTest`) decides; every candidate network is logged.
- **When the TV fetches nothing.** If the TV has asked the phone for nothing 12 s after a hand-over (`CastReach`), the
  casting strip says so (`CastProblem.TV_NOT_FETCHING`), and with no usable address at all it says that instead
  (`NO_ADDRESS`). The first request of each cast is logged with how long it took to arrive.
- **Casting is visible everywhere.** While a cast session is on, the Cast button sits beside 🔍 in every screen's
  header (`CastingAction` in `TitleAndActions`), so stopping a cast never needs the player open.

## The best picture, and stepping down (2026-11-06, [ADR 122](../adr/0122-a-cast-sends-the-best-rung-and-steps-down-itself.md))

Superseding the 2026-10-22 ladder: the LG picks one rung when it starts and never changes, so Totum sends only the
best the target can show (per-codec limits in `CastScreen`; a PC screen reports its own through the browser's media
capabilities, so Edge gets AV1 and 4K). After two stalls in 90 s Totum re-sends the item one height lower, at the same
place, and the card says what is sent now, what was tried before and why it was dropped (ADR 303). Logs: `the TV gets … only [… ceiling=…]`, `the TV stalled at …ms after playing`, `stepping
down from … to …p`, `sending …p instead of …`.

**On a slow link (2026-12-28, [ADR 314](../adr/0314-the-picture-follows-what-the-link-carries.md)):** the step down goes to the
tallest picture that the relay's measured speed carries, so it restarts once and not height by height. The PC screen page is
different: see below.

## The TV's volume (2026-11-06)

While casting, the phone's volume controls drive the TV. The strip shows "🔊 Volume 35% on <TV name>" (or "🔇 … is
muted") with a slider, the fullscreen volume swipe changes the TV and its readout says "📺 TV volume", and the hardware
keys reach the TV through the Media3 session's remote volume provider (no app code: the session's player is the cast
player, which reports a remote device). `CastVolume` is the state (`PlaybackState.castVolume`, 0 to 20 from the Cast
SDK), `PlaybackController.setCastVolume(fraction)` the one setter. Logs: `[cast] dewidebug TV volume asked at …: a -> b of
20`, `[gesture] begin VOLUME on the TV at …`. Not yet seen on a device.

A home copy (`…/fetch/files?id=…`) is probed for a picture instead of dropped when its address names no file type; the
session line says `picture because …` for every item.

## The player stays on the phone (2026-10-22)

After a replay on the TV, Media3 could lose the playing item's name and the phone hid its player while the TV played
on (report 0.1.671). The phone now shows the item it sent last, so pause, seek and stop stay in reach. Listen-mode
casts and videos already at their best for the TV no longer replay. See ADR 68's amendment.


## It keeps your place and notices the end (2026-11-06)

Reports 20261101T174143 (finished on the TV, the app said 70%) and 20261101T205710 (TV off, the phone showed another
show). While casting, your place is saved every five seconds and on pause or seek, an end on the TV marks the item
played and moves the queue on, and stopping the cast resumes the item the TV was on at its place. Where the receiver
names nothing, Totum uses the item it last sent. The next item is put in line on the TV only in the last 75 s.
Cast progress reports the source's length, not the cut audio's. A spurious end (unknown length, about 0 ms, within 3 s
of a start) is ignored.
Logs: `[playback] saving <id> at …ms … under the id Totum sent`, `not saving the place: …`, `end of <id> counted (…)`,
`end of <id> not counted again …`, `ignored an end of <id>: … (state=…)`, `[cast] <id> left the receiver at …`,
`<a> -> <b> on the TV at …ms of …ms: it ended|skipped`, `hand-over now <id> at …ms (…)`,
`handed <id> over at …ms, the one kept while casting|the one Totum sent|the one the player has`, `[gapless] … getting
… in line (… cast=true)`.

## Resume rewind on a receiver that names nothing (2026-11-14)

Report 20261114T042830 (0.1.905, 11 Nov): tapping play after 30 s paused while casting to the LG crashed with
`IllegalArgumentException: MediaItemId must not be blank`. The receiver reports its item with no media id, and the
resume rewind (`ResumeRewindListener`) read that blank straight off the player while every other path already used the
stand-in. Now the rewind resolves the id through `namedId` (the item Totum last sent), skips with a line when nothing
names the item, and `ResumeRewind` and `carryOnIfWatchedElsewhere` refuse a blank id outright.
The 12 s step-down ([ADR 164](../adr/0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md)) had the same
gap: it read the blank id off the cast player, so on the LG a freeze was judged under `""`, found no ladder and never
stepped down. `CastStepDownWatch` now names the item through `namedItemId` (the receiver's id, else the item Totum sent,
which the service holds as the hand-over), and re-sends that item when the receiver's own copy has no id. `SilentTailWatch`
resolves its id the same way (it watches the phone's own player, which always names its items).
Logs: `dewidebug resume rewind skipped: nothing names the item [...]`, `dewidebug resume rewind skipped: the player has
an item but nothing names it [...]`, `dewidebug not asking where else it was watched: no item id [...]`.
`dewidebug step-down watch: the receiver names nothing; using <id>, the item Totum sent`, `dewidebug step-down watch: the TV is
buffering and nothing names the item, ...`, `dewidebug silent tail not watched: nothing names the item`.

A load is not a stall (2026-12-08, [ADR 225](../adr/0225-wave-e-robustness-the-newest-reply-wins-state-files-are-replaced-whole-and-a-start-cannot-take-a-deck-down.md)
section 10): after any (re)load the Pi's picture judge says STARTING, and judges nothing, until the position moves off the
place it was loaded from or 45 s pass; a slow sound-change reload on the LG was once stepped down to 720p after 10 s.

## Starting a cast through the Pi: warm, overlapped and carrying your place (2026-11-27, [ADR 189](../adr/0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md))

Report 20261120T211551 and the Pi's logs of 20 to 26 November: a cast to the LG took 14 to 38 s, `solve_n` 3.8 to 21 s of it.

- **Warm engine.** The Pi's `ProcessYtDlpEngine` talks to two long-lived Python workers running the phone's bridge
  (`totum_ytdlp.py serve`), warmed at start with the current player build (`PlayerWarmer`, `warm` log lines). One
  `YtDlpEngineContract` pins the policy for the Pi's engine and the phone's.
- **The look-up runs beside the TV connection** (`TargetDeck.beginLookUpBesideTheLink`). The per-start line now reads
  `accepted=…ms-before-the-link link=… sinkWait=… resolve=… resolveWaitedAfterLink=… play=… total=… (resolve overlapped the link by …ms)`.
- **The phone hands over its resolve** with `PLAY` (`TargetQueueRequest.handed`, `ResolveHandOver`), on an unmetered network
  only; the Pi keeps it only if one stream address answers 2xx there (`handover` log lines), else resolves for itself.
- **Your place is carried.** The phone sends the place it would have resumed at; the Pi treats no `startAtMs` as "resume as usual"
  (the account's place from the player answer) and an explicit 0 as "from the start". The Pi's `from=` log line says which.
- **Straight to the TV, and ready ahead** (24 Dec 2026). The helper connects to the known host and only searches the network
  when that fails, and the stream's sound probe and picture index start when the cast opens, not when the TV asks.
- **The phone's report says where the time went** (24 Dec 2026): `targets: dewidebug <id>: the Pi's last start: <item> playing
  …ms after the Pi was asked: queue=… link=… (sinkWait=…) resolve=… (waited after the link=…) load=… firstPlace=…`, once per
  start, for a TV and a speaker. No such line means the Pi is older than this.
- Not yet seen on the real Pi: nothing here applies until the Pi runs this version.

## A generic Chromecast, and a TV that goes quiet (2026-11-20, [ADR 179](../adr/0179-a-silent-cast-moves-to-the-next-codec-and-an-unmeasured-tv-gets-h264-first.md))

Reports of 14 to 17 November (v0.1.927): two TVs (model string "Chromecast", not the Ultra) fetched the
manifest and the VP9 video's init and index and then nothing; audio-only casts worked.

- **H.264 first for a model `CastScreen.of` does not recognise** (`CastScreen.order`; the LG, the Ultra and a PC screen keep VP9
  or AV1 first). The phone's own ladder while casting follows the same order.
- **The cast ladder holds both codecs** (`VideoQuality.alternates`): without it the codec step had no other rung to move to.
- **Start watchdog.** The TV has fetched the picture and asked for no sound in 8 s (`TvStartWatch`): the item is re-sent at its
  place with the next codec (`CastStreamServer.stepDownCodec`, `CastStepDownWatch.tvDidNotStart`), at most twice, never when
  no other codec is offered. The strip says "📺 <TV> didn't start VP9, trying H.264". The refusal is held for the cast, and
  saved per model (`CodecRefusals`, `PrefsRefusalStore`) only when the TV then asks for sound from the other codec's session.
  Not armed for the Pi's targets.
- **Logs:** `dewidebug the receiver says playing|buffering|loading|idle because of an ERROR [item= loading= position=]`,
  `the receiver reported an error: type= detailedErrorCode= reason=` (the load's own result is not exposed by Media3, so it is
  read from these), `video request begun #n range= (k in flight)`, `video relay: N request(s) still in flight, the oldest for
  Xms` every 10 s while one is open, `the TV fetched the picture Nms ago and has asked for no sound since`, `… did not start
  <label>; trying <label> instead (set aside so far: …)`, `codec refusals saved: …`.
- **A route selected and no session callback in 5 s** (a Play Services Dynamite failure, report 20261114T200559): logged with the
  cast state and the Play Services version, and the snackbar "⚠️ Cast didn't start on <TV>" offers Retry (selects the route
  again). A Cast framework that will not start in the service, the app or the Cast button now logs why.

## Kid TV (2026-11-07)

A Library tile casts a chosen pinned playlist to a chosen TV by name in kid mode with one tap; see
[kid-tv-button](kid-tv-button.md) and [ADR 148](../adr/0148-kid-tv-is-kid-mode-on-the-tv-and-a-pinned-playlist.md).

## On the PC screen (2026-10-23)

🖥️ beside Cast plays on a PC instead of a TV: open the Pi bookmark `https://crashlog.333133333.xyz/screen` in Edge,
click once to allow sound, and the 🖥️ button appears on the phone (only while a screen page is open). The PC gets the same
stream as a TV, so skip-silence, boost, SponsorBlock and the queue behave as they do when casting; the phone is the
remote, and "📱 Back to this phone" takes it back. See [ADR 81](../adr/0081-the-pc-screen-is-a-page-the-phone-serves.md).

**On the home tunnel (2026-12-08, [ADR 221](../adr/0221-the-pc-screen-page-is-served-under-the-relays-session-path.md)):** when the phone is
reached through the home server's relay, it announces `https://<home server>/cast/c/<16 hex>/screen#key=…` (the one path the Pi's guard passes
without a token; the earlier `/cast/screen` answered `401` in a PC browser, finding 307). The 16 hex is derived from the screen key, so the
bookmark survives a restart. On the home Wi-Fi without a covering VPN route the announce is the phone's own LAN address. Logs:
`address choice for port …: <base> because <reason>`, `PC screen page announced …  [base=… via …]`, and `reached the screen through the home
server's relay session path`.

**Two phones (2026-11-06, [ADR 93](../adr/0093-the-private-area-opens-the-pc-screen-and-watch-here-takes-over.md)):** the Pi keeps one
entry per phone (install id, model, last heard, playing and title). `/screen` goes straight to the only fresh phone or
the only one playing; otherwise a chooser lists them, and the page's "🔀 Switch phone" link opens it.

**From the private area (2026-10-29, [ADR 93](../adr/0093-the-private-area-opens-the-pc-screen-and-watch-here-takes-over.md)):**
private area → **📱 Dewi's Totum** → the page says what the phone is playing ("▶️ On your phone: …", or "📭 Nothing
playing") → **▶️ Watch here** moves it to the PC with sound, or plays the queue's current item when nothing is loaded.
A page that a tablet serves says "tablet" in all of these ([ADR 292](../adr/0292-the-copy-in-your-hand-comes-first-and-says-so.md)).
Nothing to tap on the phone. While the phone is charging on Wi-Fi it shows a quiet "🖥️ Ready for your PC" notice.
Logs: `[screen] Watch here pressed …`, `Watch here on screen …: moving what the phone has …` or `… the queue is asked …`,
`[queue] the PC screen's Watch here …: played=…`, `PC screen ready/not ready (charging=… wifi=…)`.

**The queue and play controls on the page (2026-12-22, [ADR 254](../adr/0254-the-pc-screen-page-shows-the-phones-queue-and-has-play-controls-the-phone-still-decides.md)):**
a 📜 Queue panel beside the video lists the phone's queue a page at a time (40 rows, ⬆️ Earlier and ⬇️ Later for more,
🎯 Now back to the current row, ✖️ to hide it; under the page below 760 px wide), with the current row marked ▶️, each
row's shielded title, its picture and length chip by the Queue tab's own rules (a learned length, the show's picture for
an episode with none, a shielded picture blurred, no length while live: `ui/common/RowLooks.kt` and `withArtworkFrom`,
shared with the tab),
the Queue tab's facts and ✅ Played or ⏯️ Part played. Tapping a row plays it as a tap on that row in the Queue tab does
(`PlaybackQueue.jumpTo`, by the row's item, checked again when the jump runs), wherever things play. The bar under the
video has ⏮️ ⏪ ⏯️ ⏩ ⏭️; when the video is not on this screen the bar stays shown and follows what the phone plays, and
its seek bar seeks that; with nothing loaded on the phone the bar still shows while the queue has rows, and ▶️ starts the
queue's current item (`playCurrentOrNext`, as a TV connecting with nothing loaded does). The bar then says "⏳ Starting…"
until it plays, for at most 30 s, and a second ▶️ is ignored while the item is still loading, for at most 25 s. The phone still decides
everything: the page sends commands (`/screen/do`) and reads rows (`/screen/queue`), and reads them again only when the
queue's version in the once-a-second state reply changes (a queue change, a played mark, a title made safe, a length or show's picture
learned, a stream going live or ending), keeping
the rows it holds (at most 300: ⬇️ Later then lets go of the earliest and ⬆️ Earlier of the latest) and the item the
person scrolled to; it jumps to the current row only on its first hello, on 🎯 Now and when another item starts playing
while the current row was in view. While a video plays on the page, the 📜 Queue button of a hidden panel shows and fades
with the bar; on a small screen the waiting panel scrolls clear of the bar and the status line. The Pi's
own page shows neither the panel nor the keys (it has no queue yet). Removing, reordering and Play next from the page are
[a todo](../todos/screen-page-queue-editing.md). Logs: `[screen] dewidebug <command>, asked by the PC screen page "…"
(…) from …: handed to the phone` or `: refused, …`, `dewidebug <command> from the PC screen page (…) on the <player>
[before: …]`, `dewidebug the PC screen page asks to play queue row #… (…), still at #… / moved to #…`, `[queue]
dewidebug jump to row #… (…): it moved to #… before the jump / it left the queue …`, `dewidebug play from the PC screen
page (…) with nothing loaded on the phone: the queue is asked to start its current item`, `… with nothing loaded, again:
the start asked … ms ago is still in flight …, so this one is ignored / starts the queue again`, `dewidebug queue
rows for "…" (…): asked from=… count=…; sent #…..#… of … (current=…, version=…)`, and the first use
`SCREEN_PAGE_COMMAND`. Checked end to end only against a stand-in phone in a headless Chromium, by CI on every change
(`tools/cast-bench/screen/queue-screen.sh`, the job "PC screen page (browser)"); not yet with a real phone.

**On a slow link (2026-12-28, [ADR 314](../adr/0314-the-picture-follows-what-the-link-carries.md)):** the page keeps up to a minute
of picture and sound ahead (50 MB at most, 20 s at least), tells the phone when it waits, how much it has and how fast the link
is, and has up to five lower pictures in its manifest. The phone tells it to go down after stalls, or before one when the link
does not carry the picture and the buffer runs dry, and up again after a calm minute. Nothing starts again for that. The page
adds up small pieces to measure the link, so 144p finds out too that it is better. A new boost makes it fetch
sound and picture again, all but the next 8 s (20 s while the picture is lowered), and the phone gives it none of the sound it made before (ADR 351). It says "⏳ Waiting for more of it to arrive: the link gives … Mbit/s now", and "🐢 The link is slow, so the picture is …p" for as
long as it is lowered. When it stands still with film in hand (a PC that slept, for example) it says 😴 and starts itself again
at the same place. Logs: `[screen] screen … flow: …` every 30 s, `… the picture goes down/up from … to … because …`, `… plays
again after waiting …ms`, `… has media in hand but stands still`. Checked in CI by `tools/cast-bench/screen/slow-link-check.py`;
not yet seen over the real relay.

## When a device goes away by itself (2026-12-29)

The item waits on the phone, paused, at the last place that was really heard, and Totum says "⏸️ Paused here. Disconnected: …"
([ADR 336](../adr/0336-a-device-that-goes-away-by-itself-leaves-the-item-paused-on-the-phone.md)). An item that was over there does
not wait: nothing is said, and no place is saved. That is so for a page that is closed
or silent, a laptop that sleeps, a TV or a Totum TV that is switched off, and a cast that is ended on the TV. Choosing the phone in Totum still plays on.
A page that is only fetched again plays on, if it is back within 6 s; a silent page is given up after 30 s. Coming back, it offers
"▶️ Watch here". "⏏️ Disconnect" on the page's bar does the same at once. Logs: `[cast] dewidebug … went away by itself: …; … waits here, paused, at …ms` and `[playback] saving … at …ms: … went away
by itself`. Not yet seen with a real Chromecast.

An item that is over on a nearby device and is asked for again (play, a jump, ⏮) is sent anew, from the place that was asked for, so the phone
follows it again: its place, a pause on the device, its next end. While it is paused, a jump only sets the place, and Play sends it. Logs: `nearby: a jump to …ms sends the item anew`. A device that goes on
fetching and is not heard for 20 s is written down: `nearby: the device fetched … bytes more and nothing was heard from it`.

## On the home VPN (2026-10-31)

On `wg-home` the TV fetches through the home server instead of from the phone directly
(`https://<home server>/cast/c/<session>/…` → the Pi → the tunnel → the phone), at home or at anyone's house;
Totum does it by itself. Limited by the home upload speed. The 🔒 strip below is for any other VPN. ADR 68,
dot-files ADR 7.

## Even frame timing (2026-10-31)

The TV is given each frame at the film's own rate (1001 ticks of 24000 for 23.976 fps), not the source's
millisecond-rounded gaps (41/42 ms), which judder at 60 Hz. ADR 68.

## Torrents after a seek, and sound the phone can't decode (2026-10-31)

A streaming torrent that stalls after a seek no longer goes silent for the rest of the film: an early end is believed
only when it repeats at the same place for half a minute. A film whose sound the phone cannot decode (AC3 or DTS on
a phone without that decoder) now says so on the strip (🔇 pick another copy, one with AAC or MP3 sound) instead of
loading for ever. ADR 68.

## A VPN in the way (2026-10-23)

If a VPN on the phone carries your home network, the TV cannot reach the phone. The cast card now says so straight
away (🔒) instead of waiting for the TV to give up; turn the VPN off, or exclude Totum in the VPN app. ADR 68.
If the phone will not open its VPN settings from the card, the app says so in a short message and logs it.

## Surround sound and downloads (2026-10-24)

A 5.1 film ("The Brass Kettle", a made-up name, AAC 5.1) and a downloaded copy of another one both failed to cast: the first because
the TV's stereo stream was fed six channels, the second because the cast audio path could not open a local file.
Both fixed in ADR 68's consequences; the sound is mixed to stereo for the TV.

## A downloaded film starts at once, and the strip says what casting is doing (2026-10-31)

Report 20261031T070822-6de9304d (v0.1.778): casting the downloaded "Brass Kettle" (2.4 GB HEVC MKV, 5.1) waited 31 s before
the TV got its manifest, and Dewi asked for *"a pop-up saying what it's doing, if it's repackaging"*. A downloaded file
was repackaged whole by ffmpeg (MKV to MP4, the picture untouched) before anything was served, after a WebM attempt
HEVC can never pass, while a torrent stream of the same film was already cut on demand by `MkvVideo`. Now both go
through one `VideoProbe` with a byte reader (HTTP or the file), so a downloaded MKV or MP4 is cut for the TV as it asks;
ffmpeg remains only for a file that cannot be cut (no Cues, laced or compressed tracks), MP4 first. On the laptop
stand-in a 150 MB 1080p HEVC MKV went from 882 ms to 104 ms for the manifest (read in 11 ms), which no longer grows
with the file, and no copy is written.

The cast strip said the stage it was at. Since 2026-12-26 the card "What is happening" does, with the percentage of the ffmpeg fallback
(from ffmpeg's `-progress` file): see below.

Judder: on the stand-in the stream's frames step 42/41 ms (millisecond MKV timestamps, under 1 ms off 41.7 ms, the
same before and after), so the stream is even; the stand-in itself dropped frames even for a light 720p AVC control on
a loaded laptop, so it cannot judge judder. The TV's 24 fps on 60 Hz cadence remains the suspect. A downloaded file's
video requests are now logged (sampled), so the next report shows whether the picture arrived late.

## The film's own subtitles on the TV (2026-10-31; single-pass & Pi pre-extraction 2026-11-29)

Report 20261031T100318-068abf73: the English subtitles of the same film worked on the phone and not on the TV ("on the TV: none
of 0 offered"). They are a track inside the MKV, which the phone's player reads, while the cast server only offered
sidecar subtitle files. `EmbeddedSubtitles` lists a downloaded file's subtitle tracks with the bundled ffprobe, copies
each SRT and WebVTT track out with ffmpeg (stream copy: the phone's bundled build has no decoders or encoders) and
converts SRT to WebVTT in Kotlin, kept under `files/embedded-subs/` (and `~/.totum/cast/embedded-subs/` on the Pi);
image and ASS tracks are named in the log as not converted. A cast of a downloaded file offers them;
`EmbeddedSubtitleWarmer` on the phone and `HomeFiling` on the Pi prepare downloaded torrent/video files in the
background so a cast does not wait. A file not prepared yet starts it at the cast (logged "saving them now in one pass
for the next cast"). Checked on the stand-in: a test MKV with an English SRT track showed its cue.

Report 20261129T015018-eb628f80: casting a 55-track MKV (`A Kettle in the Rain`, a made-up name) on the LG TV from the Pi gave 0
caption tracks because `EmbeddedSubtitles.prepareNow` ran a separate `ffmpeg` process per track — reading the multi-GB
MKV off the USB disk 55 times (`2,130,377ms`, 35.5 minutes) — and the Pi had not pre-extracted it after filing.
`EmbeddedSubtitles` now extracts all supported text tracks (`subrip` and `webvtt`) in **one single-pass `ffmpeg` call**
(`-vn -an -i <source>` with `-map 0:<idx> -c copy -f srt|webvtt <out>` per track), falls back to per-track extraction
only if single-pass fails (so one corrupt track does not lose the rest), does not mark `done` if `ffprobe` or every
extractable track fails, sorts kept tracks by numeric stream index (so `2-eng.vtt` stays ahead of `10-eng.vtt`), and
logs `dewidebug` mode, probe/extract timings, byte size and track counts. On the Pi, `HomeFiling` shares `PiStreams`'s
`MediaTools` and pre-extracts embedded subtitles sequentially on `Dispatchers.IO` right after filing (and on startup
for already-filed downloads), so the first cast carries captions immediately. Tests: `MediaToolsTest`,
`EmbeddedSubtitlesTest` (including a real-`ffmpeg` multi-track test), `HomeFilingTest`.

- **The Pi casts with this same code** ([ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)): `CastStreamServer` in `:core:cast` decides and serves (rung choice, manifest, relayed video, processed-audio segments, captions, live, the sound-only fallback); the phone supplies MediaCodec (`MediaCodecAudioEngine`) and Media3, the Pi supplies ffmpeg (`FfmpegAudioEngine`). `CastStreams` in `:core:playback` is only the adapter from a `MediaItem`.

## Fixes from the diagnostics of 7 to 11 November (2026-11-13, [ADR 164](../adr/0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md))

- **Back 10 s, forward 30 s** on the TV and the PC screen too, as on the phone.
- **Stepping down** counts one starvation once, and a picture frozen for 12 s steps down by itself (also after a seek).
  The "📉 … kept stalling, so it is now sent at 720p" note belongs to its item: the deck (`TargetDeck.state()`) stops showing it
  once the item ends, is removed or the TV is switched off, and likewise any problem that names an item no longer in the queue
  (a failed item still queued keeps its problem); a target problem (not connected, unreachable) stays. The log says
  `dewidebug <target>: not showing the … problem/note …` once per change (ADR 204, amended 2026-12-08).
- **The relay reads ahead:** the next range is fetched while the TV plays the current one; on the phone the source is the
  playback cache. Log lines: `<id> video request #N range=… from=upstream|memory: first byte in …ms, …KB sent in …ms (… Mbit/s while
  transferring), aborted=no|yes[, SLOW]`, then `video relay, last 30s: …` summaries, `read-ahead of a-b …` notes.
- **A file whose track list is at its end** says so (toast on the phone, the cast strip on a TV) instead of staying silent.
  Log lines: `… still has no tracks the player can use …: 0 track(s): none; …`, `audio <label>: no audio track to cast: …`.
- **SubRip subtitle files** (a torrent's `.srt`) reach the TV. A streamed torrent file's own embedded tracks do not
  (`a streamed file's own subtitle tracks cannot be pulled out …`); a downloaded file's still do, and a Jellyfin item's now do
  (see the last section).
- **PC screen:** a seek bar with the time; back, forward, next and previous work from the phone; stale reports are counted
  (`stale reports in the last 30s: …`, `… sending load N to the page again`).
- **Failures say why:** `❌ <TV> couldn't play “<title>”: <reason>` after three failed manifests or sound segments in a
  minute (logs: `… failed (n of 3 before the user is told)`, `telling the user`). While casting, the phone no longer
  logs "the tail is not coming" for the TV's buffer.
- **Needs a real TV:** the read-ahead on a throttled link, the 12 s step-down, the SubRip captions on the LG, and the seek
  bar in Edge against a real phone.

## A relay that never waits on a locked cache span (2026-11-27, [ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md) amended)

Reports 20261123T123853, 124440 and 171635 (0.1.944): a phone-direct cast hung for 28 to 90 s on a deep range at the resume position and the TV
gave up (`receiver error 321`). The relay read upstream through the playback cache's blocking data source (added with the tee on 20 November), which waits
without a timeout on a span another reader holds. The relay now has a data source of its own that reads around a locked span, and a 6 s
budget on the open as a second line of defence. Each open logs its wait, split into the cache's and upstream's first byte, and
anything over 3 s is a warning (`dewidebug relay open #N …`). Who holds a locked span cannot be known (the cache does not say). Tests:
`ARelayReadWaitsForNoLockedSpanTest` (instrumented), `BudgetedOpenTest`. Not seen on a real TV: whether the resume-position cast now starts.

## A crossover with nothing casting is quiet (2026-11-27, [ADR 164](../adr/0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md) amended)

`RemoteEndWatch` no longer logs "Totum never saw X play there" for a phone gapless crossover while nothing casts.

## At a friend's house: home items come from the home server (2026-11-27, [ADR 182](../adr/0182-a-friends-chromecast-fetches-home-items-from-the-home-server-by-a-session-link.md))

Cast to a friend's Chromecast from the Cast button, as anywhere: the phone finds it on the friend's Wi-Fi and drives it. What changes is
**where the stream comes from** for an item only home can serve (a Jellyfin film, a torrent at home, a 🏠 home copy), when the phone is
**not on the home network**: the home server builds the stream with the same brain it uses for its own TVs and the Chromecast fetches
it from `https://totum.<home>/cast-out/<link>/manifest.mpd` over the internet, so the phone relays nothing.

- **The link** is a random 256-bit secret the home server minted for that one cast, valid six hours, ended when the cast ends (the Cast
  session closing, or the same item being cast again). It reaches that session's files and nothing else, and it is the one exception
  to "no link carries a token" ([ADR 90](../adr/0090-a-token-per-device-and-none-in-links.md)); the device token still gates the minting.
- **Which route** is decided per item and logged with its reason (`cast-out` lines): a YouTube stream, a podcast, a file on the phone, or
  anything that does not come from the home server stays phone-direct; on the home network (the Pi answers on its own LAN address) the
  phone serves it as before; signed out, an unknown home network, a home server that refuses or does not answer within 7 s: phone-direct,
  with the reason. There is no setting.
- **Left off on this route:** skip silence (the phone could not map the TV's clock back), live streams. The boost applies.
- **Setup** is on the Pi, by hand: the nginx patch and `TOTUM_CAST_PUBLIC_BASE`, in `tools/handoff/cast-out/README.md`. Until then the home
  server answers "not set up" and every cast is phone-direct, as before.
- **Logs to read in a report:** `[cast-out]` lines on the phone say which route and why, the session (six characters), the model and the
  expiry; on the Pi they say what each session was asked for, how many bytes it served, why it ended, and every refusal (the first few,
  then every fiftieth).

### How Dewi tests it away from home

The home Wi-Fi plus mobile data is not enough: a Chromecast has to be on the network the phone is on, and a phone on mobile data cannot see
one. The simplest stand-in is a second phone's hotspot:

1. Make the hotspot on a second phone (mobile data on). Put a Chromecast on it (set it up from the Google Home app on the hotspot) and join
   Dewi's phone to the same hotspot. That network has no route to `192.168.0.x`, which is what "away" means here.
2. On Dewi's phone open Totum and play a Jellyfin film or a 🏠 home copy; tap Cast and pick the Chromecast.
3. In Totum's diagnostics (or `adb logcat -s dewidebug | grep cast-out`) look for: `home network: asked 192.168.0.x:8771/lan-check ... so the
   phone is NOT on the home network`, then `the friend's Chromecast fetches it from the home server (session xxxxxx…)`. The Chromecast
   should start within a few seconds; seek with the Totum bar.
4. Stop casting and check the Pi's log: `session xxxxxx ended: the phone ended the cast; N request(s), … KB served`. The link itself is
   never shown whole, so ending is proved by that line; `tools/cast-bench/standin/public-standin.sh` does the mint, the play and the end
   with the 404 check, against a local `totum serve`.
5. For the opposite check, join the home Wi-Fi: the same film should log `the phone is on the home network, where it serves home items as
   before` and cast phone-direct.

Not seen on a real Chromecast or the real Pi. Seen: the real `totum serve`, a real nginx from the patch, and Shaka in Edge
(`tools/cast-bench/standin/public-standin.sh`).

### A PC screen at a friend's house (2026-11-28, [ADR 182](../adr/0182-a-friends-chromecast-fetches-home-items-from-the-home-server-by-a-session-link.md) amended)

The PC screen (🖥️, or **▶️ Watch here** on the page) takes the same route as the friend's Chromecast: when the phone is not on the home network and the
item is home-only (a Jellyfin film, a torrent at home, a 🏠 home copy), the page plays it from the home server's public link and the phone relays
nothing. The decision is the same code (`PublicCastRoute.routedStream`), with the same reasons and the same phone-direct fallback; the `load` the phone
sends the page then carries `"direct":true`, so the page hands Shaka the link as given instead of rewriting it onto the phone's address. The page is still
served by the phone and found through the Pi bookmark, so the PC must be on the same network as the phone; only the media comes from the Pi.

- **Same limits as the Chromecast:** skip silence off, YouTube and live stay phone-direct, the home network keeps the phone's own address, no setting.
  No model is sent for a PC, so the Pi builds a VP9/H.264 stream, H.264 first, which every browser plays.
- **Logs:** `[cast-out] … the PC's browser fetches it from the home server (session xxxxxx…, model unknown, …)` or `… the phone serves it to the PC's
  browser, because …`; `[screen] <id>: load N sent to the screen from the home server's public link` (or `from this phone`).
- **How Dewi tests it:** the hotspot setup above, with a PC on the same hotspot as the phone. On the PC open the Pi bookmark
  (`https://crashlog.333133333.xyz/screen`), which goes to the phone's page on the hotspot; click ▶️ Watch here with a Jellyfin film or 🏠 home copy
  loaded on the phone. In the phone's diagnostics look for `home network: … NOT on the home network`, then `the PC's browser fetches it from the home
  server`, then `load 1 sent to the screen from the home server's public link`. The page's status line says `▶️ <title>`; the Pi's log shows the
  session's `GET manifest.mpd`, segment lines, and `ended: the phone ended the cast` after 📱 Back to this phone.
- Seen: the real page against the real gate, a stand-in for the phone's page server and headless Edge (`tools/cast-bench/screen/public-screen.sh`; with
  `MODE=phone` it shows the old rewrite failing with Shaka error 1001). Not seen on a real phone or PC, or over the real internet.

## Captions from a cast the Pi makes (2026-11-27, [ADR 191](../adr/0191-casts-from-the-pi-carry-captions-and-a-speakers-bluetooth-link-is-measured.md))

The Pi's cast of a YouTube item carries the same resolved caption tracks as a phone-direct cast (`TvSubtitles`, `CaptionPick`), under the
deck's own caption choice (on in English until switched off). The remote card shows a Captions tile only while the receiver lists tracks. Not seen on
the LG: whether the receiver reports the manifest's text tracks to the helper.

## Waking the LG from deep standby, and what a target says when it cannot be reached (2026-11-28, [ADR 177](../adr/0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md) amended)

Run on the real LG and the Fire Stick on 28 November: wake-on-LAN did not wake the LG from deep standby, and the Fire Stick's
sleep-then-wake did (the stick tells the TV over HDMI-CEC). A paired LG is now on only while webOS says `Active`, so its
dot no longer flaps with the cast port; a TV with a stick shown on it is nudged over CEC through that stick when wake-on-LAN
got no answer; a volume set on a target with no link is refused in words, not logged as set; and a Kodi that refuses its
sign-in says so. The Pi's logs carry what webOS and the cast port answered at every change and each step of a wake. Fixed
against the fakes; not yet run on the real TV.

## A video YouTube offers only as HLS (2026-11-28, [ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) amended)

When YouTube offers a video only as `manifest.googlevideo.com/…/hls_playlist/…` (muxed MPEG-TS, no stream with its own audio), the
cast is no longer handed that address: it failed on the LG at 03:43 on 28 November with `idle (ERROR) after 0ms`, because a
receiver cannot fetch googlevideo (no CORS). The one stream server now answers `…/c/<token>/relay.m3u8` with content type
`application/x-mpegURL`, reads YouTube's playlist on every request and rewrites each address in it to a name on itself, then streams
each part from YouTube with its `Range`. The phone's converter and the Pi's `ChromecastPlayer` share the same content-type rule
(`CastFormat.mimeOf`). Picture and sound are YouTube's own, so silence cutting and the boost do not apply and a sound-only request
still carries the picture. A third party's HLS and a googlevideo DASH manifest are unchanged. The Pi log reads `YouTube offers only an
HLS manifest … Totum serves it and relays every playlist, segment and key itself`, then one `HLS playlist … rewritten` line per
playlist read. Tests: `CastStreamServerHlsRelayTest`, `ChromecastHlsOnlyTest`. Fixed against a fake upstream only; not yet run on the real LG.

## Three real-device fixes of 28 November (2026-11-28, [ADR 164](../adr/0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md) and [ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) amended)

Pi `totum serve` v0.1.984 on the LG and Kodi, 28 November. All three are in `:core:cast` or the Pi's wiring of it, so the phone's cast gets what is shared.

- **An MKV with its Tracks beyond the first 64 KB** ("Kettle Band", a made-up name, from Jellyfin, 5.5 GB, played sound only). The MKV reader now follows the
  SeekHead and fetches `Tracks` (and `Info`) with a `Range` request when they are not in the head, for any source that answers ranges (Jellyfin
  through the Pi, TorrServer, a plain HTTP file). Still refused, with the reason, when there is no SeekHead to say where they are or the source
  will not give the range. Logs: `MKV SeekHead (segment data starts at …) names Info at …, Tracks at …, Cues at …; the head holds 0x…`,
  `MKV Tracks are not in the first 65536 bytes; the SeekHead names them at A, so bytes A-B (N bytes) were fetched by range in Mms`, and on
  refusal `the TV gets sound only — its video is in a format Totum cannot read for a TV (MKV Tracks are not in its first 65536 bytes and …)`.
  Closes the "track list at its end" gap for ranged sources (see the 7 to 11 November section: that toast/strip message now appears only for the
  two refusals above). Tests: `MkvTracksBeyondTheHeadTest`, `CastStreamServerMkvTracksTest`.
- **Captions on the relayed YouTube HLS** (one video had eight resolved tracks and the TV was offered none). The rewritten master playlist now
  carries them as an `EXT-X-MEDIA:TYPE=SUBTITLES` group, each track a one-segment WebVTT playlist served by the relay (`subtitles/N.m3u8`,
  `subtitles/N.vtt`); the phone's relayed cast takes the same path. Logs: `HLS master now carries N caption track(s) as an EXT-X-MEDIA
  TYPE=SUBTITLES group …`, `HLS subtitle playlist N …`, `subtitles <lang> for <id>: upstream 200`. On the real LG the Pi's log should then
  say `the receiver offers N caption track(s) […]` and `captions, asked for en: …`. Test: `HlsRelayCaptionsTest`.
- **A Jellyfin item's own subtitle tracks** (#188, partly). The Pi asks Jellyfin for the item's media streams, offers each text subtitle stream
  (a picture-based one such as PGS is named in the log and skipped) and the cast server serves it as `subtitles/N.vtt` after fetching Jellyfin's
  own WebVTT conversion (`Videos/{id}/{source}/Subtitles/{index}/Stream.vtt`, read by the Pi with its key, never given to the TV). **Torrents are
  left as they were:** a torrent's streamed MKV tracks cannot be pulled out without reading all of it, and its sidecar `.srt` files still reach the TV.
  Not done: the phone's own cast of a Jellyfin item, and the friend's-house route. Logs: `subtitles for <id>: N subtitle stream(s) in source …:
  [#2 en subrip text, #4 fr hdmv_pgs_subtitle picture, skipped]; offering K to the TV`, `<id>: K subtitle track(s) from Jellyfin for the TV [en, …]`.
  Tests: `JellyfinSubtitlesTest`, `TargetStreamsJellyfinSubtitlesTest`. **When there are none the player says why** (24 Dec 2026, ADR 191): "💬 No
  subtitles: this film only has picture ones, which LG TV can't show", or that the film has none, Jellyfin did not answer, or the TV is not offering
  what it was sent (`DeckCaptions`, `NoCaptions`). The phone logs `subtitles offered=… shown=… wanted=… why none=…`.
- **Kodi's empty request** (found 06:22 on Kodi 21.3, no inputstream.adaptive): the relay's 404 for a name it never listed (the bare session
  address) counted towards the "3 failures" notice. It no longer does, and is logged once with the exact request path
  (`HLS relay was asked for "<path>" …`). Test: `HlsRelayUnlistedNameTest`.

Not seen on a real TV: all four (fixed against fakes, a hand-made MKV and a fake Jellyfin).

## A skip on a film the Pi casts is served from a kept copy of its sound (2026-12-04, [ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) amended)

Finding 294 (Pi 0.1.1038, a downloaded film on the LG): a 30 s skip took seconds, each audio segment about 1.5 s after the seek. A Pi 4
encodes AAC at 3 to 5 times real time, so a run started by a jump could not get ahead of a TV that wants about three segments, and the
old run was throttled to four segments ahead so every jump paid that again. Now the Pi keeps the film's processed sound on its disk:

- The first segment the TV asks for starts one run that goes to the end of the source without waiting for the TV; when it ends it fills
  whatever is missing behind. A skip to a kept segment, forward or back, is served from the keep with no new run (1 to 2 ms on the laptop,
  against 271 ms for a fresh run's first segment there and about 1.5 s per segment on the Pi).
- Only a sound that is not silence-cut is kept (a cut changes the timeline). The phone's own cast is unchanged: its engine has no keep.
- The keep is `SegmentCache` on the Pi: `<TOTUM_DATA>/audio-cache`, or `TOTUM_AUDIO_CACHE_DIR` (put it on the media disk to spare the SD
  card), a 1 GiB cap over every session (`TOTUM_AUDIO_CACHE_MB`, `0` = off), and no write that would leave under 2 GiB free
  (`TOTUM_AUDIO_CACHE_FREE_MB`). When it is full the run drops back to the old short, throttled window. A session's folder goes when
  the session ends; a start-up sweep removes what a crash left. A 2 hour film is about 175 MB.
- The Pi's ffmpeg for a cast runs at `nice -n 5` (`TOTUM_FFMPEG_NICE`, `off`).

Logs to look for in a report (`[cast]`, `dewidebug`): `audio <id>/<token> seek served in <ms>ms (audio from cache|fresh run): asked
segment <n>, <ms>ms into the track, after segment <m> [kept=… producingFrom=… produced=… keep=on|full|none]` for every skip;
`the whole track is kept, N segments in <ms>ms over R run(s)`; `making the first segment not yet kept, <n>`; `the keep refused segment
<n>`; `audio cache: opened|released|full|refusing`. A skip that says `fresh run` with `keep=on` is a jump past what the run had reached.

Not seen on the Pi or the LG after the change; before-numbers on the Pi are in the ADR. Tests: `ProcessedAudioKeepTest` (`:core:cast`),
`SegmentCacheTest` and `CastSeekFromCacheTest` (`:cli`, a real ffmpeg on a generated tone).

## Only the last device chosen takes over (2026-12-24, [ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) amended)

A DLNA or AirPlay device that answers after another was chosen, or after a disconnect, changes nothing and is let go. In a
report: `nearby connect to "<name>" given up before it finished: <why>`, then `nearby "<name>" answered too late`. Tests:
`ConnectAttemptsTest`, `NearbyDeviceControllerTest`.

**A Chromecast whose item goes straight to another device is let go** (29 Dec 2026, [ADR 302](../adr/0302-a-screen-gets-the-picture-and-a-speaker-the-sound.md)):
its session is ended and it stops, so choosing it again plays there. In a report: `the item went from the Chromecast to another device, so its
session is ended`. Not yet seen with a real Chromecast.

**An item chosen for a TV waits as long as the TV takes to connect** (26 Dec 2026). It waited 6 s, and a TV that wakes up can take
longer: it then connected and got nothing, without a word. Now the wait ends when the TV is there, when the attempt fails, or when
something newer is chosen: another item or device, "This phone", a home device, a play on the phone, a Chromecast from the system's
Cast button, or letting go. Only one item waits (`DeviceSends`), so a second film for the same slow TV replaces the first. Tapping the
TV again is still one try and keeps the item, also when it asks how to connect and the item waits for its
Chromecast. The wait is in the progress strip with Cancel. A TV that has not answered after 30 s is tried no longer (`ConnectAttempts`). Any failure is said once, in the TV's own words, with **Try again**, which sends the
same item; a home device chosen before stays chosen until the TV is connected (ADR 303). A
failure is a fact of its own (`nearbyMiss`), so a message left over from another TV ends no wait, and a TV that fails no longer hides
the one that still plays. In a report: `the start on <name> is given up, with <item>: <why>`, `nothing was started: <name> ended as …`,
`something newer was chosen meanwhile`. Where a device asks for a PIN, the item waits in the same place
meanwhile. Tests: `AnItemForASlowTvTest`, `ConnectAttemptsTest`. Not covered: a TV tapped without an item
still connects after a home device was chosen. Not tried on a real slow TV.

## What is happening (2026-12-26, [ADR 303](../adr/0303-one-card-says-what-is-happening-while-something-is-sent.md))

Over the player, for the phone's own casting and for a device of the Pi alike, one sentence says what goes on: "🔄 Converting the sound for
LG TV.", "📺 Picture and sound play, only the sound converted, on LG TV". A tap opens the card: the steps with their times, what is
sent and why, how much of it was fetched and how fast, what the device is and what it says it can play, what was tried before and why it was dropped, what does not work this way,
what to try, and **Copy these details**. It stays open until it is closed. In the mini player there is the sentence only.

When only the sound goes out although there is a picture, the card says why: mobile data, Listen, a device without a screen, a picture that
could not be loaded, or only the sound saved and no internet. The reason is the queue's own (`WhyOnlySound`). While a device waits at an item that
failed, the failure stays on the card, on a device of the Pi too.

What the system says about a file, with its path, goes to the log only. The card says "Totum could not read the file" or "The file is no
longer there" (`CastFailures.whyOf`; Claude's choice, 26 Dec 2026). A file that is gone is told at the first miss, because asking again does
not bring it back; anything else after three failures in a minute. On a DLNA, AirPlay or Kodi device an item whose file is gone is then given up
at once, and the queue's notice says "its file is no longer on this phone" (ADR 201, amended 28 Dec 2026).

A failure that is over goes from the card, and its step is again what it was. The code that decides fills it through `SendingRecorder`; `SendingWords` puts it into words. A device that says nothing gets "not known".
In the log: `dewidebug sending <item> to "<device>" over <way> …`, one line for each change. In a report: `cast.sending` and
`targets.<id>.sending`, the same line. While a device is being connected to, the progress strip says so, with Cancel.

Not looked at on a real TV yet.

## A TV that does not connect (2026-12-26, [ADR 294](../adr/0294-a-tv-that-does-not-connect-says-so-and-gets-nothing.md))

Totum says so at once, with the TV's name and **Try again**, whether the TV failed, said nothing, or is gone from the list. From the second
failure in a row it also gives Google's advice: unplug the TV, plug it in, wait two minutes. The one `Teller` tells it, as a failure
([ADR 291](../adr/0291-a-message-is-told-where-every-word-of-it-can-be-read.md)). An item chosen for a TV from
the nearby list plays only once the TV is connected; until then the strip says "Connecting to …", with Cancel. If it fails, the queue, what is
loaded and the chosen device stay as they were, and **Try again** sends the same item. A TV given up for another one that answers after all
takes nothing from the other. That also holds when it was picked again meanwhile with the
system's Cast button. A newer choice wins over
the item that waits, while the TV connects and while the loaded item moves over to it: another item for that TV, something played in the
ordinary way, or a home device or "This phone" chosen under **Play on…**. A TV that is gone by then gets nothing, and
nothing starts on the phone. Kid TV fails at once too, in its own words, and stays in kid mode on a TV whose session has another name than the
list, also after the app was restarted.

In a report: `the cast route … was selected … [the route says: …]`, `session START FAILED on …: code …, reason …`, then `no cast on …: FAILED
(…) …ms after it was chosen and …ms after the session began to start [failed in a row=…, the one before=…]`, and `connected after … failed
start(s)` when a later try works. Tests: `CastStartsTest`, `ChromecastSendsTest`, `KidTvOnATvWithTwoNamesTest`, `ATvThatDoesNotConnectIsSaidTest`. Not known: why the TV in
the reports refused (its number, 2278, has no public explanation). Not tried on a real TV.

## SponsorBlock on the TV and the speakers (2026-12-24)

The Pi skips SponsorBlock segments on every target, in the categories chosen on the phone, and the phone marks them on the seek bar
as it does its own ([ADR 259](../adr/0259-one-decider-skips-sponsorblock-segments-with-two-callers-the-phones-player-and-the-pis-deck.md)). An older Pi does not skip. A changed category reaches the Pi with the next queue
sent. Not skipped on a target: a show's own intro and outro, and anything live.

## Paused or resumed with the TV's own remote (2026-12-24)

The app follows a pause or a resume made on the device: a TV over Chromecast, AirPlay, DLNA or Kodi, a Jellyfin app, a browser page,
and a device the phone casts to by itself. For a browser page the pause is told at once since 26 Dec 2026; before, it waited
for the Pi's next look. Speakers cannot be paused except from Totum. See
[ADR 217](../adr/0217-a-seek-on-a-processed-speaker-restarts-it-from-the-new-place-and-a-tvs-natural-end-counts-when-the-deck-thought-it-paused.md)'s amendment of the same day.

## A film on a DLNA TV is called a video (2026-12-26)

Totum tells a DLNA TV whether it gets a film or a song, so a TV app with a video screen and a music screen opens the right one. In a
report: `DLNA load sent as <type> <class>`, where the class is `object.item.videoItem` with a picture. See
[ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md)'s amendment of the same day.

## What a TV refuses, and where it stops (2026-12-26)

For every DLNA and AirPlay device the phone casts to by itself:

- An item the device refuses waits at its place with the reason. Once something has played there, the queue goes on past one refusal and
  says `⏭️ <title> would not play on <TV>: <reason>`. A second in a row, or the first item of a connection, waits.
- An item stopped on the TV waits where it was: `⏹️ It stopped on <TV>. Press play to go on from there.`
- Letting go of a device, or losing it, keeps the place. An item that had finished there does not start on the phone.
- A TV that never tells its place is counted by the phone's own clock, from where it was asked to start. So the place shown and
  saved is right, and the queue goes on after it too.
- A DLNA device or a Kodi that plays from the beginning instead of the kept place is asked to jump again, three times in all. The kept
  place stays until it gets there, somebody jumps, or it has played for two minutes. After the third time:
  `⚠️ <TV> started this from the beginning, it did not go to 5:00`.
- An older AirPlay receiver that hangs up when an item is over has finished it, and the next one plays.
- A DLNA device that offers no volume says `it takes no volume from Totum, so use its own remote`.

In a report: `nearby <id> would not play at <n>ms (<reason>); the queue may go on|it waits here`, then `[advance] <id> would not play on
the device … -> the queue goes on|it waits here: <why>`; `nearby onEnded … short of its end, so it waits here`; `the look for a picture
took <n>ms`; `the start at <n>ms: AGAIN|THERE|MISSED (the renderer is … after <n> time(s))`; `the device plays at <n>ms and was to
start at <n>ms, so that place is kept`. Not seen on a real TV. Why:
[ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md)'s last amendment.

## Which stream is closed to make room (2026-12-26)

Totum keeps six prepared streams. The two a device asked for last are never closed for a new one, so changing the next item again and again
near the end does not cut off what is playing. Of the others the one not asked for the longest goes first. In a report: `closed to make
room, not asked for lately`. The home server's public links go by the same rule, eight of them. A link still ends after its six hours, and
when the phone ends the cast. Found by reading the code, not seen on a TV.

## Sound or picture on a device (2026-12-26, [ADR 302](../adr/0302-a-screen-gets-the-picture-and-a-speaker-the-sound.md))

A device with a screen gets the picture of whatever has one, music too, also when the phone is in Listen mode. A speaker gets the sound.

- On mobile data a TV gets the sound, unless Watch is the mode or the item is saved on the phone. The card says
  `📶 Sound only, to save mobile data, on <TV>`; **Show the picture** brings the picture for that one item.
- Listen or Watch pressed while on a TV holds until the TV is let go. The phone's saved mode stays as it is.
- Choosing a TV while a song plays as sound brings its picture at the same place, and back on the phone it is sound again. When the picture
  cannot be loaded the sound goes on: `🎧 <title> goes on as sound on <TV>: its picture could not be loaded` (no name when it is the phone).
- Watch pressed while a speaker plays: `📺 Watch mode on. <speaker> has no screen, so it plays the sound only`. The mode is kept for the phone.

In a report: `<id> as Sound(why=…)` or `Picture(why=…)` with `mode=`, `metered=`, `on=`, `listenThere=` and `overTheNetwork=`; `<id> goes
from … to … on <device>`; `it plays on <device> now; sound or picture changed=`; `Listen counts on <device> until it is let go`. Not seen on
a real TV.

## The original file (2026-12-26, [ADR 304](../adr/0304-a-tv-that-plays-files-is-given-the-original.md))

Kodi, a TV or another DLNA or AirPlay device with a screen is given the file itself when an item is one file: a film or a phone video with its picture, HEVC too,
a song, a podcast, and only the sound of a video that has a file of its own for it. The phone or the Pi passes on just the part that is
asked for. The device sees one address of ours, good for that item only.

- A speaker or a soundbar goes on getting the sound Totum works on, so Skip silences and the volume boost work there.
- A film in pieces inside (fMP4, as some recorders write it) goes as it is too, with an index or without one.
  Without an index a long one starts slowly on Kodi for Android: about 20 s for 10 minutes on GitHub's emulator, and more the longer the film
  is. If its pieces of sound and picture do not line up, both Kodis fall back 3 to 5 s at a kept place and at a jump.
- What comes apart (YouTube with its picture) and only the sound of a film go as before, and so does every Chromecast.
- A Totum TV is given the original when it says what it can play. An older one gets our pieces as before.
- What happens when the device refuses it, and which films are converted first, is in the next section.
- The volume boost and Skip silences do not change a file that is sent as it is. The card says so, for whichever of them is switched on.
- The boost button is not lit then. It says `🔇 Not on <TV>: it gets the original. On this phone: <the setting>`, also when it is switched on in
  the middle of a film. It can still be pressed: that changes the setting of this phone, or of the player of the Pi that is shown. In a report:
  `boost=… now; its sound goes as it is=…` and `the boost button is on … and says …`.
- In a report: `the original, <kind>, <bytes>` with who it was given to, and `not given as its original: <why>`.

## A new boost or Skip silences while a TV plays (2026-12-29, [ADR 351](../adr/0351-a-new-choice-is-heard-on-the-tv-at-once.md))

Press the volume boost while a device plays the sound that the phone works on, and it is heard there in
the same item. About a second after your last tap the item is sent again from its place, and the button says `⏳ On its way to <TV>` until the
device plays the new sound. The PC page plays on and fetches the sound anew.

Skip silences, and the way they are cut, do the same where only the sound is sent. With a picture no silences are cut on a TV.

Captions, another language or off, are sent again too for DLNA and AirPlay, where they are part of what is sent. A line below the TV's strip
says how far they are. A Chromecast and the PC page are told while they play.

The captions that are on go with an item the first time it is sent, also when you listened before you pressed Watch, and with the next item of the
queue ([ADR 361](../adr/0361-the-captions-go-with-the-item.md)). The captions button is lit only when the TV was given them. Otherwise it says why not. In a
report: `captions en beside it, fetched`, `… in its pieces, not fetched`, or `CAPTIONS` with the reason among what the TV does not get.

Some choices do nothing on some devices, and the control says so (you can still press it, for this phone): the speed over DLNA and AirPlay, and
above 2x on a Chromecast; Skip silences with a picture; captions in the Totum app on a TV; the boost with an original file or a live stream.

The kinds of segments to skip (Settings) count at once for what plays from this phone, on a TV too. What the Pi plays has them from the next item.

- Paused: `⏸️ <TV> gets this when you press play`. In the last seconds: `⏭️ This one is nearly over, so <TV> gets it with the next`.
- A device that has not asked for anything new after 45 s: `⚠️ <TV> did not take this yet`. It goes on with the old one.
- The original file, a live stream and a stream that is only passed on do not change, so nothing is sent.
- In a report: `<id>: boost … while it plays there: …`, `<id>: sent again, because …`, `the first piece of its sound is asked for,
  made with …`, `the new choice is there …ms after it was sent` or `the new choice is still not there after …ms`.
- Not tried on a real TV. In CI the real app sends to a stand-in for a DLNA TV, and the sound that it fetches after the tap is measured.
- A DLNA TV is told to stop, and gets the new film once it says that it has stopped, 3 s later at most. A TV that was still letting go of the old
  film played the sound of the new one and kept the last picture of the old one. In a report: `…ms after it was told to stop it says "STOPPED"`.

## The next way when a device refuses (2026-12-28, [ADR 323](../adr/0323-nothing-is-refused-while-a-way-is-left.md))

Totum tries the ways it has one after the other, each once, from the same place: the original, our own pieces with the sound as AAC, another
version the source has, the picture converted by the phone, the sound alone. Only then it says that it does not play, and why. It is the same for a Chromecast, a DLNA TV, AirPlay,
Kodi, a PC page and a Totum TV. An item that no way plays is never marked as played.

- A network that breaks, a device that is gone, a file that is gone and a source that does not answer are no refusals. They end it with that
  reason.
- **An address that ran out** (403 or 410, some hours after it was given) is looked up again once and the item goes on from its place, from
  the phone and from the Pi. In a report: `its address ran out`, `so it was asked for anew`; on the Pi `the address of … had run out at …`.
- **A film with DTS or TrueHD gets converted stereo sound** unless the device lists that sound, because many TVs play it silently. The picture
  is not touched. The card says the surround sound is lost and has **🔊 Send the original sound**. With AC-3 or E-AC-3 the film goes as it is and
  the card has **🔇 No sound? Convert it**. The choice holds for that device.
- **A Totum TV says itself which sounds it decodes.** Those go as they are, and every other one is converted at once. When every way was
  refused, it is asked to play what it can: the picture without the sound, or the sound without the picture. The card says which is missing.
- An AVI with DTS goes as the original all the same: converted, it would have no picture.
- What worked and what was refused is remembered per device and kind of file, for 14 days or until the device lists something else. It
  changes the order only.
- Any sound the phone plays can be converted, also DTS, TrueHD, 96 kHz and 24 bits.
- A jump or a new boost stops one conversion and starts another. The old decoder goes in its own time, on a thread nobody interrupts (`DecodersGoing`,
  [ADR 200](../adr/0200-software-ffmpeg-audio-decoder-for-dolby-and-dts.md)): freed too early it could end the app.
- A live stream reaches a DLNA TV, AirPlay and Kodi as HLS, a few seconds behind.
- **A picture the device does not play is converted by the phone** to plain H.264 while it is watched, at most 1080p, HDR made plain. The card
  says so. A phone that is too slow or too hot goes to 720p, then 480p, then the sound alone, from the same place. The Pi does not do this. Not for
  YouTube, live, or a film whose length nobody knows.
- **A photo** opened in Totum can go to the connected nearby device, from the same button as for a PC page: as the photo where the device takes
  one, otherwise as a film that stands still. What played there waits, paused at its place. Not to a Chromecast.
- **Subtitles** go to a DLNA TV beside the original as a SubRip file when the TV says it reads them. When it does not and they are switched on,
  the film goes in pieces, which carry them, and so it does over AirPlay. Switching them on or off sends the film again from its place.
- **Old films are converted too**: MPEG-2, as on a DVD, with the FFmpeg that is in the app, where the phone has no decoder of its own. Not yet: WMV,
  VC-1 and the file of a Video CD.
- **H.264 in ten bits is converted before it is tried**, because many TVs show black for it and refuse nothing. Not for a Totum TV that lists ten bits.
- **Not yet:** a converted file for a device that reads no HLS, more than two channels, and the choice about the sound for
  a device the Pi plays to ([what is left](../todos/anything-plays-anywhere-what-is-left.md)).
- In a report: `the ways to <device> are …` with every fact that decided, `refused by <device>; now …, then …`, `… is no refusal`,
  `<way> plays on <device>`, and for the sound `is decoded by …` and `…Hz becomes …Hz`. For a
  picture: `… can become …`, `its first piece at … was made in …ms`, `a piece was made in …ms, …% of real time`, `decoded by …, encoded by …`.

## Which receivers a change is tried on (2026-12-26, [ADR 299](../adr/0299-every-casting-change-is-played-to-real-receivers.md))

Every casting change is played to these in CI (`.github/workflows/receiver-matrix.yml`): start, kept place, seek, pause, next, one
end, a queue of two that goes on by itself, and a sound whose picture follows at once or 2 s later, as when a TV is chosen while a song
plays.
✅ all of them work, 🟡 a known gap, 🔇 the sound without the picture. The run's summary has the full table and says what is better or
worse than on main.

| | CastBay 1.15.1, DLNA | CastBay, AirPlay | Kodi 21.3 for Android, DLNA | Ubuntu's Kodi (FFmpeg 8), DLNA |
|---|---|---|---|---|
| a song, a podcast | ✅ | ✅ | ✅ | ✅ |
| only the sound of a video that comes apart | ✅ | ✅ | ✅ | ✅ |
| a saved film (H.264) | ✅ | ✅ | ✅ | ✅ |
| a karaoke film from its page | ⏳ | ⏳ | ⏳ | ⏳ |
| the phone's own video (HEVC), also filmed upright | ✅ | ✅ | ✅ | ✅ |
| a film in pieces, picture and sound in one file, with an index or without | ✅ | ✅ | ✅ | ✅ |
| a YouTube video, a song that has a video | ✅ | ✅ | 🟡 starts, then breaks at every jump | ✅ |
| a live stream | ✅ | ✅ | ✅ | ✅ |
| a photo | 🟡 not tried | 🟡 not tried | 🟡 not tried | 🟡 not tried |

Beside them, five stand-ins that each take only what a device of their kind takes are played seventeen kinds of file, on the way a real one
goes: a TV for H.264 and AAC only, one for pieces only, an old TV that reads no pieces, a speaker, and a box that plays everything. What
they accept is decoded: the picture moves, the sound is heard, both are as long as the file. Thirteen of those files are also sent the way a phone sends
them, with FFmpeg in place of the phone's codecs, and picture and sound have to stay in step.

What is one file is sent as it is ([ADR 304](../adr/0304-a-tv-that-plays-files-is-given-the-original.md)). What comes apart is
still a list of fMP4 pieces. The break at a jump is Kodi's own, for any such list: its FFmpeg 6.0.1 does not read the header again after one. TS
pieces do not have it, so they are the next step. The start place is a jump too
([todo](../todos/kodi-for-android-loses-a-film-in-pieces-at-its-start-place.md)).

The matrix plays from the Pi's code. The installed phone app itself is tried too (`.github/workflows/real-apps.yml`,
[ADR 301](../adr/0301-the-installed-app-plays-to-the-installed-tv-app-on-pull-requests.md)): its buttons are pressed on an emulator, and
CastBay, or at night Kodi, has to do what was asked.

The media are made for the test: "a YouTube video" is a file whose picture and sound come apart, as YouTube gives them. Chromecast and
the PC page are not in the matrix; `CastStreamServer*Test`, the player soak and "PC screen page (browser)" cover them. Checks for a
person: [eight checks in front of a real TV](../how-to/check-a-real-tv.md).

A relayed picture is called `video/r0.mp4` or `video.mp4`, because FFmpeg 6.1 and later refuse a piece of a list without a file ending.
The matrix found that on its first day: Ubuntu's Kodi played such a video as sound alone.

## DLNA over Wi-Fi while a VPN is on, VPN search warning, and HLS subtitles (2026-12-27, [ADR 201](../adr/0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) amended)

- **DLNA discovery and UPnP HTTP stay on Wi-Fi when a VPN is active.** On Android with a full-tunnel VPN (`0.0.0.0/0`), unbound SSDP sockets and UPnP HTTP calls were routed into the tunnel (`tun0`), missing or failing to reach local DLNA renderers. `WifiLanNetwork` in `:core:playback` resolves the active non-VPN Wi-Fi `Network` (`TRANSPORT_WIFI` + `NET_CAPABILITY_NOT_VPN`, excluding VPN interface names) and binds both SSDP sockets (`SsdpDiscovery.scan(bindSocket = …)`) and UPnP HTTP (`JdkUpnpHttp(openConnection = …)` for discovery and `DlnaControl`), with clean fallback when no Wi-Fi `Network` exists. `CastAddress.choose` also excludes VPN interface prefixes (`tun`, `wg`, `ppp`, `tap`, `utun`, `ipsec`) when picking the LAN IP handed to TVs.
- **VPN warning pop-up when searching for nearby devices.** When a VPN is active (`CastVpnCheck.isVpnActive` / `NearbyScanner.vpnActive`) and the user opens any device search (`PlayOnRow`, `TargetChips` `+ More`, `PlayOnSheetAction`, or `CastButton`), `VpnDeviceSearchWarningDialog` warns in plain English that finding or playing on nearby TVs and speakers often misses devices or behaves badly while a VPN is on, offering **Search anyway** and **VPN settings**. `VpnSearchWarningGate` ensures it never loops on scan ticks during the same open picker and never appears when VPN is off.
- **Subtitles on DLNA and AirPlay HLS casts.** `HlsPlaylist.master` now emits `#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",…` and `SUBTITLES="subs"` on `#EXT-X-STREAM-INF` whenever subtitle tracks exist (marking the user's selected language `DEFAULT=YES,AUTOSELECT=YES` via `CaptionPick`, and omitting subtitles cleanly when none exist). `CastStreamServer` serves each track's VOD media playlist (`subtitles/N.m3u8`, also permitted through `/cast-out`) and cleaned WebVTT bytes (`subtitles/N.vtt` via `SubtitleFiles`, with CORS headers), sharing the exact same builder with `HlsRelay`. `Didl.item` and `CastLoad` support an optional standard `<res protocolInfo="http-get:*:text/vtt:*">` subtitle resource, intentionally left unset on HLS loads so DLNA renderers that only inspect one `<res>` (such as CastBay or Kodi) are never confused while HLS carries the full track group.

Not yet verified on a physical phone over a live full-tunnel VPN or on a real TV; covered by JVM unit tests and the Android Compose test (`VpnDeviceSearchWarningTest`, shot `vpn-device-search-warning`).

## Item menu Play on… empty state and protocol chooser reasons (2026-12-31)

- **Play on… stays visible in item menus when no TVs are found** (report #394). For any playable item, `PlayOnSheetAction` no longer disappears silently away from home or on a Wi-Fi with no TVs: it shows `📺 Play on… — no TVs found on this Wi-Fi`, `🔒 Play on… — no TVs found (VPN may be blocking local TVs)` when `vpnBlockingLan` is active, or preserves `🏠 Home devices unreachable`, and logs the empty reason under `nearby-cast` (`dewidebug play-on sheet empty …`). Tests: `PlayOnSheetEmptyReasonTest`, `PlayOnItemMenuTest`.
- **Protocol chooser explains why the top option is recommended** (report #395). Every protocol row in `NearbyProtocolChooserDialog` now states in plain English what it offers (Totum TV, Chromecast, AirPlay, DLNA), with `⭐ Recommended — …` tied to the top option's reason and scrollable content for narrow screens. Test: `NearbyProtocolChooserDialogTest` (shot `nearby-protocol-chooser`).
