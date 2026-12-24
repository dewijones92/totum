---
title: Every subscription in one list, and every row tinted by pillar
kind: feature
status: shipped
area: subscriptions
updated: 2026-12-24
---

# Every subscription in one list, and every row tinted by pillar

Dewi, 2026-09-24: *"a shared place to see subscriptions across my youtube subs and podcast subs … in
one list … sorted by time desc … color tint background based on type"*. His choices when asked:
**latest upload first**, **a Subscriptions entry in Library**, **the tint on every row**, **peach for a
video, lemon for a podcast** (the brand's own hues; cyan stays "played", tangerine stays "active").

## Library → Subscriptions

One list of every followed show (the podcast store) and every YouTube channel (the account's
subscription list, signed in only), ranked by `latestUploadFirst` in `:core:domain`:

- A source's newest upload is the newest DATED item that `isFrom` it — a podcast by `sourceId`, a
  channel by `sourceId` or by the `UC…` id in the item's `sourceUrl` (account feed items arrive under
  `ytfeed:SUBSCRIPTIONS`, not their channel).
- Items come from stored podcast episodes, the cached account Subscriptions feed
  (`FeedChoice.Account(SUBSCRIPTIONS).cacheKey()`, the key the Videos tab writes), and **each channel's
  own public RSS feed** (below). Newest dated item wins per source.

## Every channel's latest upload (added 2026-09-24, Dewi: "look in to it and test in emulator")

The cached account feed only covers ~45 recent videos, so ~1,560 of 1,600 channels read "no recent
upload". Options measured before building:

| Option | Verdict |
|---|---|
| Page the account Subscriptions feed further | Chronological — only ever finds channels that posted recently; cost grows with how far back you go |
| InnerTube browse per channel | Signed-in, heavy JSON, and a resolve per channel |
| **Public per-channel RSS** `youtube.com/feeds/videos.xml?channel_id=UC…` | **Chosen.** No sign-in, ~5–7 KB gzip, ~45 ms, latest 15 uploads with exact `published` times, title, thumbnail. 304/304 requests at concurrency 8 returned 200 in 4.7 s |

`ChannelLatestUploads` (`:core:data`) checks every channel not checked in the last **6 hours**, 6 at a
time, upserting into `channel_latest_uploads` (Room, v24) in batches of 50 so the list fills as it goes.
A failed fetch or an error page keeps what was known; a channel with no uploads is recorded as
checked. Only one check runs at a time. The list starts a check when opened; **pull to refresh forces
one and refreshes every podcast feed too** (until 2026-09-25 it refreshed only YouTube, a one-pillar
gesture on a two-pillar list; logged as `pull to refresh: shows updated=… failed=…`). With no subscribed
channels a check waits 10 s for them and then logs `no channel check` rather than waiting for ever.
Progress is on the shared progress strip since 2026-12-24 ("Checking channels for their latest upload", "N of M channels"),
so it stays in sight on every tab and has a Cancel; what was checked before a Cancel is kept. A check already running in the
background when the list is opened is put on the strip too, until it ends, and Cancel there stops it: the feeds being read
finish and no more are asked (`ChannelLatestUploads.awaitRunning`, `stopRunning`). A background check while the list has not
been opened stays off the strip.

