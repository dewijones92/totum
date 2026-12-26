---
title: One network health says how good the connection is, and weak is judged, not guessed
kind: adr
status: accepted
updated: 2026-12-26
---

# 227. One network health says how good the connection is, and weak is judged, not guessed

- Status: Accepted
- Date: 2026-12-08
- Amends: [ADR 212](0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md)
  (the connectivity seam it made), [ADR 204](0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md)
  (the picture ladder the stall rescue steps down), [ADR 149](0149-trip-mode-fills-the-phone-through-the-existing-download-paths.md)
  (the departure verdict)

## Context

Wave E, 8 Dec 2026, the theme "life on a bad connection". After the train of 3 Dec (ADR 212) the app knew two things
about a connection: online or not (`Connectivity`, ADR 212) and metered or not. A connection that is up but poor, which
is most of a train journey, looked identical to a good one, so every feature that should behave differently on it
(the picture height a rescue asks for, how many downloads run at once, what a failed stream says) had nothing to ask.

Several places also asked the system directly ("is the network ok / metered"): `NetworkStatus.isMetered()` /
`isOnline()` called from `AppContainer` (nine places), `TripWiring`, `TotumApplication` and the diagnostics snapshot.

## Decision

- **One seam, `NetworkHealth` (`:core:data`, `data.network`).** `now()` answers a `LinkHealth(quality, metered)` with
  `quality` one of `GOOD`, `WEAK`, `NONE`; `changes()` is the same as a flow (distinct, and it re-judges every 15 s so a
  link that recovers by itself is noticed); `noteTrouble(LinkTrouble)` is how a caller reports evidence. Pure JVM;
  `NetworkHealth.ALWAYS_GOOD` is the default every test double and the `AppContainer` interface fall back to.
- **It wraps the existing seam, it does not sit beside it.** `JudgedNetworkHealth` takes the existing `Connectivity`
  (ADR 212: `NetworkConnectivity` over `NetworkStatus`) and adds only the judgement. `NetworkStatus` gained one
  method, `downstreamKbps()` (the active network's `linkDownstreamBandwidthKbps`, `null` when the system says 0 or
  nothing). Since 25 December 2026 it takes only the changes from `Connectivity`; the answer itself is one
  `NetworkStatus.look()` (see "One look for everybody who listens").
- **`NONE` is the raw "no validated connection" answer and is never delayed.**
- **`WEAK` is judged from evidence the app already has, held by hysteresis** (`LinkJudge`):
  - enter `WEAK` when the link's own bandwidth estimate is **under 1500 kbps**, or when **two troubles** were noted in
    the last **120 s** (a trouble is a lost connection the judge saw itself, a stream the recovery could not reach, a
    playback stall, a download that failed on the network);
  - leave `WEAK` only when the estimate is **over 2500 kbps** (a wider band than the entry, so a link wobbling around one
    number does not flap) **and** no trouble has been seen for **60 s**. The code used to count the 60 s from the first
    reading with fewer than two troubles in the window, so one trouble noted during that calm did not restart it and
    `WEAK` could be left 30 s after a trouble; corrected on 11 December 2026 to the wording here (the ADR and the
    "a new trouble during the calm starts the calm again" test both meant any trouble), so the last trouble must also be
    at least 60 s old. The code was changed, not the ADR;
  - an unknown estimate (the system reports 0 or nothing) is evidence of nothing: it neither enters nor holds `WEAK`.
- **Every verdict change is logged with its inputs and the reason**: `dewidebug network health GOOD -> WEAK: [online=true
  metered=true linkKbps=900 troubles=0 held=GOOD at=…]`, and every noted trouble is logged. A steady link logs nothing.
  The diagnostics snapshot carries `network.health`.
- **Straight swaps go through the seam**: the metered reads in `AppContainer` (preload, auto-download, listening mode,
  picture cap, trip, length backfill, torrent warm-up, and, added 11 December 2026, `MeteredAudioSwitch`,
  `MobileDataMeter`, `ReadyAhead` and `DownloadChooser`, which had still been reading `networkStatus::isMetered`
  directly; `tools/ci/preflight.py` now fails any direct `networkStatus.isMetered` read left in `AppContainer`), `isOffline`, `offlineChanges`, the held-progress edge sampler,
  `TripWiring`, `TotumApplication` and the diagnostics `network.metered`. Not swapped, on purpose: `awaitOnline`
  (a callback wait, not a read), `PlaybackService.activeNetworkIsMetered` (the service's own low-level read), and the Wi-Fi/transport probes (`CastHost`, `ScreenReadyNotice`,
  `AndroidNearbyScanner`), which ask which kind of link and not how good it is.

- **Evidence goes in through `noteTrouble`**: `StreamRecovery` reports an unreachable stream, `StallWatchdog` a stall it
  rescues, `DownloadRetryLoop` a network failure that happened with a connection, and the judge sees a lost connection
  itself. A refused stream (403) and a decoder that cannot keep up are not
  link trouble and are never reported.

