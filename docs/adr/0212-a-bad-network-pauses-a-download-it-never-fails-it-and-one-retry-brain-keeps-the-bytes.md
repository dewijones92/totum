---
title: A bad network pauses a download and never fails it, and one retry brain keeps the bytes
kind: adr
status: accepted
updated: 2026-12-26
---

# 212. A bad network pauses a download and never fails it, and one retry brain keeps the bytes

- Status: Accepted
- Date: 2026-12-04
- Amends: [ADR 103](0103-a-torrent-holds-its-place-and-downloads-retry-themselves.md) (the retry ladder),
  [ADR 189](0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md) (the bridge owns the options)

## Context

Dewi, 3 Dec 2026, on a train, build 0.1.1026: *"lots of failed downloads etc etc today. is the whole [app] resilient
against poor network?"*, *"download failed as I am on bad connection??? how to improve on bad connections??"*, and rows
stuck on "⬇️ Web → 📱 Phone · starting…". The reports and the code gave these causes:

- **Two retry brains.** `TransientRetries` in the download manager and a second "retry N of 3" loop in
  `QueueAutoDownloader` each retried the same failure, so one timeout was retried by both and the attempts of one did not
  count against the other.
- **A network failure was a failure.** A timeout was written to the store as ❌ Failed, notified as failed, and only then
  retried; a stalled connection on a train looked identical to a removed video.
- **The bytes were thrown away.** `EngineDownloadStrategy` deleted the yt-dlp work directory at the start of each attempt
  and in `finally`, so every retry of a video began at zero however much had arrived.
- **A mobile-data download never retried on mobile data.** `AppContainer` gave the manager
  `mayResumeNow = { !networkStatus.isMetered() }`, so on the train every retry waited for a Wi-Fi that never came and the
  row read "Retry 2/4 · in 0 seconds".
- **yt-dlp ran with its defaults** for a bad link: a short socket timeout, a few retries, no back-off.
- **"starting…" meant three things**: waiting for one of the four slots, looking the stream up, and bytes arriving with
  no total known.

## Decision

- **One retry brain, in `DefaultDownloadManager`.** The loop lives inside the fetch job (`carryOn`), decided by
  `RetryPolicy.decide(failure, online, tally)`. `TransientRetries` and its test are deleted, and `QueueAutoDownloader`
  has no retry loop: it asks once, waits for the item to settle, and a download that ends Failed is not asked again in
  the same session (`askedAgainThisSession`). `TripMode`'s own two-attempt re-ask stays, because it runs after the
  manager has given up.
- **A failure has a cause, and the cause decides.** `DownloadState.Failed.cause` is a `DownloadFailureCause`:
  `PERMANENT` (removed, members-only, an unfixable 403), `OUT_OF_SPACE`, `REFUSED`, `NETWORK`, `OTHER`, read from the
  reason text by the existing marker lists. The state stored for the row is unchanged, so there is no schema change.
- **A network failure is a pause.** Without a usable connection the download waits and **no attempt is counted**
  (`AttemptTally.pausedForSignal`); with one, `NETWORK` climbs 15 s, 1 min, 4 min, 15 min, 30 min and then repeats the
  last step for ever, never giving up. `OTHER` and `REFUSED` try 30 s, 2, 8 and 32 minutes with a connection and then
  give up. `PERMANENT` and `OUT_OF_SPACE` give up at once and delete the held bytes. While paused the row stays
  `Downloading`, carrying a `DownloadPhase` laid over the store rows in memory (`combine(store.observeAll(), phases)`), so
  nothing is written to Room, no ❌ event is emitted, and no failure notification is posted.
- **The bytes are kept.** `EngineDownloadStrategy` no longer clears its work directory per attempt. It deletes it on
  success, on cancel, on a permanent or out-of-space failure, and when the held bytes are **stale**: untouched for 7 days
  or larger than 8 GiB, logged. A podcast's `HttpDownloadStrategy` already resumes by Range. The signed-in fallback
  `HttpDownloadStrategy(resumable = false)` stays non-resumable on purpose: a re-resolved URL could splice two formats,
  and it is only reached after a permanent or refused failure.
