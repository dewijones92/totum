---
title: Automatic downloads start when fetching becomes allowed, a podcast date is read in any common shape, and a target says when it cannot reach its source
kind: adr
status: accepted
updated: 2026-12-11
---

# 237. Automatic downloads start when fetching becomes allowed, a podcast date is read in any common shape, and a target says when it cannot reach its source

- Status: Accepted
- Date: 2026-12-11 (wave F, pack F1; the number is the pack's working number and the orchestrator renumbers if it clashes)
- Extends: [ADR 227](0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md) (one network health), [ADR 155](0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md) (a target says why it could not play), [ADR 156](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) (the Pi casts with the phone's own code), [ADR 120](0120-a-flight-recorder-and-reasons-for-every-pause.md) (a reason for every pause and cast drop)

Three bugs from the 11 Dec 2026 ideas pass (items 2, 9 and 4 of `wave-f-ideas.md`). Dewi gave no shape for any of them; every
default below is the builder's call, recorded so it can be changed.

## 1. Automatic downloads start when fetching becomes allowed

### Context

`QueueAutoDownloader.start()` ran a pass when the queue, a group choice or the streaming hold changed. `pass()` returns at once
when `refused()` (automatic downloads off, or Wi-Fi only on a metered network). Nothing ran a pass when the answer to `refused()`
changed, so a queue built on mobile data sat undownloaded after the phone joined Wi-Fi, and after Wi-Fi only was switched off,
until the queue next changed. The refusal lines appear in five state dumps and "fetching is allowed again" was only ever logged
at the next queue change.

### Decision

- **`FetchWindow(enabled, wifiOnly, metered)`** (`:app`, `queue/`) is the three inputs of the rule as one value, and
  `FetchWindow.networkAllows(wifiOnly, metered)` is the ONE definition of the Wi-Fi-only rule: `autoDownloadAllowedOn` (which the
  downloader's gate and the queue screen's summary both read) now calls it, so the reason the screen gives for "nothing is
  downloading" cannot differ from the reason the downloader gave for not starting.
- **A distinct flow joins the downloader's `combine`.** `fetchWindow` is built in `AppContainer` from `networkHealth.changes()` (the
  `metered` bit, `distinctUntilChanged`) and `appPreferences.settings` (the two settings, `distinctUntilChanged`), and the whole
  `FetchWindow` is `distinctUntilChanged` too, so it emits only when one of the three inputs changes. The 15-second recheck of
  the network health and every unrelated setting change emit nothing here. A pass therefore starts the moment fetching becomes
  allowed, and, because `collectLatest` cancels a pass in flight, the moment it stops being allowed (the next `refused()` says why).
- **The reason is logged with the inputs.** On a change the downloader says `fetching became allowed: <why> [enabled= wifiOnly=
  metered=, before: ...]; running a pass over the queue` (why is one of: automatic downloads were switched on, Wi-Fi only was
  switched off, the phone joined an unmetered network) or `fetching is no longer allowed: <why> [...]`, and says once at the start
  what the first look found.
- The downloader keeps its two lambdas (`isEnabled`, `isAllowedOnThisNetwork`) for the gate read before every fetch: the window
  decides WHEN to run a pass, the lambdas decide WHETHER each fetch may start, both from the one rule.

### At the scale of the newest state dump

About 6,700 queue rows and 900 downloads. A window change costs one pass, which is what any queue edit already costs: one read of
the download states, one walk of the queue in which a finished or skipped item is a map lookup, and the existing summary line
(6,164 finished items are one line). It is not per item and not per tick. A phone that flaps between Wi-Fi and mobile data
restarts one pass per flap, each cancelling the last (`collectLatest`); the downloads themselves live in the download manager and
are not cancelled. Not measured on a device.

## 2. One tolerant date parser for a feed

### Context

`RssParser` read `pubDate` with `DateTimeFormatter.RFC_1123_DATE_TIME` only. Run against JDK 21: `GMT`, `+0000`, a one-digit
day and a missing weekday parse; `EST`, `PDT`, `UT`, `UTC`, `Z`, a weekday that does not match the date, a full weekday or month
name, `+01:00`, an ISO-8601 date and a double space gave null, and a two-digit year parsed as the year 26. A null date sorts the
episode last (`NULLS LAST`), so `Tue, 08 Dec 2026 06:00:00 EST` became an undated episode at the bottom of its show.

### Decision

- **`FeedDates.parse(text): Instant?`** (`:core:data`, `data/rss/`) is the one parser, used by `RssParser`. It was checked first
  that none existed: the other date readers are for other formats (`ChannelFeedParser` and `PlayerResponseParser` read a
  YouTube ISO offset date, `WatchNextParser` an English display date, `PublishedAtJson` yt-dlp's `YYYYMMDD`, `PublishedAge` a
  relative "3 days ago", `IblEpisodesParser`, `ProwlarrJson` and `PhotosPickerApi` an `Instant.parse` of a machine date); nothing
  in `:lib:common` or the Pi's `:cli` reads a feed date. Those machine-date readers could use it too; they are left alone
  (nothing was reported and a merge never waits on a refactor nobody asked for).
- **What it reads.** An RFC 822 / 2822 date with: any weekday or none (it is ignored, so a wrong one cannot lose the date), full or
  abbreviated English month names (`Sept` too), a one- or two-digit day, optional seconds and fractional seconds, any run of
  spaces or tabs, a trailing `(comment)`, and a zone that is `Z`, `GMT`, `UT`, `UTC`, `+hhmm`, `+hh:mm`, `+h`, `GMT+h`, or one of
  the zone names real feeds use: `EST EDT CST CDT MST MDT PST PDT AKST AKDT HST BST WET WEST CET CEST EET EEST JST AEST AEDT NZST
  NZDT` (the RFC 822 table, which it lists for the US only, plus the others feeds send). Failing that, an ISO-8601 date: with
  an offset (`+01:00` or `+0100`), a `Z`, a space for the `T`, no zone, or a date alone.
- **A two-digit year** is read in RFC 2822's window: 00 to 49 are 20xx, 50 to 99 are 19xx; three digits are 19xx.
- **Guessed, and said so here:** a date with no zone (an ISO `2026-12-08 06:00:00`, or an RFC date that ends at the time) is read as
  UTC. It is wrong by at most the publisher's offset and the day is almost always right, which is better than an undated row.
- **Not guessed:** a zone name that is not in the table (`IST` is India, Ireland or Israel; `CST` is read as the US one the RFC
  names), an impossible date (31 February, hour 25), and anything that is not a date give null, so the episode stays undated and
  the log names the text.
- **Logged once per feed.** `RssParser` counts the items whose `pubDate` text is present and unreadable and says one line per feed
  per process: `dewidebug feed "<title>": 3 of 40 episode date(s) could not be read; the first was "<text>"`, and counts
  `rss.feedsWithUnreadableDates` in `Vitals`. Parsing the same feed again says nothing; a feed whose dates all read, or whose items
  carry none, says nothing.

### At the scale of the newest state dump

One podcast is subscribed today, so no episode list approaches the queue's size. The parser is two regexes and one
`LocalDateTime` per item; a feed of a thousand episodes costs less than the XML parse that precedes it.

## 3. A target says when it cannot reach its source

### Context

[`pi-target-silent-when-source-unreachable`](../todos/pi-target-silent-when-source-unreachable.md) (high): a Pi target given a
source its server could not reach said `playing = true` with no problem, position stuck at 0, and the queue never moved on. The
Pi's own log had the cause (`could not look for a picture; sound only: SocketTimeoutException: Connect timed out`, then ffmpeg
`Error opening input ... Connection timed out`). `CastStreamServer.Session.pickVideo` caught the `IOException`, carried on as
sound only, and the sound path then failed inside ffmpeg without reporting back; ffmpeg's failure to open its input produced an
empty stream that the processed-audio code ended normally.

