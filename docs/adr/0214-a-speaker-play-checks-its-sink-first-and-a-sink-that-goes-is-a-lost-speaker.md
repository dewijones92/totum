---
title: A speaker's play checks its Bluetooth sink first, and a sink that goes is a lost speaker
kind: adr
status: accepted
updated: 2026-12-04
---

# 214. A speaker's play checks its Bluetooth sink first, and a sink that goes is a lost speaker

- Status: Accepted
- Date: 2026-12-04

## Context

Report 20261204T120634 (finding 290): playing to the Pi's Bluetooth soundbar, two silences with the deck saying
`playing=true`.

Shape 1 (09:19 to 12:07 UTC). Playing at 09:19, paused at 09:43, and nothing about the bar for 2 h 20 min: the LG bar
sleeps and drops its link while paused, and no watcher runs while paused. At 12:05:35 `PLAY` arrived. `TargetDeck`
decided `linked = destination != null`, so it skipped `link.connect()`, and `resume()` only sent `pause=false` to the old
mpv. There was no A2DP transport (`no A2DP transport among 8 bus object(s)`), the position kept advancing, the phone showed
playing for a minute, and the silence ended only when mpv died at 12:06:37 and the deck logged `connection lost`. A fresh
start at 12:07:45 linked on its first look.

Shape 2 (14:01:37 to 14:01:48). A start passed the link check with `link=67ms sinkWait=0ms`, which is the "already
linked" answer of `BluezLink.connect` (`pactl list short sinks` listed `bluez_sink.<MAC>.a2dp_sink`). One second later mpv
exited 2 with `[ao] Failed to initialize audio driver 'pulse'`, the deck saw `link.present()` false and reported
`connection lost`, and the play was lost until the user pressed play again at 14:01:48 (linked, played).

What the logs do not prove for shape 2: whether the sink was truly usable at 14:01:41 or was already going. `pactl` listed
it at the moment of the check and it was gone within about a second, so the link was flapping. The fix below does not need
the answer: a start that loses its sink straight away relinks and starts once more.

## Decision

- **Only a link that can drop silently is checked while held**: `TargetLink.checkedWhileHeld` (default false; `BluezLink` is
  true). The answer to "is it still there" is the existing `TargetLink.present()` (for a speaker, the pulse sink exists), not
  a second check. TVs, Chromecasts and Jellyfin are unchanged.
- **Every start of a held speaker checks the sink first** (PLAY, NEXT, PREVIOUS, JUMP, WAKE, the waiting start): in
  `TargetDeck.reachingFirst`, `heldLinkIsGone`. When the sink is there nothing else happens (a resume still just unpauses).
  When it is gone the deck captures the place, stops the old player, clears the held link and runs `link.connect()` (which
  waits for the pulse sink, `sinkIndex()`, not for bluez "Connected"). The deck then starts mpv on the sink at the saved
  place. If the speaker will not come back the deck says `NOT_CONNECTED` and plays nothing; it never unpauses a player that
  writes into nothing.
- **While playing, a missing sink for 2 looks in a row (watch runs every 5 s) is a lost speaker**: `heldLinkStillThereLocked`
  in `TargetDeck.watch`, then the existing `lostLocked` path (playing false, the place kept, "went out of range"). One
  missing look is tolerated, so a flap is not a drop; it is logged each time with the count.
- **mpv failing to open its audio output at the start is retried once** (`audioRetryDue`): `MpvPlayer.audioOutputFailed` is
  true when mpv exited non-zero with `Failed to initialize audio driver` in its last log lines (a typed field, set before
  `onEnded`, not a string search in the deck). In `TargetDeck.ended`, if the item had played at most 15 s and was not already
  retried in the last 60 s, the deck goes through `reachingFirst` (so a sink that is gone is relinked and waited for) and starts
  the same item at the same place. A second failure falls through to the old outcome (lost, or could-not-play).
- **Logs**: `[targets] dewidebug ... is GONE (no sink) [playing= place=]` before a relink, `... still there` when the
  check passed, `playing, but the link's sink is not there [missing looks in a row= of 2 position=]`,
  `the link's sink is back after N missing look(s)`, `the player could not open its audio output Nms after starting <item>
  at <place>ms [link= held=]; checking the link and starting it once more` and the `NOT retrying: <why>` form; mpv's own
  end line now carries `audioOutputFailed=`.