- **Mobile data is allowed, with no daily cap (Dewi, 2026-12-04).** Retries and downloads may carry on over mobile data.
  The only gate is the existing **Wi-Fi only** setting, which applies to **automatic** downloads (the queue
  auto-downloader, Trip Mode's fills): when it is on and only mobile data is available the row shows
  **📶 Waiting for Wi-Fi** and goes on by itself. A download Dewi started by hand, and a retry of one, uses any network.
  `DownloadOrigin` (`HAND` or `AUTOMATIC`) is passed through the asking call's context (`withDownloadOrigin`; was `markAutomatic`, ADR 226) and persisted in `DownloadNotes`, so a
  download restarted after the app died keeps its origin.
- **One connectivity seam.** `Connectivity` (`signal()` of `online` and `metered`, `now()`, `changes()`), implemented on the
  phone by `NetworkConnectivity` over `NetworkStatus` and as `ALWAYS_ONLINE` on the Pi. `awaitUsable` rechecks every 30 s
  and on every change, and settles 2 s after a connection returns before it tries.
- **"starting…" says which.** `DownloadPhase` is `Receiving`, `WaitingForSlot(ahead)`, `LookingUp`,
  `WaitingForSignal(bytesKept)`, `WaitingForWifi(bytesKept)` and `RetryingIn(attempt, atMs, bytesKept)`. The row and the
  notification read "⏳ Waiting for a slot (2 ahead)", "🔍 Looking up the stream…", "⏸️ Waiting for signal · 40 MB kept",
  "📶 Waiting for Wi-Fi", "🔁 Retrying at 14:32", or the bytes so far when no total is known. A paused row has
  **Try again now**, and a batch's strip says how many are waiting for signal. The Pi's job list maps a retrying
  row to WAITING with its plan.
- **yt-dlp is tuned for a bad link in the bridge, not in an adapter** (ADR 189): `totum_ytdlp.py` sets `retries=20`,
  `fragment_retries=20` (both changed on 25 December 2026, see below), `extractor_retries=5`, `file_access_retries=3`, `socket_timeout=45`, `continuedl=True`,
  `http_chunk_size` of 2 MiB and a retry back-off capped at 30 s, in one function (`_bad_link_options`) that both the phone
  and the Pi's engine reach. `BadLinkDownloadOptionsTest` pins it.
- **Every pause, resume and give-up is logged** with `dewidebug`, the cause class, the bytes held, and the attempts made
  with and without a network, so a report from a train can say which it was.

## Consequences

- A download on a bad link can wait a long time and says so; it ends Failed only for a reason that is permanent or after
  `OTHER`'s four steps. A person who prefers to stop it has Cancel, which deletes the held bytes.
- No daily mobile-data cap means a long video can spend a great deal of data on a poor link; the Wi-Fi only setting and a
  hand-started choice are the person's controls. This is Dewi's decision and is revisited if a report says otherwise.
- The Downloads page's "Retrying" section is now fed only by Pi jobs; a phone download that is waiting is an ordinary
  In progress row.
- Held bytes can sit on disk for up to 7 days after an abandoned download; cleanup (`downloads-cleanup`) is the place to
  surface them if that becomes a complaint.
- **Dewi's real state as a lens** (about 509 downloads, 5,857 queue items): see "Amended 2026-12-04, review round"
  below. The first version of this paragraph claimed a bad connection pauses at most four rows. That was wrong, and it was
  the cause of a crash.
- Not changed, and worth a decision: the signed-in fallback route restarts from zero after a failure.

## Amended 2026-12-04, review round: one watch, a bounded walker, and the rest of the review's findings

The end-of-batch review found that the lens paragraph above was false, and a series of smaller gaps. Each was confirmed in
the code before it was fixed.

- **Why "at most four rows" was wrong.** The four slots (`MAX_AT_ONCE`) cap rows that are *fetching*, not rows that are
  *waiting*: `awaitUsable` runs before `withSlot`. And `QueueAutoDownloader` let a paused row free its lane (`isPaused`
  counted `WaitingForSignal`), so with no signal it asked for item after item, every one parked. Each parked row opened its
  own `ConnectivityManager` callback (`NetworkStatus.signalChanges` was a cold `callbackFlow`, collected by `awaitUsable`),
  Android allows about 100 per app and throws `TooManyRequestsException`, and `applicationScope` had no handler, so the
  throw killed the process. With Dewi's 5,857-item queue offline on a train that is minutes away, not hours.
- **One shared connectivity watch.** `SharedConnectivity` (`:core:data`) wraps any `Connectivity` with
  `shareIn(WhileSubscribed(5 s), replay = 1)`, so any number of waiters cost one upstream collector. The phone has one
  process-wide instance in `NetworkStatus` (its own scope, with a logging `CoroutineExceptionHandler`), used by
  `onlineChanges()` and `signalChanges()`; `DefaultDownloadManager` wraps what it is given again, which is free when it is
  already shared. The change is logged once per signal change (`dewidebug shared network watch: …`), not once per waiter. A
  refused registration is caught and logged and the waiters fall back to their 30 s re-read. `awaitOnline()` (playback)
  still registers its own callback per wait; that is one at a time per stalled player, so it stays.
- **The walker holds the lane while a row waits for the network.** `QueueAutoDownloader` frees a lane for a row paused on a
  timed retry (`RetryingIn`: its wait is its own and others can use the slot) but **not** for `WaitingForSignal` or
  `WaitingForWifi`: with no usable network every other row would park too. So offline, three rows are parked (one per
  lane), not the queue; they all go on when the signal returns, the lanes then walk the rest.
- **A timed retry holds a lane, but only so many.** Retrying rows free their lane, so on a link that fails everywhere the
  walker could still start the whole queue. `QueueAutoDownloader` now allows `maxParked` (8) rows parked in a retry wait
  at once and waits for room before starting another, logging the wait (once per ten minutes, with the count).
- **`applicationScope` has a handler.** An uncaught coroutine failure is logged (`Diag.warn`) and the app carries on, rather
  than the process dying with a stack the person never sees.
- **Restarts count only when nothing moved (I2).** `MAX_RESUMES = 2` was a lifetime allowance across app restarts: a long
  download that the app lost three times, each after receiving hundreds of megabytes, ended Failed. `DownloadNotes`
  now clears a row's restart count whenever its bytes advance within an attempt (`madeProgress`), so only restarts that
  moved nothing count toward the two.
- **The keep-alive service holds the process only while bytes can move (I3).** `DownloadNotice.keepsProcessAlive` is true
  when an active row is receiving, looking up its stream or waiting for a slot, and false when every active row is paused
  (signal, Wi-Fi or a timed retry). A paused row leaving its pause announces `LookingUp` at once, so the hold is taken again
  before the lookup, not after the first bytes. The dataSync service overrides `onTimeout(startId, fgsType)`: Android 15
  gives dataSync about six hours a day, and the override logs and stops the service instead of letting the system raise
  `ForegroundServiceDidNotStopInTimeException`.
- **A Pi copy and a trip fetch stay Wi-Fi only through their retries (I4).** `HomeFollower` and `TripMode` check for an
  unmetered network when they start, then the copy ran as a `HAND` download and its retries went on over mobile data.
  `DownloadOrigin.WIFI_ONLY` (set by `withDownloadOrigin`, was `markWifiOnly`; persisted in `DownloadNotes`, restored after a restart) makes `awaitUsable`
  wait with **📶 Waiting for Wi-Fi** whenever the connection is metered, independent of the Wi-Fi only setting. This
  corrects the Decision above, which said Trip Mode's fills were `AUTOMATIC`: they were not marked at all.
- **"Download again" replaces (I1).** `download` dedupes on the held copy's kind only (a video request is satisfied by any
  video), which is right for the queue and the bulk paths and wrong for a person asking again. `DownloadManager.replace`
  skips the dedupe and goes through the existing keep-the-old-copy-until-the-new-one-lands path; `LockingDownloadManager`
  refuses it for a locked copy exactly as it refuses `download` (ADR 75), and `unlockAndDownload` uses it. `DownloadChooser`
  sets `Ask.replacing` when the person asked explicitly (`askAnyway`), so the item page's **🔁 Download again…** reaches
  the engine at the height they picked. A download already running is still not started twice.
