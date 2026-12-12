---
title: A feature proves itself on its first use, and the Stats page reports play quality and TV time
kind: adr
status: accepted
updated: 2026-12-11
---

# 234. A feature proves itself on its first use, and the Stats page reports play quality and TV time

- Status: Accepted
- Date: 2026-12-11
- Extends: [ADR 44](0044-stats-are-an-append-only-event-log.md) (stats are an append-only log, computed when the page opens), [ADR 227](0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md) (weak is judged by one network health), [ADR 231](0231-a-stream-the-server-holds-back-is-a-fact-about-its-route.md) and [ADR 230](0230-a-video-credited-to-several-channels-asks-which-one-and-subscribes-per-channel.md) (the first two features proved this way)

## Context

Dewi, 11 Dec 2026 (wave E pack I3): three asks. (1) Every new feature should *prove itself the first time it runs on his
phone*, so a report can say "this worked there" without waiting for something to go wrong. (2) Per-day, advisory numbers
on how plays went: plays, stalls, minutes buffering, median start time, how often the picture was at or above the quality
he remembers, and time on a weak link. (3) The minutes played on each TV or cast target, as a number only: no allowance,
no limit. Every default below is Claude's call, made without putting it to Dewi, and each can be changed on its own.

## Decision

### Proof on first use (`FirstUses`, `:lib:common`)

- **One registry, keyed by an enum of features.** `FirstUses.note(feature, inputs, outcome)` is called at the point a
  feature has done its thing. The first call for a feature **on a real phone** logs one `first-use` line (`dewidebug first
  use on this phone: …` with the inputs and the outcome) and keeps it; every later call is ignored. Eight features are
  wired: the throttle rescue changing route and giving up (231), a stall blamed on the server rather than the link (231),
  the channel chooser asked and a subscription made from its answer (230), a device colour painted from its name, the Long
  ones channel table freshened, and the decode-limit purge.
- **The next report carries it.** The state block gains `firstUses` (each proved feature with when, inputs and outcome) and
  `firstUses.notSeenYet` (the features that have not run yet), so "never ran" reads differently from "ran and the proof is
  missing". The `first-use` tag is in `Breadcrumbs.KEPT_TAGS`, so the line is kept longer than ordinary events.
- **Real phone only, remembered across restarts.** The registry is configured once in `TotumApplication.onCreate`. Under
  instrumentation or on an emulator it records nothing and the report says why (`firstUses = "not recorded on this device:
  an emulator (...)"`), logged once at configure time; this reuses `runningOnAnEmulator()` and
  `runningUnderInstrumentation()` (the report uploader's own gate, `DiagnosticsUploader.kt`). On a phone the proved set is saved to `files/first-uses.tsv`
  (tab-separated, tabs and newlines flattened, an unreadable line skipped), so a feature proved last week is not
  re-proved after an update; it is "first use on this install".
- **A new feature joins by adding one enum entry and one `note` call.** The registry holds no policy.

### Play quality on the Stats page (item 2)

- **Three new append-only events in `:lib:stats`, never Room (ADR 44):** `PlayQuality` (one per play: time to start,
  stalls, milliseconds buffering, the height played, the height remembered), `LinkWeak` (one per weak span, dated from when
  it went weak) and `TargetTime` (item 3). `playQuality(events, today, days, zone)` aggregates per local day when the page
  opens: plays, never-started plays, stalls, minutes buffering, median start, share of plays at or above the remembered
  height, and minutes on a weak link. A weak span that crosses local midnight is split at midnight.
- **A play is recorded when it ends, including one that never started.** `PlayQualityTracker` watches `controller.state`
  (distinct on item, wants-to-play, playing, buffering) rather than counting only what finished, because a play abandoned
  before the first frame is exactly the bad experience; counting only started plays would make the numbers look better
  than they were. Its start time is from the first moment it wanted to play to the first moment it moved (a pause before
  the first sound restarts that clock). Buffering before the first sound is the start, not a stall; a pause while buffering
  ends the buffering span and is not a stall.
- **Heights are from the launcher, not guessed from the picture.** `VideoPlaybackLauncher` tells a small `PlayedPictures`
  holder (32 items, newest kept) the height it chose and the height remembered (`StreamChoices.height`) in
  `playVideoQuality`, the one place a quality is chosen. A play with no video, or with no remembered height, is left out of
  the share (the page says how many it was judged on).
- **Weak time is `NetworkHealth`'s own judgement (ADR 227).** `LinkWeakTracker` follows `NetworkHealth.changes()`; offline
  is not weak time. A weak spell longer than 10 minutes is saved in parts so little is lost if the app is killed.
- **Wording is advisory and carries no judgement.** The card is "📶 How plays went" with a day-by-day list and one hint line
  saying these are numbers, not a score; no colour, no good or bad.

### TV time (item 3)

- **A number only.** "📺 Time on TVs and cast devices": minutes played today and in the last 7 days per target. No allowance,
  no limit, no nudge, no goal; asked for as a number only.
- **Two sources, one event.** A phone casting to a device (`PlaybackState.onCastDevice` + `castDeviceName` while playing)
  and the Pi's TV and Chromecast targets (`TargetsRepository.targets`, `TargetState.playing`, kind `TV` or `CHROMECAST`).
  `TargetTimeTracker` samples every 15 s and on a change; a gap over 2 minutes with nothing seen is not counted; a long run
  is saved in 10-minute parts so a midnight is attributed to within 10 minutes.
- **Limitation, said on the page.** The phone only sees a Pi target while it is polling it, so time on a TV played while the
  app was closed or off the home network is not counted. The card's hint says "counted while the app could see it playing".

### Scale (Dewi's state: about 5,857 queue items, 1,623 subscriptions, 509 downloads)

Nothing here walks the queue, subscriptions or downloads. `FirstUses.note` is a map lookup; the trackers hold one play and
at most a handful of targets; the page aggregates the day log it already loads for the Stats page (a play and some spans
per day). The decode-limit purge and the Long ones freshen are one-off and already existed; they now also log once.

## Consequences

- A report from a real phone says which of the wired features have worked there and which have not run yet.
- The Stats page grows two cards; both are empty and say so until there is data.
- A play still in progress when the process is killed is not recorded (the listen recorder has a pending-play recovery;
  this one does not, to keep the log append-only and unambiguous). Counted as a limitation, not a bug.
- Pi-played TV time is observation-based and an under-count.

## Alternatives not taken

- **Record first-use proof from the Pi.** The proof is about the phone's own behaviour; the Pi has its own logs.
- **Fold plays into the existing `Listen` event.** A listen is only written for something heard; the quality numbers need
  the plays that never started.
- **Take start time from `StartLatency`.** It is internal to `:core:playback` and log-only; the tracker measures what the
  user saw (wanting to play to moving) from the public state, with no new coupling.
- **An allowance or a warning on TV time.** Not asked for.
