---
title: A bad network pauses a download and never fails it, and one retry brain keeps the bytes
kind: adr
status: accepted
updated: 2026-12-04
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
  `DownloadOrigin` (`HAND` or `AUTOMATIC`) is passed through `markAutomatic` and persisted in `DownloadNotes`, so a
  download restarted after the app died keeps its origin.
- **One connectivity seam.** `Connectivity` (`signal()` of `online` and `metered`, `now()`, `changes()`), implemented on the
  phone by `NetworkConnectivity` over `NetworkStatus` and as `ALWAYS_ONLINE` on the Pi. `awaitUsable` rechecks every 30 s
  and on every change, and settles 2 s after a connection returns before it tries.
- **"starting…" says which.** `DownloadPhase` is `Receiving`, `WaitingForSlot(ahead)`, `LookingUp`,
  `WaitingForSignal(bytesKept)`, `WaitingForWifi(bytesKept)` and `RetryingIn(attempt, atMs, bytesKept)`. The row and the
  notification read "⏳ Waiting for a slot (2 ahead)", "🔍 Looking up the stream…", "⏸️ Waiting for signal · 40 MB kept",
  "📶 Waiting for Wi-Fi", "⏳ Trying again in 4 minutes", or the bytes so far when no total is known. A paused row has
  **Try again now**, and a batch's strip says how many are waiting for signal. The Pi's job list maps a retrying
  row to WAITING with its plan.
- **yt-dlp is tuned for a bad link in the bridge, not in an adapter** (ADR 189): `totum_ytdlp.py` sets `retries=20`,
  `fragment_retries=20`, `extractor_retries=5`, `file_access_retries=3`, `socket_timeout=45`, `continuedl=True`,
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
- **Dewi's real state as a lens** (about 509 downloads, 5,857 queue items): the auto-downloader still starts one item at a
  time through the four slots, so a bad connection pauses at most four rows, not the queue; the rest wait as
  "Waiting for a slot" and the phase overlay is a map keyed by those few ids, so nothing scales with the queue.
- Not changed, and worth a decision: the signed-in fallback route restarts from zero after a failure.

## Tests

`ABadConnectionPausesADownloadTest` (a timeout pauses and later lands; one retry mechanism per item; attempts with no
signal do not use up the allowance; a permanent error still fails; a hand-started download goes on over mobile data; an
automatic one waits for Wi-Fi when only Wi-Fi is allowed; Retry tapped on a paused row tries now),
`RetryPolicyTest`, `AnEngineDownloadKeepsItsBytesTest` (bytes kept across a timeout, deleted on success, a permanent
failure, out of space, and when stale), `DownloadFailureCauseTest`, `StrandedDownloadsTest` (origin survives a restart),
`AFailedDownloadIsTriedAgainTest` and `QueueAutoDownloaderTest` (the auto-downloader no longer retries),
`DownloadNoticeTrackerTest`, `TransferTest` and the androidTest `TransferTextTest` (the phase words), `totum_ytdlp_test.py`
(`BadLinkDownloadOptionsTest`).