- **A paused row is counted as paused (K2).** `OfflineReadiness.pausedForSignal` counts `Downloading` rows whose phase is
  `WaitingForSignal`, apart from `downloading`; the queue summary says **⏸️ Waiting for signal · X of Y ready offline · N downloads
  paused** (`queue_offline_paused_signal`), and `settled` is false while any are paused. In the shade, paused rows that have no bytes yet
  are no longer worded "waiting for a free slot": they are one bounded summary line (**⏸️ N paused until signal, Wi-Fi or
  retry time**, `download_paused_line`), and "⏳ N waiting for a free slot" counts only rows that are actually waiting for a
  slot. A row looking up its stream counts as running. The diagnostics report carries `downloads.queuePausedForSignal`.
- **The retry line shows a clock time (S1).** `RetryingIn` computed "in 4 minutes" when the text was built and never
  ticked, so it read as stale within seconds (ADR 61 forbids a per-tick redraw to fix it). It now says **🔁 Retrying at
  14:32**, which is true however long the row sits on screen. A later sweep (2026-12-04) found the same built-once
  countdown in three more places, the Downloads page's retry rows, the operations strip and a Pi copy's retry line; all
  four now use the one `clockTime` helper, and `retryWait` and its plurals are deleted. `RetryClockWordingTest` fails
  if any retry string goes back to "in <wait>".