### Decision

- **Only a failure to connect is "unreachable".** `SourceReach.unreachable(url, cause)` (`:core:cast`) says so for an
  `UnknownHostException`, a `NoRouteToHostException`, a `ConnectException` (refused, timed out, network unreachable) and a
  `SocketTimeoutException` whose message says connect. A read timeout, a non-206 answer, a 404 and every other `IOException` are
  NOT: a source that answers is reachable, however slow or unhelpful.
- **The connect timeout is the one `Upstream` already uses, 20 seconds** (`Upstream.TIMEOUT_MS`, read by every upstream fetch in
  the cast server), not a new number. A slow-but-reachable source connects inside it and is never refused; a source that
  does not accept a connection in 20 seconds is, in the field, a firewall or a host that is down. 20 s is also well inside the
  TV's own patience for a first manifest, so the problem reaches the phone while the item is still "loading".
- **A picture probe that cannot connect, for a picture and sound that come from the same address, is the item failing.**
  `pickVideo` rethrows a `SourceUnreachable` (the picture probe's `IOException` made typed, naming `host:port` only, never the
  rest of the address, so an API key in a query string is not in the line or the notice); the server answers the TV 502 and
  remembers the verdict for the session so that the TV's retries do not each wait another 20 seconds. If the sound comes from
  somewhere else (a YouTube video with its own audio stream), a picture host that is unreachable still leaves the sound, and the
  log line says so: that case is unchanged ("sound only when the picture probe fails" is kept for a source that has other
  sound).
