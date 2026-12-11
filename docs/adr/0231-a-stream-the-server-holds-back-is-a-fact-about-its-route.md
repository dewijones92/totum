---
title: A stream the server holds back is a fact about its route, so the next rescue uses another and the link is not blamed
kind: adr
status: accepted
updated: 2026-12-11
---

# 231. A stream the server holds back is a fact about its route, so the next rescue uses another and the link is not blamed

- Status: Accepted
- Date: 2026-12-11
- Extends: [ADR 33](0033-a-dripping-range-is-asked-for-again.md) (a dripping range is asked for again), [ADR 50](0050-signed-in-first-yt-dlp-as-backup.md) (signed in, the account answers first), [ADR 227](0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md) (one network health)

## Context

Report 20261211T190737 (Pixel 7, 0.1.1063, 2x, skip silence on): "it buffered for a minute just now, why". The item was
resolved as the signed-in TV client. Every range from its googlevideo host dripped at 29-102 KB/s on both the video
(125 MB) and audio (14 MB) URLs while the link measured 67 Mbit/s. The stall watchdog replayed it twice with a fresh
stream, and both rescues re-resolved through the same signed-in TV client (ADR 50), got the same throttle, and after
about 62 s of buffering the app gave up and moved on. Two things made it worse:

- ADR 33 re-asks a dripping range twice and then "leaves it to finish". That is right for one starved request, and
  nothing in it says what to do when the re-asks drip too. A rescue only forgets the cached URLs, so the same route is
  chosen again.
- Each rescue noted `PLAYBACK_STALL` into `NetworkHealth` (ADR 227). Two in 120 s made the link WEAK although it
  was 67 Mbit/s, so the app then behaved as if the network were bad (lower rungs, no auto download).

## Decision

- **A range that still drips after both re-asks is the server holding that stream back.** `DripWatch.throttled()`
  says so once per range, and `ChunkedDataSource` reports the URL to the shared `ThrottleLedger` (`lib:common`, the
  same shape as `RangeSpeeds.shared`). The ledger keys a stream on the file id, expiry and client (`c=`) of its URL,
  so the audio and video of one response are one stream. It logs `dewidebug` with the client and the rate, and
  counts `playback.throttledStreams` and `playback.throttledStreams.<client>` once per stream.
- **The resolver remembers, per item, which route was throttled, and does not ask for it again for 15 minutes.**
  `ThrottledRoutes` records which route (`SIGNED_IN`, `EXTRACTION`, `SABR`) served each item and the URLs it handed
  out, and matches a ledger report to them. A report only counts when the link estimate is known to be fast
  (`LinkJudge.linkIsFast`: at least `GOOD_ABOVE_KBPS`); on a slow or unknown link a drip is the network's, so no route
  is blamed.
- **The next rescue takes the next route**: the signed-in TV client, then yt-dlp extraction, then SABR
  (`resolveAsRescue`, capped at 1080p30 but free-flowing, and not offered where SABR already stalled), and then it gives
  up for that item with a line naming each throttled route, its client, rate and age. A cached or stored answer from a
  throttled route is not served. Every choice logs the route and why (`route chosen after a throttle: ... because ...`),
  and `resolve.afterThrottle.<route>` / `resolve.afterThrottle.gaveUp` count them. All of it stays inside the polite gate
  ([ADR 51](0051-a-polite-youtube-client.md)): a skipped route is one fewer YouTube call, and SABR is asked through the same gated client as before.
- **A stall the server caused is not network trouble.** `JudgedNetworkHealth.noteTrouble(PLAYBACK_STALL)` does not
  count it when the ledger blamed the server in the last 120 s and the link estimate is at least `GOOD_ABOVE_KBPS`;
  it logs the inputs and the decision either way and counts `network.stallsBlamedOnTheServer`. Lost connections and
  unreachable streams still count.
- The state block of a report carries `playback.decodeLimits` (the limits the device learned, with which apply at
  the current speed), which pack J found missing.

## Consequences

- A throttled TV client costs one stall's worth of waiting (about 20 s) rather than a minute and a give-up; the
  next route is usually yt-dlp's, which streams freely.
- The memory is per item and per session and expires, so a transient throttle does not ban a route for ever, and the
  next item still starts on the signed-in TV client. If reports show the TV client throttling most items, a
  per-client penalty across items is the next step; `playback.throttledStreams.<client>` is the count that settles it.
- When every route is throttled, the item is skipped with a reason in the report rather than buffering for a minute.
- A truly slow link that also drips is never excused: the guard needs a known-fast estimate, and an unknown one counts
  as trouble as before.
- Unproven: that yt-dlp's URLs for the same video are not throttled too. The first report after this ships carries
  the per-client counts and the `route chosen after a throttle` lines that answer it.
