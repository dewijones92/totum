---
title: The kept log ring gives each tag a share, a repeating line is logged when it changes, and background YouTube work has its own tokens
kind: adr
status: accepted
updated: 2026-12-25
---

# 238. The kept log ring gives each tag a share, a repeating line is logged when it changes, and background YouTube work has its own tokens

- Status: Accepted
- Date: 2026-12-11 (wave F, pack F2)
- Extends: [ADR 51](0051-a-polite-youtube-client.md) (the polite gate and its three lanes), [ADR 229](0229-one-player-for-every-destination-the-device-is-a-colour-and-a-line.md)
  (the player's "up next" counts), and the logging rules in `docs/how-to/logging.md`
- Source: the Fable ideas pass of 11 Dec 2026 (`~/claude-tasks/wave-f-ideas.md`, items 1, 3, 5 and 8), read from the newest state
  dump (app 0.1.1070, 6,762 queue rows, 1,634 subscribed channels). The shape of each fix is the builder's call; none is a
  decision of Dewi's, except that the freshen's cadence and budget were left exactly as they were.

## Context

- **The kept log ring was filled by one tag.** `Breadcrumbs` keeps 1,000 lines of 25 tags for up to 12 hours. It was one ring, so
  the chattiest tag evicted everyone else. In 14 field dumps it was at its cap in 9; `advance` alone was 52%, 38%, 31%, 30%, 18%
  and 13% of it, and in the worst dump the "12-hour" ring spanned 110 minutes. In November `spoiler` was 995 of 1,034 lines.
- **The "up next: N of M will be skipped" line was the biggest of them.** `upNextControls` (the player) recomputed
  `upNextSkips` over the whole up-next list inside a `remember` keyed on the list, the playing item and the play-state map, so it
  ran, on the main thread, on every play-state change, and it logged each time. With 6,700 queue rows that is 6,700 `skipWhy`
  calls (and a string for each "finished here / on YouTube") per progress save.
- **Two more lines repeated a fact that had not changed.** Cast discovery logged every excluded device on every merge
  (`NearbyDeduplicator`) and every merge's counts (`AndroidNearbyScanner`): 294 lines, 14% of one 2,128-line report. `SafeXml`
  logged the same platform fact (a toggle this platform's XML parser refuses) at the 1st, 100th, 200th ... parse of each
  toggle: 50 identical lines in one report during the channel sweep.
- **The channel freshen held the whole YouTube gate.** `freshenChannels` (app open and every 2 h) runs
  `ChannelLatestUploads.refresh` for up to 8 minutes on the normal lane: up to four slots, and the token bucket (2 a second,
  burst 10) has no lane, so the sweep spends every token as it arrives. In the field: `1634 due of 1634`, eight consecutive minutes
  of `120 call(s) waited ~345,000-353,000ms in all for the gate`, one call waiting 14,865 ms for the rate, and a browse call that
  waited 2 s for a slot behind group-news channel loads. Ten other background callers already use `PoliteGate.background()`
  (which orders slot hand-out and caps the lane at half the slots) but the bucket did not know about lanes.

## Decision

### 1. The kept ring gives each tag a share (`KeptRing`, `:lib:common`)

- The ring is per-tag deques under one lock. The share of a tag is `capacity / (tags present in the ring)`, so a ring with one
  tag lets it fill all 1,000 lines and a ring with 25 gives each 40.
- When a line arrives and the ring is over its capacity, **a tag over its share loses its own oldest line first**; a tag under its
  share loses a line only when no tag is over, and then the loser is the **fullest** tag (ties: the one whose oldest line is
  oldest). The whole capacity is always used, a quiet tag is never evicted by a chatty one, and two chatty tags settle at an equal
  split. The age rule (12 h) is unchanged and applies to every tag.
- **What was dropped is said.** `Breadcrumbs.snapshot()` adds ONE synthetic line, tag `log-ring`, stamped at the oldest kept line
  and sorted first: `kept log ring: N line(s) were dropped since the app started because a tag was over its share of the 1000 kept lines, by tag: advance=..., download=...` with the
  count per tag since this app start. It is absent when nothing was dropped, is never restored after a restart (the new process
  counts its own), and so does not accumulate across restarts.
- Not changed: the 5,000-line ordinary lane, `KEPT_TAGS`, `EventTail` (the trail saved across a restart still keeps the last
  1,000 kept lines). **Amended 2026-12-25:** `EventTail` now gives each tag the same share when it picks its 1,000 kept lines
  (`Breadcrumbs.shared`, [ADR 168](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md)).
  It does not look at their age, so a line from a clock that was ahead costs no other line.

### 2. A repeating line is logged when it changes (`LogOnChange`, `:lib:common`)

- `LogOnChange(tag).log(key, message)` logs when `message` differs from the last one said under that `key`, says nothing
  otherwise, and repeats an unchanged line with "seen N more time(s) in the last M min" once every 30 minutes. It is the class
  the Pi's `:cli` already had (`cli/.../serve/LogOnChange.kt`, used for speakers, cast targets and Jellyfin holds), **moved** to
  `:lib:common` so the phone and the shared cast code use the same one; the `:cli` file is now a one-line alias, so no caller
  changed and no second copy of the logic exists. Its tests were written again beside it in `:lib:common`; the `:cli` test is
  left in place (nothing was deleted) and now guards the alias.
- `NearbyDeduplicator` builds ONE line from every exclusion and grouping of a merge ("nothing excluded or grouped" when there are
  none) and logs it on change, so a device that appears, leaves, gets excluded or stops being excluded is each said once.
  `AndroidNearbyScanner` logs its merge counts (`NearbyMergeCounts`) on change, so arriving home changes the line even when the
  device counts do not.
- `SafeXml` says each refused platform toggle **once per process** (the first refusal, naming the caller) and carries the counts
  in the state block: `xml.platformRefusals` (`toggle=count; ...`, or `none`) and `xml.documentsRefused`.

### 3. The up-next skips are a flow, worked out off the main thread (`upNextSkipsFlow`, `:app`, `queue/`)

- `upNextSkipsFlow(snapshots, playing, passOverChanges, passOver)` combines the queue, what is playing and "what is passed over
  may have changed" (the play-state map and the repeat setting, `PlaybackQueue.passOverChanges`), conflates, calls the **same**
  `upNextSkips` (and so `skipWhy`) the advance uses, drops an answer equal to the last, and runs on `Dispatchers.Default`.
  `PlaybackQueue.watchUpNextSkips()` is the one call; `upNextControls` collects it with `collectAsStateWithLifecycle`.
- It logs through `LogOnChange("advance")`: the same `up next: N of M will be skipped on moving on [finished= otherKind=
  playing=]` line, now when the counts or the playing item change, not on every progress save.
- `QueueSnapshot.upNext` is a view (`subList`), not a copy, so asking for it on every recomposition costs nothing.
- The first frame after the player opens shows no skip marks and fills them in when the first answer arrives (a few
  milliseconds off the main thread, tens at 6,700 rows).
- The repeat setting is now an input. The old key was the play-state map only, so changing Repeat did not refresh the marks until
  the next progress save.

### 4. The token bucket is lane-aware, and the busy bar ignores the background lane (`PoliteGate`, `Busy`, `:lib:common`)

- A **background** call takes a token only when the bucket holds `1 + 3` (`TAP_RESERVE`; at most `burst - 1`, so a
  small burst never strands it). The three tokens below that are for interactive and normal calls, which take a token at 1 as
  before. A sweep still runs at the full 2 a second when nothing else asks (the bucket just sits at three instead of zero) and an
  interactive call that arrives mid-sweep finds three tokens waiting. `polite.backgroundHeldForTaps` counts each time a background
  call was held for that reason, and the gate's once-a-minute summary says how many.
- The channel check (`ChannelLatestUploads`, whoever calls it) and the group-news check (`GroupNews.check`, the hourly worker
  and the app-open check) run on the background lane through `withContext(PoliteGate.background())`: the lane's half-of-the-slots
  cap and the reserve then apply. The freshen's cadence (on open and every 2 h) and its 8-minute budget are **unchanged**.
- `Busy.begin` puts work on the background lane in a second list (`Busy.backgroundWork`) instead of the one the busy bar reads,
  so the bar is no longer lit for 8 minutes of channel checks. The activity snapshot still says how many background calls were in
  flight. **This is one seam, so it also applies to the ten other callers that already used the background lane** (look-aheads,
  album years, favourite hearts, length back-fill, new-upload checks ...); they never lit the bar on purpose either.

## Alternatives not taken

- A per-tag ring per tag (25 fixed buckets of 40): wastes the ring when one tag is the only one talking; the share rule gives the
  same protection and uses all of it.
- Dropping the lines instead of logging on change: a report could not then say "the counts were 3 of 40 from 10:02 to 10:41".
- Moving the group PAGE load (`GroupFeed.refresh`, `ChannelSourceItems`) to the background lane: the user has just opened the page
  and a strip says it is loading, so that is a wait someone is watching. Only the unattended checks moved. See the todo.
- Keeping the Busy exemption to the channel check alone (a new lane or a flag): the lane already says "nobody is waiting on this".

## Consequences

- The kept ring is more often cut for the chatty tag, and a report says so in its first line. A tag that really needs more than
  its share must be given a different tag, or `KEPT_MAX_ENTRIES` raised.
- The sweep has at most two slots rather than four. At the field's rate (120 calls a minute) two slots hold if a feed answers in
  under a second; slower than that, the sweep would run below 2 a second. The gate's summary line and the freshen's
  `stale before=... after=...` line show it in the next report.
- `docs/todos/diagnostics-and-gate-follow-ups.md` lists what was left: the freshen's cadence (a decision for Dewi), the group page
  load, and the other hand-written "same as last time" checks that could move to `LogOnChange`.
- Tests: `BreadcrumbsRingShareTest`, `LogOnChangeTest`, `SafeXmlTest` (3 new), `PoliteGateLanesTest`, `BusyLaneTest`,
  `NearbyDeduplicatorLoggingTest`, `NearbyMergeLoggingTest`, `ChannelLatestUploadsLaneTest`, `GroupNewsLaneTest`,
  `UpNextSkipsFlowTest`, `QueueSnapshotUpNextTest`.