**The podcast half of that refresh is conditional since 2026-12-12** ([ADR 240](../adr/0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
section 2): each feed's `ETag` and `Last-Modified` are kept (Room v32) and sent back, a feed that answers 304 is left exactly as
it was (`feed "<title>" not modified (HTTP 304 …)`; the summary line counts them: `refreshed N feed(s): U updated (K not
modified), F failed`), and a Podcasting 2.0 chapter file is fetched only for a new episode or one the feed now names at another
address. A feed read by an older parser (`PARSE_GENERATION`) is read in full once. The YouTube channel RSS above is not yet
conditional (it runs through `ChannelLatestUploads`, which keeps its own 6-hour rule). Tests: `ConditionalPodcastRefreshTest`,
`OkHttpTextFetcherTest`, `FeedSyncStorageTest` (instrumented, not run). Not run against a real feed host.

Measured on `totum-api35` (1,600 channels): **41 s, 0 failures, 1,565 with an upload, 35 that have never
uploaded**; reopening within 6 h reports `0 due of 1600`. Network ≈ 1,600 × 6 KB ≈ 10 MB per full check.
The v23→v24 migration was verified by rolling a live DB back to v23 and relaunching.

Diagnostics: `[subs] channel check: N due of M …`, `channel check done: Done(due, skippedFresh,
withUpload, neverUploaded, failed, decodedChars, elapsedMs)` (`decodedChars` is the text parsed, not
bytes on the wire), and up to three `channel check failed <id>: <why>` lines.
- Each row: the source's artwork, its name, and `📅 <age> · <latest title>`, tinted by pillar. Tapping
  opens the source page through the shell (`LocalOpenSource`).
- **The latest-upload line carries the live tag** (2026-11-06): `🔴 LIVE`, `⏺️ WAS LIVE` or `🔴 STARTS 20:30` before the
  line, through the one rule (`LiveBadge`, `liveTagOf`, [ADR 132](../adr/0132-the-live-tag-is-read-from-one-registry-and-kept-true.md)),
  like every row. The coordinator's call; Dewi delegated it. The line is **not** filtered by 🙅 Not for me: it says what
  your own subscription last published, which is a fact, not a suggestion
  ([ADR 128](../adr/0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md)). An upload that came from a
  channel's RSS feed and has never been looked up is stored as an ordinary video, so it learns it is live only when something
  resolves it (the same limit as a group page); the refresher re-asks tagged rows that are on screen.

Diagnostics: `[subs] all subscriptions: shows=N channels=M cachedVideos=K withADatedUpload=D/T
latestStoredAsLiveOrWasLive=L top=[…]`, logged on change only (`L` counts latest uploads whose saved kind says live; the
registry's newer answer shows on screen and in the `[live]` lines).

**A restart, a wall of server errors and a death mid-run (2026-12-22, [ADR 253](../adr/0253-the-channel-check-remembers-failures-across-restarts-stops-at-a-wall-of-server-errors-and-saves-as-it-goes.md)).**
On 22 Dec the process ended four times in eight minutes while the feeds answered 503, and each reopen asked the same 400
channels again (`400 due of 1638 … 0 failed within PT30M skipped`, three times). Now:

- A channel that failed within the 30-minute retry window stays skipped after a restart: failures (kept 7 days, until the
  channel answers) and the time of the last wall are in `files/channel-check-failures.tsv` (`FileChannelCheckMemory`), read and
  written in `Dispatchers.IO`, once per process on read (`remembered from earlier runs (before any restart): …`). A failure or
  wall stamped in the future (a clock that jumped back) counts as expired.
- **Ten answers in a row in 500-599** since the last success stop the run (`channel check stopping early: …`; the rest are
  `notAsked`, `Done.stoppedEarly` says why), and an unforced run in the next 30 minutes asks nothing (`channel check not
  started: the channel feeds answered 10 server errors in a row at …, so nothing is asked until …`). Pull to refresh still
  asks, and still stops at a wall. The polite gate's 429 back-off is deliberately not used: it would hold playback and browse.
- A channel that answered a server error before, and nothing since, is asked in its turn (the stalest first, like any other),
  but its server errors do not count towards a wall (one that only failed for want of a network still counts), so a handful of channels that always answer 503 cannot hold the healthy ones back run after run. (Until the
  second review it was also sorted after every other due channel, which kept it out of every automatic 400 slice while more than
  400 were stale; that was dropped.)
- Any channel answering during a run that has not met a wall ends the last wall, so a pull to refresh that gets answers is not
  followed by a held check.
- While a wall holds the check the page says so in place of the progress line: `⚠️ Channel check paused: YouTube's channel
  feeds kept answering with server errors at <time>, so channels are checked again after <time>. Pull to refresh to try now.`
  (`ChannelLatestUploads.showHeld`, which drops the line by itself at the second time; looked at once on the emulator with a planted wall record; no test draws it).
- Rows and failures are saved every 5 s or 50 rows, not only every 50 successes, so a death loses about the last 5 s of work.
- Every 30 s of a run: `channel check progress: N of M done in Ts (failed=, of them server errors=, server errors in a row now=,
  saved so far=), memory: heapUsed= heapMax= nativeHeap= systemAvail= lowMemory=`; the done line carries the memory too, and how
  many server errors came from channels that answered one before.

Whether the check had anything to do with the deaths is not known; ADR 252's exit record is what will say. Tests:
`ChannelCheckSurvivesRestartsTest` (19; which were seen red first, and against what, is in ADR 253),
`FileChannelCheckMemoryTest` (3). (This said 11 until CodeRabbit's review of PR #85; it was 14 by then.) Since that review a
row's checked time is when its feed was asked, a remembered pause is over after a restart once any channel answered after it, a
forced pull that gets no answer leaves the paused line up, failures over 7 days old are forgotten in a long-lived process too,
and no more than six requests are out while a save is slow.

The counts in the section above are stale and were not re-measured: since ADR 51 and ADR 238 the check runs through the one
polite gate on the background lane (4 in flight, half the slots for background work), not 6 at a time.

## The pillar tint

`pillarRowTint(pillar)` — `primaryContainer` (peach) for a video, `tertiaryContainer` (lemon) for a
podcast, luminance-aware alphas — is painted by `MediaItemRow` UNDER its existing `tint`, so a played
row is pillar wash + cyan and an unread notification row still stands out (its peach is 35% against
the video wash's 14%). The first lemon alpha (30%) moved the blue channel by 0.21 in the pixels and was
cut to 18%.

## Second review (2026-09-24), fixed

- The ranking ran on the main thread and re-filtered every item per source (≈1,600 channels × a few
  thousand items). Now one grouped pass (`newestBy` source id and `UC…` id), `flowOn(Default)`.
- The cached feed was read once per ACTIVITY (the view model is activity-scoped); now it is re-read
  each time the list is opened (a cold `flow {}` under `WhileSubscribed`). Pinned by a test that fails
  on a read-once version.
- **One function paints a row's background**: `rowTint(pillar, playState, unread)` = pillar wash with at
  most one state wash over it. Unread moved from `primaryContainer` (the same colour as the video
  wash) to `primary` at 15%, and the pixel test now pins cyan over the peach wash, unread standing
  clear of read, and an upper bound on each pillar wash on its own.
- A loading state instead of flashing "No subscriptions yet"; system Back inside Library's sub-screens
  returns to Library instead of leaving the app.

## Found on the way

**Every channel avatar was being dropped.** YouTube sends them protocol-relative (`//yt3.ggpht.com/…`),
which `HttpUrl.parse` rejects, so all 1,600 channels had none — invisible until this list tried to show
them. `SubscriptionsResponseParser` now prefixes `https:`; the reload logs
`account channels=N withAvatar=M`, which read `1600/1600` on the emulator after the fix.

## Tests

`SourceActivityTest` (ranking), `AllSubscriptionsViewModelTest` (both pillars merged, the right cache
key), `AllSubscriptionsListTest` (instrumented: both listed, tap opens, and the live tag from the registry, from the saved kind,
for an ended stream and not on an ordinary upload; written 2026-11-06, not yet run on a device), `PlayedRowIsTintedTest`
(pixels: each pillar's wash, and cyan on top, both themes), `SubscriptionsResponseParserTest`
(protocol-relative avatar — red on the old parse).
