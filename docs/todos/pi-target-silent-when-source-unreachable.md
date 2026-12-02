---
title: 📡 A Pi target says playing, with no problem, when it cannot reach the source
kind: todo
area: casting/pi
priority: high
status: open 2026-12-02 (found by the first real Pi format-matrix run; a finding for the next batch; not built, not started)
updated: 2026-12-02
---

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
