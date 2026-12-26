---
title: Live streams
kind: feature
area: playback
status: built 2026-11-06 (pushed; tests written: registry, live check, refresher, persistence, parser, wait schedule and watcher; not seen on a device)
updated: 2026-12-26
---

# Live streams

## Quality on a live item (2026-12-11, ADR 69 amended)

A live item's manifest is a ladder: the quality menu lists its renditions ("🔴 1080p60", "🔴 720p60", …), the start picks
one by the same rule as any video (remembered height, network cap, picture ceiling, device decode limits) and pins it in
the player's track selection, and a hand pick or a step-down pins another. Report 20261211T211930: it used to start at
240p on a good link. Logs: the stream line's `[live manifest: chose=… because …]`, the service's `picture selection`
line, and `live video switch from [..] to [..]` with the player's reason. Not seen on a device. Open: a pinned picture
does not step down by itself on a weakening link (the judges do it); there is no "Auto" entry in the menu for any video.

> **Status correction (2026-11-14).** The status said "starts-soon wait and tag everywhere unpushed, tests owed". Both commits are on
> `origin/main` (`a8522f5f` the starts-soon wait, `0f08709a` the registry and refresher, `270f0998` persistence; `git branch -r
> --contains`), and tests were committed on 2026-11-07 (`45af48cf`: `LiveKindsTest`, `LiveTagTest`, `TheLiveCheckSaysWhatIsHappeningTest`,
> `TheResolverTellsTheLiveRegistryTest`, `LiveRefresherTest`, `MusicPlaysPlainTest`; instrumented `BatchAScreensTest`,
> `AllSubscriptionsListTest`). Still not found in the tree: a parser test for `LIVE_STREAM_OFFLINE`, `LiveWaitScheduleTest`,
> `LiveStartWatcherTest`. Nothing here has been seen on a device.
>
> **Status correction (2026-12-12).** That correction was itself out of date, and the `status:` line above it and the features
> index both still said the parser, wait-schedule and watcher tests were owed. All three were written on 2026-11-14 and are in the
> tree: `UpcomingLiveParserTest` (`:lib:innertube`), `LiveWaitScheduleTest` (`:core:video`) and `LiveStartWatcherTest` (`:app`); see
> [live-starts-soon](../todos/live-starts-soon.md). Only a device check with a real upcoming stream is owed.

Plays live YouTube from a manifest Totum builds from the live head ([ADR 69](../adr/0069-live-streams-play-a-manifest-totum-builds.md)),
at 1x with nothing cut ([live-plays-at-1x.md](../todos/live-plays-at-1x.md)). Listed with the videos and tagged
"🔴 LIVE" ([shorts-in-the-feed.md](shorts-in-the-feed.md)).

## Past streams on the channel page (2026-11-20)

A channel's past and current live streams are its **Live** tab, and Shuffle all walks them: [channel-browse.md](channel-browse.md), [ADR 178](../adr/0178-a-channels-past-streams-are-its-live-tab-found-through-its-tab-list.md).

## A live stream that has not started (2026-11-06)

Report 20261104T171409: tapping a live event before it began logged `UNPLAYABLE: This live event will begin in a few
moments` and nothing showed. Now:

