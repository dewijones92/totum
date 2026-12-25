---
title: One seam for notification and intent identity, one for feed dates, validated podcast refreshes, one state for a Pi too old, an honest morning job and a Pi banner that is not always on
kind: adr
status: accepted
updated: 2026-12-25
---

# 240. One seam for notification and intent identity, one for feed dates, validated podcast refreshes, one state for a Pi too old, an honest morning job and a Pi banner that is not always on

- Status: Accepted
- Date: 2026-12-12 (wave F, pack F5; the number is the pack's working number and the orchestrator renumbers if it clashes)
- Extends: [ADR 235](0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md)
  (the version banner and the phone inbox), [ADR 237](0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md)
  (`FeedDates`), [ADR 238](0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md)
  (`LogOnChange`), [ADR 226](0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md)
  (the Cancel button's intent)
- Source: the Fable ideas pass of 11 Dec 2026 (`~/claude-tasks/wave-f-ideas.md`, items 14 and 15) and four findings from waves E and F
  checked on the emulator. Every shape below is the builder's call, recorded so it can be changed; none is a decision of Dewi's.

## 1. One seam for notification and PendingIntent identity (`NoticeKey`)

### Context

Seven places made a notification id or a `PendingIntent` request code from a hash, each with its own mask: the running download's
Cancel button and its notification (`& 0xFFFF`), the Pi-side notices (a hash of the title), group news and the live notice (the
whole 32-bit hash), the notification buttons that queue an item (`FLAG_UPDATE_CURRENT`, a hash of the ids) and the daily alarms
(`(hash & 0xFFFF) * 16 + slot`, which also made the question, set and reminder notification ids). Two items whose ids hash alike
share one `PendingIntent` (extras are not part of intent equality), so a button fires with another item's extras, or one
notification replaces another. On the 3 Dec 2026 dump 10 of 773 download ids shared a 16-bit bucket. No clash had been seen.

### Decision

- **`NoticeKey(kind, key)`** (`app/.../notifications/NoticeKey.kt`) is the one identity. `NoticeKind` names each kind with its own
  slug and its own number (`7_900_001` upwards; explicit, not the enum's ordinal, because the alarm's `PendingIntent`s outlive a
  process and must not renumber if the enum is reordered).
- **A notification is posted under a tag.** `NotificationManager.notify(tag, id, n)` takes the tag `<slug>:<key>` and the kind's
  number, so the system tells two items apart by the whole item id and no hash is involved. `NoticeKey.post` and `clear` are the
  two extension functions every site uses (on `NotificationManagerCompat` and on `NotificationManager`).
- **A `PendingIntent` is made unique by the intent's identifier** (`Intent.setIdentifier`, API 29, part of
  `Intent.filterEquals`, which is what `PendingIntent` matches on): `totum-notice://<slug>/<the key, URL-encoded>`, with the
  kind's number as the request code. `NoticeKey.identify(intent)` is the one call. **The identifier, not the data URI** the
  Fable idea and the old todo named, because group news and the live notice already carry the video's URL as the intent's data and
  the deep link must not change; the identifier does the same job for every site, so one mechanism serves all seven. A list of
  ids (the queue buttons on the progress notification) is one key (`NoticeKey.of`), each id encoded and joined by `|`, so a list
  of `a,b` is never the list `a` and `b`.
- **Moved:** `DownloadCancelReceiver.cancelIntent`, `RunningDownloadNotifications`, `HomeNotifications`, `GroupNewsWiring`,
  `LiveNotifier`, `ItemActionReceiver.intent`, and the daily alarms (`DailyAlarmReceiver.pending`, `RingActivity.pending`,
  `QuestionActivity.pending` and the question, set and reminder notices; `DailyAlarmReceiver.requestCode` is gone). Fixed numbers
  for one-off notices (the progress notice, the board, the ring service) are not hashes and are left.
- **Ids of notices already showing change once, on update.** Two consequences, handled:
  - an **ongoing** notice posted under the old numbering (a running download's row, a Pi upload) would never be cancelled, because
    nothing knows its old number any more and an ongoing notice cannot be swiped. `LegacyNotices.sweepOnce` runs once per process
    from the first running-download or upload post and cancels a notice only when it has no tag, is ongoing, is on the downloads
    channel and its number is in one of the two old ranges (the old ranges overlapped a few fixed numbers, so the channel and
    ongoing tests are what keep it from touching anything else). It logs how many it cleared.
  - a **daily alarm** scheduled with the old `PendingIntent` stays in the `AlarmManager` until it fires. `ACTION_MY_PACKAGE_REPLACED`
    re-ticks every alarm, which schedules the new one; the old one fires once at the same time and is a second `Tick` for a
    state machine that already moved on, so it does nothing. Not seen on a phone.

### At the scale of the newest state dump

A key is a string and a URL-encode, made when a notification is built. Nothing runs per playback tick or per queue row.

## Consequences (section 1)

- Seams reused: `DownloadNotifications.CHANNEL_ID` (the clean-up's channel test), the existing `PendingIntent` flags. Seam made:
  `NoticeKey` / `NoticeKind` / `LegacyNotices`.
- Test: `NoticeKeyTest` (9): two ids whose old 16-bit slice collides get distinct tags and identities; a list is one key in order;
  an id with slashes, queries and percents stays distinct; every kind has its own slug and number; the clean-up recognises an old
  ongoing downloads notice and nothing else. `DailyAlarmDeviceTest` (instrumented) finds the question notice by tag and number.
  The `PendingIntent` identity itself (`filterEquals`) needs a device and is not unit tested.

## 2. Podcast refreshes ask "has it changed?" and fetch chapter files only when they are new

### Context

`refresh()` re-fetched and re-parsed every subscribed feed in full, every time, and fetched the Podcasting 2.0 chapter file of
each of the newest 30 episodes of every feed that links one, each time. On Dewi's 1,623 subscriptions most feeds have not changed
between two refreshes. Nothing was sent to let a server say so.

### Decision

- **The one HTTP text port learns one more question.** `HttpTextFetcher.fetchIfChanged(url, known: FeedValidators)` returns the
  sealed `ConditionalFetch` (`Changed(body, validators)`, `NotModified`, `Failed(failure)`). It is a default method on the
  `fun interface`, so every lambda fake and every wrapper keeps compiling; a fetcher that cannot ask answers with the whole
  document and no validators, so the caller needs no second path. `OkHttpTextFetcher` sends `If-None-Match` and
  `If-Modified-Since` from the validators it holds, reads `ETag` and `Last-Modified` from a 200, and `fetch` is now written on top
  of it (one request path). `TimedCacheFetcher` keeps serving what it caches (the BBC API) and passes everything else through.
- **A 304 means nothing new.** `refreshFeed` leaves the stored feed and episodes exactly as they were, counts the feed under
  `updated` (it was checked and is current), counts `podcast.feedsNotModified`, and logs it with the feed
  (`feed "<title>" not modified (HTTP 304 to etag=… lastModified=…), nothing new: <url>`). The summary line now reads
  `refreshed N feed(s): U updated (K not modified), F failed`.
- **What is kept, and where.** `SubscriptionStore.saveSource(subscription, items, sync: FeedSync)` takes the validators, the
  parser generation and, per episode, the chapter file its chapters came from; `feedSync(id)` and `knownChapters(id)` read them
  back. **Room schema 31 to 32**: `podcast_feeds.etag`, `.lastModified`, `.syncGeneration` and `podcast_episodes.chaptersUrl`
  (four nullable columns, `MIGRATION_31_32`, `RollBack.kt` updated). `@Upsert` replaces the whole row, so a save with no sync
  clears the old one (a backup restore): the next refresh then reads in full, which is the safe direction.
- **A better parser invalidates the validators.** `DefaultPodcastRepository.PARSE_GENERATION` (1) is stored with them; a feed whose
  stored generation differs is fetched without validators once and re-stamped. Without this a feed that never changes would keep
  the reading an older build gave it for ever: ADR 237's date parser would never have reached the feeds it fixed. **Bump the
  number whenever `RssParser`, `IblEpisodesParser`, `ArchiveItemParser` or `toMediaSource` start reading more of a feed.**
- **Chapter files are fetched for a new episode or a changed address only.** An episode whose stored chapters came from the same
  address is reused (`KnownChapters`). The address is recorded only after a successful fetch, so a failure is tried again next
  refresh. The cap of 30 now counts fetches: an episode pushed past it by a newer one **keeps** the chapters it had (it lost them
  before, because the old code only looked at the newest 30 and returned nothing for the rest). One line per feed:
  `chapter files: N fetched, N reused, N failed, N not fetched past the newest 30 [feed … refresh]`.
- **Not conditional:** a subscribe and a preview send no validators (there are none), so they cannot be answered 304.

### At the scale of the newest state dump

1,623 subscriptions: a refresh in which most feeds answer 304 costs one small request each and no parse, no Room write and no
chapter fetch. `knownChapters` is read only for a feed that answered with a body, and `feedSync` is one row.

## Consequences (section 2)

- Seams reused: `HttpTextFetcher` (the one port), `SubscriptionStore`, `Diag`, `Vitals`. Seams made: `ConditionalFetch` and
  `FeedValidators` (`data/net`), `FeedSync` and `KnownChapters` (`data/subscription`).
- **Schema 31 to 32.** The whole `:core:database` instrumented suite must be run (rule in `docs/how-to/room-schema.md`).
  Version 32 may clash with another pack's bump; the orchestrator renumbers at merge.
- Tests: `ConditionalPodcastRefreshTest` (11, seen failing on the old code first: 10 of 11 red), `OkHttpTextFetcherTest` (6);
  instrumented, not run: `FeedSyncStorageTest` (6) and `RoomSubscriptionStoreTest` already cover the unchanged paths.
- Not done: a feed that answers 200 with an unchanged body still re-parses and re-saves. Comparing a body hash would skip that;
  not built because the validators already cover the servers that support them.

## 3. FeedDates is the one machine-date parser

### Context

ADR 237 made `FeedDates` the tolerant reader for podcast dates, with `RssParser` its only caller. Five other places still parsed
a date their own way: `ChannelFeedParser` (`Instant.parse`, which refuses `+0100`), `PlayerResponseParser`
(`OffsetDateTime.parse`: refuses `-0700` and a date alone, so a microformat `publishDate` of `2026-12-08` gave a null
`publishedAt` while `publishedOn` carried the day), `IblEpisodesParser`, `ProwlarrJson` and `PhotosPickerApi`.

### Decision

- `FeedDates` moves to **`:lib:common`** (package `com.dewijones92.totum.common`), because `:lib:innertube` depends on
  `:lib:common` and not on `:core:data`. All five callers use `FeedDates.parse`.
- **A behaviour change, on purpose:** a date alone is read as midnight UTC everywhere (it already was for podcasts). The visible
  case is a YouTube player response whose microformat `publishDate` has no time: `publishedAt` is now that midnight where it
  was null. A `+0100` channel stamp and a `-0700` microformat stamp now read where they gave null.
- Left, and reported: `cli/.../jellyfin/JellyfinProgressSync.kt:121` (`Instant.parse` on a Jellyfin timestamp, the Pi's `:cli`).

### Consequences (section 3)

- Seams reused: `FeedDates` (moved, not copied). Tests: `FeedDatesTest` (`:lib:common`, 4), `MachineDatesTest` (`:core:data`, one
  per moved parser), `TheWatchPageDatesTheVideoTest` (microformat stamp). The `+0100` channel stamp and the `-0700`
  microformat stamp were seen failing on the old code first; the iPlayer, Prowlarr and Photos tests passed on the old code (a
  current JDK's `Instant.parse` already takes an offset) and are guards.

## 4. The three hand-rolled "same as last time" checks use LogOnChange

`TargetsRepository.lastSummary`, `AlarmBoardService.lastLogged` and `JudgedNetworkHealth.lastLogged` each say a line through
`LogOnChange` ([ADR 238](0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md))
with the same text on a change. The one addition is `LogOnChange`'s own "unchanged: seen N more time(s)" line, at most every 30
minutes per key. `LogOnChange.lastSignature(key)` was added because the network line names the quality before the change.
Tests: `AlarmBoardLogTest`, a guard each in `TargetsRepositoryTest` and `JudgedNetworkHealthTest`, `LogOnChangeTest`. Left:
`SpeakerVolume.lastLogged` in the Pi's `:cli`.

## 5. The morning job aims at 07:30 in the device's zone

`MorningWorker.untilMorning` and `untilNextMorningAfterARun` took a `LocalDateTime` and returned the wall-clock gap, which
WorkManager waits in real time, so the job fired at 08:30 on the spring night and 06:30 on the autumn one
([the todo](../todos/morning-job-an-hour-off-when-the-clocks-change.md)). They take a `ZonedDateTime` now: 07:30 on a local date
in the zone, then the gap between the two instants. Each arming logs the local time it aims at
(`morning job aimed after a run: 07:30 in Europe/London, so it fires at … [now= delay=]`).

- Tests: `MorningWorkerTest` has both Europe/London change dates for a re-arm and for a first run, and one armed inside the
  repeated hour; the three change-night tests were seen failing first (`08:30` and `06:30`).
- **Amended 2026-12-24:** re-arming asked for an initial delay, which WorkManager counts only before a periodic job's first
  run; after it the next run is the last one plus the interval, so a job that ran late stayed late. `PeriodicJob.rearm` now
  sets [`setNextScheduleTimeOverride`](https://developer.android.com/reference/androidx/work/PeriodicWorkRequest.Builder),
  which overrides the interval for the one next run and may be called while the job runs. `RearmedJobTest` (a device) checks
  the time WorkManager itself reports. A morning job already late is right again after its next run.
- Not seen on a phone. A zone whose clocks change at 07:30 would have that morning's 07:30 moved by `ZonedDateTime`'s gap rule.

## 6. One state for "the Pi is too old"

### Context

On 12 Dec 2026 a phone newer than its Pi called `GET /inbox` and got 404 `{"error":"no such route: GET /inbox"}`.
`HomePiCall` already turned that into "⚠️ The home server needs updating for this", but `PhoneInboxSync` threw the word away: New
from my phones showed "📭 Nothing new" and the send picker said "did not answer".

### Decision

- **`HomeAnswer.No.piTooOld`**, set by `HomePiCall` when the Pi's error starts with `no such route` (`HomePiCall.isUnknownRoute`
  is the one test), and **`PiReach`** (`REACHED`, `TOO_OLD`, `NO_ANSWER`, `NOT_SET_UP`) is the one state both screens read
  (`PiReach.of(answer)`). `InboxPoll.reach` and `PhoneInboxSync.reach` (a `StateFlow`) carry it.
- New from my phones shows the "⚠️ needs updating" line (`inbox_pi_too_old`) instead of "📭 Nothing new" when the last poll said
  `TOO_OLD` (`newFromPhonesNotice`, pure). The send picker shows `send_picker_needs_updating` for `TOO_OLD` and keeps the
  "did not answer" text for the other two. Both log the state they show (`dewidebug`).
- Not changed: "📭 Nothing new" is still shown when the Pi did not answer at all (`NO_ANSWER`); that is a separate honesty gap,
  reported.
- Tests: `PhoneInboxSyncTest` (+2; the too-old one failed first with `NO_ANSWER`), `HomePiCallTest` (+3, a real
  `MockWebServer` 404), `NewFromPhonesNoticeTest` (4). The two Compose screens were compiled, not looked at.

## 7. HomePiCall builds the request off the caller's thread

"Check now" stalled the main thread 1,062 ms in `okhttp3.internal.idn.Punycode.requiresEncode`. The cause: every client built
`Request.Builder().url("$base/…")` itself, on the caller's dispatcher (the main one, from the New page), and only then handed it to
`HomePiCall.call`, whose `withContext(Dispatchers.IO)` came too late. `HomePiCall.call` takes `request: () -> Request.Builder`
and builds it inside `withContext(Dispatchers.IO)`; the parameter is no longer a built `Request.Builder`, so a caller cannot
build one on its own thread by mistake (compile-time). All seven clients moved: `PhoneInboxClient`, `TargetsClient`,
`JellyfinClient`, `HomeJobsClient`, `AskService`, `AiJobs`, `PreSummaries`. The other `Request.Builder().url(...)` sites in
`app` and `:core:data` that do not go through `HomePiCall` were checked: they are inside `withContext(Dispatchers.IO)` already
(`OkHttpTextFetcher`, torrent, download and Prowlarr code) or run on the Pi.

- Test: `HomePiCallTest` runs the call from a single named thread and asserts the lambda ran on a `DefaultDispatcher-worker`
  thread. **Not seen failing first**: the old signature took a built `Request.Builder`, so the question could not be asked of it;
  the new signature makes the old shape impossible instead. The 1,062 ms is a first-use cost (class load of okhttp's IDN
  tables); it is moved, not removed.

## 8. The Pi version banner waits for ten releases, or a route the Pi does not know

ADR 235 set `MAX_RELEASES_APART = 1`, which showed the banner for any Pi not redeployed within the hour. `PiVersionCheck.judge`
now returns the banner at **`BANNER_AT_RELEASES_APART = 10`** or more releases apart (or a different release line), and also
whenever **a phone call got "no such route"** from the Pi: `HomePiCall` records the route in `PiRouteMisses`
(one process-wide list, `PiRouteMisses.process`, held by `HomeStatus` and cleared when the Pi's version changes) and
`judge(phone, pi, routesMissed)` words it ("⚠️ The home server needs updating: it does not know GET /inbox (the Pi runs Totum …,
this phone runs …)"). The decision is logged on every change with both versions and the count of routes the Pi did not know
(`Pi version check: phone=… pi=… routesNotKnownByPi=N -> banner|no banner (reason)`). The banner and the New screen therefore
agree: the first call that fails for an old Pi raises both.

- **Claude's call:** the number 10 (the brief's), `PiRouteMisses` as a process-wide default (a `HomeDownloads` parameter
  overrides it in tests), and clearing on a version change (an app restart also clears it).
- Tests: `PiVersionCheckTest` (nine apart quiet, ten loud; a missed route loud with close versions and with no Pi version; the
  reason names the threshold), `PiVersionBannerTest` (the banner through `HomeDownloads`, a miss raising it, a version change
  clearing it, the log line with both versions). The nine-apart and missed-route tests were seen failing first.
- ADR 235's section 1 and its consequence were updated in the same change.

**Amended 2026-12-23: a Pi newer than the phone no longer raises this banner.** Dewi reported "The Pi runs Totum 0.1.1265 but
this phone runs 0.1.1255 (10 releases apart): update the phone" as a bug. Three things were wrong:

- **It was a dead end.** The yellow banner has no button. The red out-of-date banner (ADRs 29 and 130) has the button, but it
  waits for its own check of GitHub, up to 30 minutes later. Since ADR 250 the Pi moves to each new release by itself, so
  the yellow one can come first.
- **It judged by the Pi, not by what the phone can install.** A Pi on a build that is not GitHub's Latest told a phone with
  nothing to install to update.
- **The count was not releases.** The last part of a version is the CI run number, and pull request runs use numbers too:
  from 0.1.1255 to 0.1.1265 there was one newer stable release, not ten.

Now `PiVersionCheck.judge` answers `PhoneBehind` for any newer Pi, and `HomeStatus` tells `AppUpdateCheck.newerBuildSeen` once
per change, which asks GitHub at once unless that release is already known. Only a newer Latest release shows, on the one red
banner, with its button. A newer Pi that lacks a route is not said to need updating either. A Pi that is behind keeps its
yellow banner and the threshold of 10, now named `BANNER_AT_BUILD_NUMBERS_APART`, and its words no longer give a count.

## Amendment, 2026-12-25: every progress notice the last run left is ended, not only the old numbers

`LegacyNotices` knew two old number ranges and ran at the first post. A progress notice cannot be swiped, and one is left standing
whenever the app is closed in the middle of an update, a copy to the Pi or a download: "Sending 40%" with nothing sending.
`endWhatTheLastRunLeftGoing` replaces it. Once per start it ends every ongoing notice on the downloads channel that was posted
before this run began. A copy to the Pi becomes "⏹️ Not sent to 🏠 Pi: Totum was closed part-way", which can be swiped; the
others go, and what goes on posts its own again. Tests: `LeftOverNoticesTest`, `ACopyCutOffByTheAppClosingSaysSoTest`.
