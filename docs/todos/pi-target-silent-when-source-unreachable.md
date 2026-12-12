---
title: 📡 A Pi target says playing, with no problem, when it cannot reach the source
kind: todo
area: casting/pi
priority: high
status: built 2026-12-11 (wave F pack F1, ADR 237; JVM tests incl. a real ffmpeg on a closed port, seen red first; not seen on a real TV or the Pi. Left open: an audio-only host that never answers is found at 45 s as an ordinary failure. The brake on a target walking a long queue from a dead host was built 2026-12-12, ADR 239)
updated: 2026-12-12
---

## The brake, built 2026-12-12 ([ADR 239](../adr/0239-queue-positions-are-gapped-a-pi-deck-has-a-revision-and-a-target-whose-source-keeps-failing-stops.md) section 3)

The "no brake" gap named in the status line is closed: after 3 items in a row end as source-unreachable (the typed
`TargetPlayer.sourceUnreachable`, true for a `ChromecastPlayer` whose item ended with `SourceUnreachable`), the deck stops and
keeps its place, and the state it serves says "⚠️ Stopped after 3 items in a row could not be reached" through the existing
`problem` field. Playing anything, sending a queue, a jump, next or previous starts the count again. An item that finishes, or
fails for any other reason, breaks the run. The last item of a short queue is still the ordinary "Couldn't play" and the end.
Seen red first in `TargetDeckSourceDownBrakeTest`. Not seen on a real TV or the Pi, and the Pi must be redeployed.

## Built 2026-12-11 ([ADR 237](../adr/0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md))

The status line above had said "open, not started" since 2 Dec. What was built, against the two places this item named:

- **The probe that logged `could not look for a picture`.** A failure to connect (refused, no route, unknown host, or the 20 s connect
  timeout `Upstream` already uses) while the picture and the sound come from the same address is now `SourceUnreachable`, told
  once to the target's port (`CastFailures.unreachable`) and answered to the TV as 502. A source that answers (a read timeout, a
  404) is never called unreachable, and a picture host that is down while the sound comes from elsewhere still plays the sound.
- **How `playing` and `problem` are set after the hand-over.** `ChromecastPlayer` ends the item as failed (`onEnded(true)`) with the
  reason as its `failure`, so the deck's own `ended(failed)` sets "❌ Couldn't play <title>: its source (host:port) could not be
  reached: ...", never repeats it, and moves on. An ffmpeg that cannot open its input and made no frame throws the same type with
  ffmpeg's own last line, instead of ending an empty stream.
- **How it is proved.** `CastSourceUnreachableTest` (`:core:cast`), `ChromecastPlayerTest` and `FfmpegAudioEngineTest` (`:cli`, a
  closed port, real ffmpeg), each red before the fix (the table in [`docs/tests/_index.md`](../tests/_index.md)). The harness
  assertion the item suggested for `pi-cast-matrix.py` (a closed port expects the new `problem` instead of "stuck at 0") is not
  written.

The original item follows unchanged.

# 📡 A Pi target says playing, with no problem, when it cannot reach the source

Found on 2 Dec 2026 by the first real run of `tools/formats/pi-cast-matrix.py` ([format-support](../features/format-support.md),
"The Pi harness"), against the LG's built-in Chromecast, the Chromecast Ultra and AirPlay to the LG.

## What happened

The harness serves the corpus from the Pi's LAN address on a port of its own. The first run used port 8799, which the Pi's server container
(Docker bridge address 172.21.0.5) could not reach: the Pi's nftables INPUT policy is drop, and only some ports, 8888 among them, are accepted from
172.21.0.0/16. Totum queued the file, and for every play:

- the target reported **`playing = true` and `problem = null`**, with the position stuck at 0, and stayed that way;
- the Pi's log said `could not look for a picture; sound only — SocketTimeoutException: Connect timed out`, and then ffmpeg said
  `Error opening input … Connection timed out`.

So the Pi knew, in its own log, that it could not read the source, and the state the phone reads said nothing was wrong. A phone user would see a
mini player that claims to be playing and never moves. The harness could only call it "stuck at 0", and only learned why from the Pi's log.

## What should happen

When the Pi's server cannot open the source, the target must **surface a problem the phone shows**: the same `problem` field (and the strip and
toast the phone already builds from it, ADR 120's "every pause and cast drop says why") that other refusals use, with words a person can act on, for
example "⚠️ the Pi could not reach this video (connection timed out)". Not `playing = true`; the item should end as failed or refused, so the queue can
move on instead of sitting on it.

Two places to look first, not yet read for this item:

- the probe that logs `could not look for a picture` (the Pi's casting brain asking the source for its tracks): a connect failure is today treated as "no
  picture, carry on as sound only", and the sound path then times out inside ffmpeg without reporting back;
- how `playing` and `problem` are set on a Pi target once the item has been handed to the device, so that a source failure after the hand-over reaches `problem`.

## How it would be proved

A unit test where the source address refuses or times out, and the target's state must carry a `problem` and not `playing = true` (red against today's
behaviour), and a line in the Pi log and the report's state block that says which address failed and why (logged with the `dewidebug` prefix, per the
logging rules). `pi-cast-matrix.py` already has the end-to-end shape: its source preflight stops a run when the Pi never fetches, so a harness test with
a closed port can assert the new `problem` instead of "stuck at 0".

## Not in scope here

The harness no longer hits this by accident: its default port is 8888 and it checks that the Pi fetches before the matrix starts. This item is about
the **product** behaviour, which a real user with a source that is down, blocked or slow would meet.