## Amendment, 2026-12-04 (end-of-batch review): "pactl failed" is not "the sink is gone", and a lost speaker says what a never-linked one says

- **Presence is a three-way answer.** `TargetLink.present(): Boolean` became `presence(): LinkPresence` (`Present`, `Gone`,
  `Unknown(why)`). `BluezLink` reads the sink list with `Shell.runKeepingFailure`: a list that ran and has no sink is `Gone`; a
  `pactl` that timed out (25 s), exited non-zero or could not start is `Unknown` with its failure text. Before this, `Shell.run`
  returned null for both, so one failed `pactl` call read as "sink gone": `heldLinkIsGone` (before every start) tore down a
  playing mpv and relinked on ONE look, and logged "GONE (no sink)" for a timeout, while the watcher's two-looks rule did not
  protect the starts. The deck acts only on `Gone`. `Unknown` before a start, and on an item ending, keeps the held link and
  carries on (logged with the reason, as `dewidebug ... could not tell whether the link it holds is still there`); the audio-output
  retry above is the net if the sink was in fact gone. `Unknown` on the watch counts as neither a missing look nor a good one
  (the count is kept), and is logged by `LogOnChange`, so a broken `pactl` is one line, not one per 5 s.
- **The probe runs outside the deck's lock.** `watch()` used to hold the lock across `link.present()`, so a hung `pactl` (up to
  25 s) blocked every action on that target. It now probes first (only when it is playing and not starting, and the lock is
  free), then takes the lock and applies the answer only if the same start is still current (`startedAtMs` unchanged and still
  playing); an answer that has gone stale is dropped and logged. `heldLinkIsGone` already probed outside the lock.
- **One sentence for a speaker out of reach** (Dewi, 2026-12-04, K5). A speaker whose sink went while playing used to be
  `SWITCHED_OFF` ("🔌 X was switched off or went out of range") while one that never linked was `NOT_CONNECTED` ("📶 Couldn't
  reach X: it isn't connected (off or out of range)"). Dewi chose one: **"📶 Couldn't reach X: it's off or out of range"**, from
  the same state, `NOT_CONNECTED`, in both cases (`TroubleWords.lostWhilePlaying(kind)`). A TV, a Chromecast and a browser keep
  their words. The sentence is written in two places because the phone composes its lines from string resources and the Pi from
  Kotlin (ADR 158): `TroubleWords` in the cli and `target_trouble_speaker_unreachable` in `strings.xml`, kept identical by
  `TroubleWordsParityTest`, which reads the phone's `strings.xml` and compares every kind. The phone and Pi still map a
  `SWITCHED_OFF` on a speaker to the same sentence, for an older Pi.

## Consequences

- A resume after the bar slept costs one `pactl` call (tens of ms) when the sink is there, and a relink (up to 15 s, shown as
  the usual starting state) when it is not. A playing speaker costs one `pactl` call per 5 s.
- Not done, and why: the sink wait before launching mpv already existed (`BluezLink.connect` polls `pactl` for the sink); the
  gap in shape 2 was a sink that vanished after that check, so the retry is the fix, not a second wait. A requirement that
  the sink be seen twice before a fresh link counts would add a second to every start and was left out.
- Not seen on the real LG bar yet: both shapes are covered by unit tests with a link double that can say "connected" while
  the sink is missing, not by a run against the hardware.
- Dewi's real state at scale: nothing here depends on queue size; the check runs per start and per 5 s watch, and a queue of
  5,857 items is not read.

## Amendment, 2026-12-04 (consistency sweep): `look()` takes the same three-way answer

`BluezLink.look()`, which tells the picker whether a speaker switched on by hand is on, still read a failed or timed-out `pactl`
as "no sink", so one failed call showed the speaker as 🔌 asleep. It now asks `lookForSink()` like `presence()`: a failed `pactl` is
unknown, so the previous answer is kept (nothing is claimed if there was none) and the reason is logged once per change
(`dewidebug ... could not look at <mac>: <why>; it keeps looking <state>`). Seen red in `BluezTest`.