- **The answer is typed.** `PlayerResponseParser` reads an upcoming live out of a refused `/player` response (status
  `LIVE_STREAM_OFFLINE`, an `offlineSlate`, or the words "live event will begin" / "premieres in") into
  `PlayerResult.Unplayable.upcoming` with the scheduled start when the response gives one (`scheduledStartTime`, else the
  microformat's `liveBroadcastDetails.startTimestamp`). yt-dlp's refusal is recognised by its words, with no time.
- **One registry.** `UpcomingLives` (`:core:video`) holds each upcoming video by id, written wherever a refusal is seen
  (signed-in TV client, anonymous player, yt-dlp), cleared when the video resolves or a check finds it live, and pruned
  after 12 h.
- **The row says so.** `MediaItemRow` shows "🔴 STARTS SOON" (or "🔴 STARTS 20:30" / with a date when it is not today)
  instead of "🔴 LIVE", in every list, from `LocalStartsSoon`.
- **The tap says so.** A refused tap (queue, or a peek, which now says why too) toasts "🔴 “…” has not started yet.
  Totum will tell you when it is live." (with the time when known; "🔴 Too early to wait for this" beyond 6 h).
- **Totum waits politely.** `LiveStartWatcher` shows a "⏳ Waiting for “…” to go live" line with Cancel in the progress
  strip and checks through `VideoResolver.liveCheck` (the signed-in TV client, then the anonymous player: two gated
  requests, no yt-dlp). `LiveWaitSchedule`: with a scheduled time, one check a minute before it (never longer than 15 min
  between checks); otherwise every 2 min for 5 checks, every 5 min to the 15th, then every 10 min; gives up after 6 h.
- **It calls you.** When a check finds it live, a notification "🔴 … is live" with **▶️ Play** opens Totum on the watch
  link, which queues and plays it as a shared link does. Giving up posts "⌛ Stopped waiting for …".
- **Logs** (`[live]`): every note, every check and its outcome, every decision not to wait (`dewidebug upcoming live`
  logs the raw `playabilityStatus`, so the next report shows the real shape).

Not covered: the waiting lives in the app process (no WorkManager), so a killed process stops it; a signed-out phone
with the anonymous player bot-blocked can only say "could not tell" until it gives up; the player has no page for an
item that never started, so "starts soon" shows on rows, the toast and the strip.

## The tag is the same everywhere and kept true (2026-11-06, ADR 132)

One registry (`LiveStates`: upcoming, live, ended by video id) and one rule (`liveTagOf(kind, state)`) decide what an
item says; the registry beats the kind saved on the item because it is newer.

| Surface | Reads the tag through |
|---|---|
| Every row (lists, queue, search, channel and group pages, history, Ask cards) | `MediaItemRow` → `liveTagFor` |
| Player header, full-screen video title, "Up next" rows, mini player | `LiveBadge` |
| Player facts card ("Kind") and the Details list | `liveTagFor` |
| Media notification ("🔴 LIVE · artist") | `PlaybackContext.live`, pushed by `startActiveModes` |
| New-uploads and group-news notifications | `LiveNoticeLabels` |
| Sort-and-filter sheet, Kind row: "🔴 Live now" | `ItemFilters.accepts(…, liveNow)` |
| All subscriptions: each row's latest-upload line (2026-11-06, the coordinator's call; Dewi delegated it) | `LiveBadge` on the row's latest item |

- **Labels:** "🔴 LIVE", "🔴 STARTS SOON" / "🔴 STARTS 20:30", "⏺️ WAS LIVE" (grey).
- **A stream that has ended** is `MediaContentKind.WAS_LIVE`: an ordinary video (speed and silence cutting allowed). A
  resolution says so when YouTube calls it live content but offers no live segments; `MediaContentKind.afterSeeing`
  moves a saved LIVE item to WAS_LIVE (and back) and `adoptFacts`/`learnFacts` save it.
- **Learned** on every resolve and every live check. **Kept true** by `LiveRefresher`: items tagged live or starting soon
  that are on screen or queued are re-asked through the polite gate every 5 minutes (at most 6 per cycle, none within 4
  minutes of their last answer, backing off to 80 minutes while nothing answers). Items that are neither shown nor queued
  are never polled.
- **Logs** (`[live]`): each registry change with was and now, each refresh cycle, each answer.

Not covered: an item that came from channel RSS and has never been looked up says nothing (no flag in the feed, and
polling every untagged item would be new traffic); playlists, history and the feed cache are corrected on screen, not
rewritten.

**The registry survives a restart** (2026-11-06): the upcoming and live entries are saved to `live-states.json`
(`FileLiveStatesStore`, written on every change) and restored at start, so "🔴 Starts soon" and the refresher's interest
are still there after a process kill. Ended entries are not saved (the item's own `WAS_LIVE` kind says it). One retention
rule, `LiveStates.keeps`, serves both pruning and restoring: a live entry is kept 12 h after it was last seen, an upcoming
one 48 h after its scheduled start (12 h after last seen when no start time is known). Before, an upcoming stream was
dropped 12 h after it was last seen even when it was scheduled for tomorrow. The report has a `live.*` block:
`live.count` (held by phase), `live.restoredAtStart` and `live.entries` (up to 20 upcoming or live, with start time and
minutes since last seen). Covered by `LiveStatesPersistenceTest` (the save/restore round trip, the twelve-hour and two-day age rules, an unreadable file, the report block); this line said "Tests owed" until 2026-11-14.