- **Tests:** `ManyWaitingDownloadsShareOneWatchTest` (150 waiting downloads, one watch; seen red at "150 were open at
  once (1650 opened in all)"), `AnOfflineQueueDoesNotParkEveryItemTest` (offline walker parks three; a failing link parks a
  bounded few; the queue lands when the signal returns), `ARestartedDownloadThatMadeProgressIsNotGivenUpOnTest`,
  `DownloadAgainAtAnotherHeightTest`, `AHomeCopyStopsRetryingOnMobileDataTest`, `DownloadNoticeTrackerTest` (keep-alive),
  `OfflineReadinessPausedTest`, `AFinishedCopyListedForTheLibraryKnowsItsHeightTest`.

## Tests

`ABadConnectionPausesADownloadTest` (a timeout pauses and later lands; one retry mechanism per item; attempts with no
signal do not use up the allowance; a permanent error still fails; a hand-started download goes on over mobile data; an
automatic one waits for Wi-Fi when only Wi-Fi is allowed; Retry tapped on a paused row tries now),
`RetryPolicyTest`, `AnEngineDownloadKeepsItsBytesTest` (bytes kept across a timeout, deleted on success, a permanent
failure, out of space, and when stale), `DownloadFailureCauseTest`, `StrandedDownloadsTest` (origin survives a restart),
`AFailedDownloadIsTriedAgainTest` and `QueueAutoDownloaderTest` (the auto-downloader no longer retries),
`DownloadNoticeTrackerTest`, `TransferTest` and the androidTest `TransferTextTest` (the phase words), `totum_ytdlp_test.py`
(`BadLinkDownloadOptionsTest`).

## Amendment, 8 December 2026: fewer downloads at once on a weak link ([ADR 227](0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md))

The four-at-once cap is no longer a constant. `DownloadRetryLoop` holds its slots in `AdjustableSlots`, a first-come
first-served limiter whose limit `DefaultDownloadManager` follows from `NetworkHealth`: four on a good link, two while the
link is `WEAK` (`DOWNLOADS_AT_ONCE_GOOD`, `DOWNLOADS_AT_ONCE_WEAK`), back to four when it recovers. Parallel downloads
share one weak link's bytes, so each crawls and times out; two finish. Lowering the limit **never stops a download that is
running**: the ones in flight carry on and only the next waits, so a flapping link cannot churn work. A waiting download
that is cancelled gives nothing away. Every change is logged (`dewidebug downloads at once 4 -> 2: the link is WEAK
[running= metered=]`) and the *waiting for a free slot* line now says the limit and the link in force. A network failure
that happens **with** a connection is reported to the health (`DOWNLOAD_NETWORK_FAILURE`), one with no connection is not,
because that is `NONE`, not weak. Tested by `AdjustableSlotsTest` and `ADownloadOnAWeakLinkTakesFewerAtOnceTest`.

## Amendment, 25 December 2026: an upgrade is paused too ([ADR 281](0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md))

"A bad network pauses a download and never fails it" was not true of one kind of download: the video fetched over a sound
copy (or any "Download again"). `fetchIn` settled the failure of an upgrade itself, put the old copy back and returned
*finished*, so the retry loop never saw it. One timeout ended the upgrade for good and deleted its bytes. It was written
that way before this decision existed and was missed when the loop moved into `carryOn`.

- Every failed attempt now goes to the retry loop, an upgrade's too, and only `giveUp` ends one.
- The old copy's row is not written at all while the new one is fetched. It stays the finished copy it was, playable through
  a pause and through a restart of the app.