- **A held stream says so, through the one progress strip.** When `StreamRecovery` meets an unreachable stream and the
  health says `NONE`, the wait for the network is wrapped in an `OperationKind.HOLD_PLACE` task (`holdThePlace`, wired
  by `Operations?.holdingThePlace`): "⏸️ Lost the connection: holding your place at 12:34, resuming when it's back", a
  result toast "▶️ The connection is back: resuming at 12:34" when it ends, and Cancel, which stops the wait and leaves
  playback stopped where it was (`recover` returns without a replay). It runs in its own child coroutine, so Cancel
  cannot cancel the failure collector. There is one place a phone player's stream fails (`Media3PlaybackController.
  streamFailures`, every video and every sound), so every phone player shows it the same way; Pi targets play on the Pi
  and have no stream recovery of the phone's to report.
- **Trip mode's departure verdict is a notification built from the same plan** (amends
  [ADR 149](0149-trip-mode-fills-the-phone-through-the-existing-download-paths.md)): at the departure time `TripMode`
  works out `TripVerdict` (wanted, on the phone, still to come, skipped with the reason, low space) from `planTrip` and
  hands it to `TripNotice`, one notification on the downloads channel. Stopping by hand or from the strip says nothing,
  and neither does an empty queue. A departure that passed while the app was closed is announced as a late verdict when
  the app next starts (amended 11 December 2026; it used to be cleared silently), and "everything on the phone, under
  2 GB free" has its own title instead of "Not all ready: 12 of 12".

## One look for everybody who listens (amended 25 December 2026)

Found by reading the code, in a hunt for work done more often than needed; no battery use was measured. The choices are Claude's
while Dewi is away.

Five parts of the app listen to `changes()` from launch to the end: the download manager, the sender of waiting reports, the
play statistics, the automatic downloads and the saved pictures. Each had its own 15 s re-check, and each look asked the system
six questions (which network and what it can do, once each for online, metered and speed). With the four other loops that look
at the link, that was about 3,120 looks and 18,700 questions an hour, day and night.

- **One shared re-check.** The system's callback, a noted trouble and the 15 s re-check start one look, and every listener gets
  its answer. The callback stays the first source, so a move from Wi-Fi to mobile data reaches everybody at once; the re-check
  finds only what the callback missed. A listener that is slow holds up nobody.
- **A new listener starts with a fresh look of its own**, never with what the others were last told. The re-check stops when
  nobody listens and starts again with the next listener. A look that the system refuses is logged and the shared look starts
  again after 15 s.
- **One look is one network.** `NetworkStatus.look()` asks which network is active once and what that network can do once, so
  online, metered and speed are about the same network. A network that is gone between the two questions is no connection:
  offline, metered, speed unknown. Before, one answer could mix two networks.
- **What decides about mobile data reads fresh, with `now()`, at the moment it decides**: the data counter
  (`MobileDataMeter`), the switch to sound (`MeteredAudioSwitch`), the Wi-Fi rule for automatic downloads
  (`autoDownloadAllowedNow`, asked before each start), listening mode and the picture height, the preloads (`ReadyAhead`, the next item's first
  seconds, gapless), `DownloadChooser`, trips, the length backfill and the torrent warm-up. The saved pictures decided from
  the flow; they now also look before each few pictures and wait when the phone has just left Wi-Fi. A download's own
  waiting for Wi-Fi reads `Connectivity.now()`, as before.
- **From the flow, on purpose**: how many downloads run at once, waiting reports, the spans of weak link in the statistics, and
  the wake-up of the automatic downloads, which then ask the Wi-Fi rule fresh.
- **A report shows it.** `network.looks` in the state block says how many looks there were, over how many minutes, and how many
  that is an hour. Expected: about 2,160 an hour with two questions each, so about 4,300 questions.

The loops left as they are: the data counter and the switch to sound (every 5 s, they must read fresh), the statistics' own
15 s look and the held-progress edge (every 15 s).

## The last rescue of a stall goes one height lower (amended 26 December 2026)

From an old phone report: on a weak link a video froze, was replayed twice at the same height, and was then passed over. A stall
raises no error, so the step-down above, which waits for a failed stream, never came. The choice is Claude's while Dewi is away.

- **The first rescue keeps the picture, the second goes one height lower**, from where it stopped, never below the lowest
  height, and still counts as the second and last one. With no lower height, a sound-only item or a film, it is the replay it
  always was.
- **Only when bytes are missing.** With 10 s or more loaded (`BufferingCause`) it is the decoder, and the picture judge of
  [ADR 204](0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md) answers that one. A copy on the phone
  is never exchanged for a smaller stream.
- **It does not go up again by itself.** The lower height is the video's own ceiling of ADR 204: it stays for that video, the next
  video opens at its best, and a height picked by hand lifts it.
- **The screen says so**, for a height picked by hand and for an automatic one, and for the step after a failed stream too, which
  said nothing until now: "📉 The connection is too slow for this picture, so this video now plays at 480p30".
- It uses the addresses the first rescue has just fetched, so it asks YouTube nothing. The other side of that, accepted: when
  the server holds back that very route ([ADR 231](0231-a-stream-the-server-holds-back-is-a-fact-about-its-route.md)), the second
  rescue no longer looks for another one, as it did.
- **A cast is left as it was.** The watchdog never rescues one, and the step after a failed stream says nothing about the
  connection while a TV or a speaker plays: the cause may be there.
- Logged: `dewidebug <id> last rescue one height lower=<true or false>: <what was loaded>`.

## Consequences

- **Features read one answer.** Wave E builds on it: the stall rescue steps the picture down on `WEAK` (amends
  [ADR 204](0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md)), the download
  manager runs fewer at once on `WEAK` and goes back up on `GOOD`, and a held stream reports through the progress
  strip. Each of those amends its own ADR and links here.
- **The numbers are a first judgement, not a measurement.** 1500 / 2500 kbps and 2 troubles in 120 s are chosen so a
  train link the app has already failed twice on reads as weak and a steady 4G link does not; they are constants in
  `LinkJudge`, covered by tests, and the log line carries what they were judged from so the next report can move them.
- **A link-estimate of 0 or missing is "unknown", never "weak"**: some radios never report one, and judging them weak
  would slow every download on those phones.
- At Dewi's scale (about 509 downloads, 5,857 queued items) the seam adds one cheap read per ask and one re-judge per
  15 s while a collector is subscribed (one for all of them since 25 December 2026); nothing is started or fetched by asking.