- **An ffmpeg input failure carries to the same place.** `ProcessedSound` keeps the tail of the decoder's stderr, and when a run
  produced no frame at all and the decoder exited non-zero, `FfmpegAudioEngine.transcode` throws
  `SourceUnreachable(host:port, "ffmpeg could not read it (<its own last line>)")` instead of ending an empty stream. A run that
  produced nothing and ffmpeg exited 0 (a seek past the end) is still a quiet end. A failure part-way through a run is not
  covered (a decoder killed mid-stream is not an input failure).
- **One seam for telling the user.** `CastFailures` already told the TV's port after three failures in a minute, once per item
  (`told`). `CastFailures.unreachable` is the same gate with no threshold: unreachable is not a flaky read, so the first one is
  told, once, and `worked` clears it. `CastTvPort.sourceUnreachable(mediaId, reason)` defaults to `failed` so the phone's own
  cast session, which has no per-item player to end, shows it as it already shows a TV that could not start (the same strip).
- **The Pi ends the item as failed, so the queue moves on.** `PiCastTvs.sourceUnreachable` sets the TV's notice (`❌ <TV> could
  not play it: <reason>`) and calls the `PiCastTv` handler of the player the item was sent to. `ChromecastPlayer` keeps the reason
  as `failure`, stops the TV, and ends the item with `onEnded(failed = true)` on its own thread; the deck's existing
  `ended(failed)` sets `problem` to `❌ Couldn't play <title>: <reason>`, never repeats a failed item (ADR 155), and starts the next.
  The phone shows `TargetState.problem` on the target's chip as it shows every other refusal (ADR 155). A report for an item that
  is no longer the loaded one is ignored and logged.
- **Not covered, said plainly.** An audio-only item whose host never answers (ffmpeg's own connect has no timeout short of the
  OS's, about two minutes) is still found by the 45-second wait for the first segment, which is an ordinary failure counted by the
  threshold of three, not an unreachable one. Nothing stops a target from working down a long queue of items from a host that is
  down at 20 seconds each (one item per 20 s; a 1,548-entry target queue would take hours); the deck has no
  "several failures in a row" brake, which is a decision for Dewi.

### At the scale of the newest state dump

The target queues in the dump hold between 8 and about 1,550 entries. The change touches one item at a time: the item being started.
The deck is not read or written in bulk. The cost of a down host is the one noted above.

## Consequences

- Seams reused: `NetworkHealth` and `AppPreferences.settings` (1), `RssParser` and `Diag`/`Vitals` (2), `CastFailures`' told-once gate, `CastTvPort`,
  `PiCastTv.notice`, the deck's `ended(failed)` and `TroubleWords`, and `Upstream.TIMEOUT_MS` (3). Seams made: `FetchWindow`,
  `FeedDates`, `SourceUnreachable` / `SourceReach` with `CastTvPort.sourceUnreachable`.
- Tests: `QueueAutoDownloaderTest` (5 new), `FetchWindowTest` (4), `RssParserTest` (13 new), `CastSourceUnreachableTest` (8), `CastFailuresTest` (2 new),
  `PiCastTvsTest` (2 new), `ChromecastPlayerTest` (1 new), `FfmpegAudioEngineTest` (2 new, real ffmpeg). Nothing was run on a
  device, a TV or the Pi.