- An upgrade is kept in `DownloadNotes` (`upgrade`, the item, sound only or not) from its start until it lands, is cancelled,
  is deleted or is given up. `StrandedRecovery` starts it again after a restart. A row alone could not say it: the row says
  *downloaded*.
- `DownloadManager.upgradesPending` says which items have one, because the row cannot.
- `UpgradeKeepsTheOldCopyTest` pinned the old behaviour in two places and was changed with this: a "timeout" that was
  reported as a failure is now a pause, and the half video of an app that died is now gone on with.

## Amendment, 25 December 2026: a fetch stops when its network is no longer allowed

"Wi-Fi only" was asked before a yt-dlp fetch began and after it failed, never while it ran. yt-dlp's own retries, which work
again since the fix in [ADR 189](0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md), would
have carried an automatic download over from Wi-Fi to mobile data.

- `FetchPermit` now says why a fetch may not go on: no signal, or not on this network. `fetchedOnlyWhileAllowed` looks once a
  second while the engine fetches. On a network it may not use, the fetch is stopped at once. With no signal it is stopped
  after ten seconds, so a short gap costs no new look-up and a long one shows ⏸️ on the row.
- The bytes are kept, and the row waits as it does after any network failure. Such a stop is a pause and uses up no try, also
  for the copy of a playing stream (`TeeDownloadStrategy`), and is not reported to the network health.
- Once all bytes of a file are in, the network is not asked about until more bytes come: joining picture and sound and cutting
  out sponsors need none. When the sound's bytes begin after the picture, the watch goes on. It goes by yt-dlp's own count and,
  since later that day, by its word that a file is finished, which the bridge passes on as "all of all". So it also holds for a
  file that was whole before the attempt began, and for a stream in fragments: there the count alone ends one fragment short of
  yt-dlp's estimate and never meets it. One case is left: a film that is joined already and only waits for its sponsors to be cut
  out. yt-dlp says nothing about that file, so losing the network can still stop the cutting, and it is done again later.
- Tested by `AFetchStopsWhenItsNetworkIsNotAllowedTest`.

## Amendment, 25 December 2026: a restart counts only if the download got leave to fetch

I2 above stopped counting restarts that moved bytes. It still counted a restart in which the download was never allowed to
begin. A row that waited for Wi-Fi, for a signal or for a slot through three restarts of the app was given up as "the app
stopped before the download finished", without one request sent. Android stops a background app often, so a trip with no Wi-Fi
was enough.

- `FruitlessRestarts` counts a restart when its fetch begins on a network it may use, not when the row is found stranded.
- A download that did begin and moved nothing, its first time and in two fresh starts, is still given up.
- Giving one up is now told as an event, so the failure notification says it. It is also told to a listener that comes a moment
  later, because the recovery runs while the app is still being put together. A download that starts right after clears that
  notification, as it does for every failure; the row on the Downloads page stays.
- Retry on a row that was given up gives it its two fresh starts again. Before, the next restart gave it up at once.
- **What counts as moved bytes** is `BytesMoved`: a place further in the same file than this attempt has seen before. Before, every
  report above the "0 bytes" with which a yt-dlp attempt begins counted, so one report of a file that was here already was enough.
  With whole files now reported, a film whose joining ends the app each time would have been started again for ever.
- Tested by `ARestartedDownloadThatMadeProgressIsNotGivenUpOnTest`, `BytesMovedTest` and `DownloadNotesOriginTest`.

## Amendment, 25 December 2026: yt-dlp gives up after three tries without a new byte, and this loop takes over

The one retry brain is here, but yt-dlp's own retries, once they worked, could hold one attempt for up to 24 minutes. In that time the
row showed a standing percentage, the network health heard nothing, and the download kept its slot.

- The bridge ends an attempt after three retries in a row that brought no new byte: about 7 s on a link that refuses, about 3 minutes
  on one that times out. A link that still moves is not ended, and costs no new look-up. The rule and its reasons are in
  [ADR 189](0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md).
- Then this loop does what it does: the row says when it tries again, the health is told, the slot is free, and the bytes are kept.
- **A connection cut in the middle is a network failure in every wording** ("N bytes read, M more expected", "Downloaded N bytes,
  expected M"). They were not recognised, so four of them gave a download up for good. The wording is looked at before the
  refusals, because "4103 bytes read" contains a 410 and a 403 could stand in any count.
- **A fragment the server does not have** (404) is `OTHER`: tried again after 30 s, 2, 8 and 32 minutes, then Failed, with Try again.
  A 410 counts as a refusal, as before, and is offered to the other route.
- **The network ladder starts again after an attempt that got somewhere** (later that day): when it brought the download at least
  1 MiB further than any attempt before it, the next wait is 15 s again. Before, a big download on a link that drops now and
  then ended up moving once every half hour.
  - Less than 1 MiB keeps its place on the ladder, because every try costs YouTube a new look-up.
  - Bytes that were fetched before do not count. A podcast server that cannot go on in the middle of a file sends it from its
    beginning each time; without this rule it would be asked for the same bytes every 15 s for ever.
  - A 429 keeps its place too, however much had moved: it asks us to slow down.
  - The ladder for other failures, which ends in giving up, never starts again.
  - The log line of a retry says how many bytes the attempt moved and how far it got. Tested by `BytesMovedTest`,
    `RetryPolicyTest` and `ABadConnectionPausesADownloadTest`.
- Tested by `DownloadFailureCauseTest`, and going on from the kept bytes by `AnEngineDownloadKeepsItsBytesTest`.

## Amendment, 25 December 2026: what a failure was decides, not the digits in its text, and being told to wait never ends a download

Found by reading in bug hunt 8. The cause was read from the failure's text alone, and four texts were read wrongly.

- **The type decides where there still is one.** `downloadFailedBy` turns the `IOException` of a podcast download, and of the
  signed-in route's sound, into a failure that carries its cause (`DownloadState.Failed.knownCause`). Any `IOException` is the
  network, also without a message, except: a full disk (also when it is only the cause underneath), a file that cannot be
  written, a disk that reports an error, a certificate nobody trusts, plain HTTP that is not allowed, and an endless redirect.
  Waiting mends none of those, so they keep the short ladder. Below a `SocketException` nothing is looked at: that is the network.
- **The type never overrules our own refusal.** An address that leads into the home network is refused on the Pi with an
  `IOException` (`NotOutside`, ADR 110). Words we call permanent, anywhere in the chain, stand whatever the type, and they are
  kept in the reason, because the store keeps only that.
- **403 and 410 count as an HTTP status only.** "Failed to connect to host/1.2.3.4:4103" was a refusal before, and given up after
  42 minutes. Text still decides for yt-dlp and for rows in the store, which keeps the words and not the cause.
- **Being told to wait is a cause of its own** (`TOLD_TO_WAIT`): a bot check, our own back-off after one, and a session YouTube has
  rate-limited. `toldToWait` (`:lib:common`) is the one place that knows the wordings. yt-dlp words the last as "Video unavailable.
  This content isn't available, try again later. The current session has been rate-limited by YouTube for up to an hour", so it is
  looked at before the permanent ones, which contain "video unavailable".
  - Before, the rate limit was permanent, and our own back-off, which can last 60 minutes, was a refusal, given up after 42.
  - Now the signed-in route is tried as before. If it cannot help either, the download waits until the back-off is over
    (`askAgainAtMs`, from `BotBackOff`), keeps its bytes, and is never given up for this. Without a known end it waits as for the
    network. The row says "⏳ YouTube asked us to wait · trying again at 14:32".
  - Such downloads no longer end, so they do not count among the eight that may wait out a retry before the queue starts no new
    one: podcasts behind them would have waited too. Instead `WhileYouTubeAsksToWait` lets the queue ask for no further video
    while eight wait. A minute after fewer than eight do, it goes over the queue again.
  - A block can last for days, and then the signed-in route still brings most videos. Eight that no route can fetch must not hold
    those up. So while eight wait, one further video is asked for each hour, and when a video lands, videos are asked for again until
    eight more wait. The landing is read from what the download manager reports, not in the lane that asked, because a lane is
    given up whenever the queue is gone over again.
- **When both routes fail, the second one's reason decides only if it is one that passes**: the network, a full disk, or the wait.
  It is then the row's only text, because the store would read "members-only" in a joined one after a restart; the first reason is
  in the log. Otherwise the first reason decides, as before, and is carried as a value.
- Not covered: the Pi's own row still says "retrying" with yt-dlp's words, and the player's anonymous look-up does not take the
  rate limit for a bot check. The Pi's look-up of a live stream does (`YtDlpLiveHls`).
- Tested by `DownloadFailedByTest`, `DownloadFailureCauseTest`, `ToldToWaitTest`, `RetryPolicyTest`, `FallbackDownloadStrategyTest`,
  `PoliteDownloadTest`, `ABadConnectionPausesADownloadTest` and `AnOfflineQueueDoesNotParkEveryItemTest`.

## Amendment, 25 December 2026: a picture that is cut goes on where it stopped, and after four poor tries its sound is given

The signed-in route fetched the picture first, then the sound, into a folder it deleted at every start and end, and any failure
ended as a finished copy of the sound only. A cut line lost the picture for good; had the failure only been called the network,
the same picture would have been fetched from zero for ever.

- **The sound comes first.** It is small, so it is whole early.
- **The parts stay when what stopped them passes** (the network, the wait YouTube asks for), in `<name>.parts` (`KeptStreams`,
  `:core:data`). They go when the video is whole, when the download is cancelled or deleted or fails for good, and after 7 days
  untouched or over 8 GiB, which is now one rule with the engine's own bytes (`dropIfOutlived`). An upgrade has another file
  name, and uses the same folder. They are not kept in the engine's folder: a "members-only" from yt-dlp clears that one.
- **The same file?** The address can change from one try to the next, so each part has a note of its `itag`, `clen`, `lmt` and `xtags`. The
  same note goes on from the byte it had, and the server's `Content-Range` must agree. Another note starts the part afresh, once;
  a second time only the sound is fetched. `lmt` is optional: no address in our tests has it. Without it a new encoding of
  exactly the same length would not be noticed.
- **Another height asked for counts afresh.** The parts remember the height they were asked for. When a person asks for another one, the
  poor tries, the restart, the fresh addresses and "only the sound from now on" all start again. Under one ask a file that changes
  is always counted, even when only its `itag` changed: the height is fixed for all tries of one ask, but the stream is picked again
  at each try, so it can flip by itself, and not counting that would start from zero for ever.
- **Refused halfway: a fresh address, up to five.** A lookup is remembered until half an hour before it runs out, and an address belongs to
  the network it was asked from (ADR 189), so a phone that leaves Wi-Fi is refused with most of the film here. The remembered lookup is
  forgotten, a new one is asked for, a young address is given its few seconds (ADR 13), and the picture goes on in the same try.
  A journey can change network more than once, so a later refusal gets another one when the film is at least 1 MiB further than at the
  refusal before, and there are five for each ask at most (2026-12-26; it was one). The cap is there because an address that only
  ever gives a little would otherwise cost a lookup for every MiB. The count is kept beside the parts, so a restart of the app does not
  begin it again; giving the picture up, or another height, does. Being told to wait is no refusal and uses none of them. After the
  last one, or two refusals with no progress between them, the sound is given, the half picture stays, and the row says "🎧 The
  sound is here. The picture stopped at 40% because YouTube stopped giving it". A lookup that
  finds no picture while parts are kept is one more poor try, never the end at once: a phone that changes its network gets no answer
  either, and it cannot tell that from a video that is gone. After four the sound that is here is given with the same sentence. When
  yt-dlp was told to wait just before, the empty lookup waits as told instead, and is no poor try. A picture refused at its first byte gives the sound at once, as before.
- **The kept parts count as space taken** by the file they belong to (`bytesWithItsKeptParts`): on its row, in the storage line and in
  the clean-up suggestions. Deleting the file deletes them.
- **No `clen`, no repeats.** One try, then the sound, and while that sound is still being fetched the picture is not asked for.
- **When the sound is given instead:** at once when the picture is refused at its first byte, as before. On a bad line after four tries in a row
  that each got less than 1 MiB further than any try before. A try that ended with no usable connection, or because YouTube asked
  us to wait, does not count. With the ladder that is about 20 minutes, or 5 if not even the first try got anywhere.
- **The row says it:** "🎧 The sound is here. The picture stopped at 40% because the connection kept dropping". It is remembered as
  a replacement that failed (`FailedUpgrade`), so it is there after a restart. The half picture stays, and asking for the video
  again goes on from it. The Pi's finished copy may still come by itself, unlike after a failure for good.
- The sound cannot be played while the picture is still tried: a row both ready and coming would need a state of its own.
- Tested by `APictureThatIsCutGoesOnTest`, `KeptStreamsTest`, `AReplacementThatFailsIsRememberedTest`, `HomeDownloadsTest`,
  `LibraryViewModelTest` and `ASoundWhosePictureStoppedSaysSoTest`.
