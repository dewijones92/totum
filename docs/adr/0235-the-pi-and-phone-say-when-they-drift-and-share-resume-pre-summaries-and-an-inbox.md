---
title: The Pi and the phone say when they drift, share Jellyfin resume points, pre-summarise overnight and pass items between phones
kind: adr
status: accepted
updated: 2026-12-29
---

# 235. The Pi and the phone say when they drift, share Jellyfin resume points, pre-summarise overnight and pass items between phones

- Status: Accepted; the by-hand-only deploy of section 1 superseded by [ADR 250](0250-the-pi-updates-itself-to-each-latest-release-when-idle.md) (2026-12-18)
- Date: 2026-12-11
- Extends: [ADR 90](0090-a-token-per-device-and-none-in-links.md) (every home-server call goes through `HomeServerAuth`),
  [ADR 113](0113-an-ai-service-on-the-pi-and-health-the-pi-judges.md) and
  [ADR 121](0121-the-ai-service-decides-each-callers-tools.md) (the AI service and its tools-per-caller table),
  [ADR 142](0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md) (the transcript digest),
  [ADR 154](0154-jellyfin-is-browsed-and-streamed-through-the-pi.md) (Jellyfin through the Pi),
  [ADR 228](0228-when-the-phone-and-the-pi-cannot-reach-each-other.md) (the outbox)

## Context

Wave E, pack I4, from the 8 December Fable ideas review (Dewi: *"build everything the Fables say"*). Four ideas that all live
between the phone and the Pi. Every default below is **Claude's call**, made by the builder without asking Dewi; where it
would be hard to take back it is named in the report's 🚧 section.

## 1. A banner when the Pi and the phone are more than a release apart (this change)

- **The Pi says its release.** `GET /health` carries `version` (`BuildInfo.VERSION`, the jar manifest's
  `Implementation-Version`, the same `-PversionName` CI gives the APK) and so does every job list (`HomeJobs.piVersion`),
  which the phone already reads every ten minutes (every two seconds while a job runs). The phone does not make a second
  request for it.
- **The phone judges, on the one seam the Pi's own problems already use.** `PiVersionCheck.judge` (`:core:data`, pure) returns
  a `HomeProblem` with key `pi-version`; `HomeStatus.read` adds it to the Pi's problems, so it shows on
  `HomeProblemsBanner` (the banner the Pi's YouTube back-off lines already use: `HomeHealth.youTubeBackOffs`), is told once
  as a notification when it first appears after the first read, and goes when the Pi is updated. No second banner.
- **"More than one release" was a gap of two or more in the last number of the version** on the same `major.minor`
  (`AppVersion.releasesApart`); a different `major.minor` is always apart. Either direction is flagged, with different words
  (a Pi behind says what may not work; a phone behind says to update the phone). **Claude's call:** the threshold was a constant,
  `PiVersionCheck.MAX_RELEASES_APART = 1`. Releases are numbered by CI run and a push every twenty minutes is normal, so a Pi
  that is not redeployed for an hour or two showed the banner; if that is too noisy it is one number to raise.
  **Superseded 2026-12-12 by [ADR 240](0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
  section 8:** it was too noisy. The banner now shows at **10 or more** releases apart
  (`PiVersionCheck.BANNER_AT_RELEASES_APART`), or as soon as a phone call got "no such route" from the Pi. **Since 2026-12-23**
  (that section's amendment) only a Pi that is behind shows it; a newer Pi makes the phone check GitHub for its own update.
- **Says nothing, and says why in the log, when it cannot judge:** an older Pi that sends no version, a debug build
  (`0.1.0-dev`), a version that is not numbers. Each distinct reason is logged once
  (`Pi version check: phone=… pi=… -> banner|no banner (reason)`).
- **`tools/pi/deploy-when-idle.sh <release>`** (run by hand on the Pi; it has no timer, no cron and no service, and a test
  asserts the script holds none of them). Each pass it asks `127.0.0.1:8772/targets` whether any target is `playing` or
  `starting`, and `docker logs --since 10m totum-fetch` for lines that mean the Pi is serving something (`[home] serving`,
  `[jellyfin] stream`, any `[cast]`, `[cast-out]` or `[cast-target]` line: deliberately over-inclusive, waiting a little longer
  is the safe side). It prints each decision, waits `TOTUM_POLL_SECONDS` (60) between passes, gives up without deploying after
  `TOTUM_MAX_WAIT_MINUTES` (180, exit 3), and **treats an unreadable answer as busy, never as quiet**. When it is quiet it
  runs the documented deploy (`git pull --ff-only`, then `TOTUM_VERSION=<release> docker compose up -d --build` in
  `server/totum-fetch`), checking once more after the pull because the build takes minutes. `--check` says whether the Pi is
  quiet now and changes nothing. Test: `tools/pi/deploy_when_idle_test.py` (fake `curl`, `docker`, `git`, `sleep`), run in CI.
  **"Run by hand … no timer, no cron and no service" superseded 2026-12-18 by
  [ADR 250](0250-the-pi-updates-itself-to-each-latest-release-when-idle.md):** that by-hand default was the builder's call,
  never Dewi's, and the Pi drifted 54 releases behind the phone. `server/systemd/totum-update.timer` now runs
  `tools/pi/update-to-latest.sh` every 15 minutes, which deploys each new Latest release through this script and its idle
  guard; the script itself still holds no timer or cron, and running it by hand still works. Two fixes came with it: on the Pi
  the deploy needs `TOTUM_DOCKER="sudo --preserve-env=TOTUM_VERSION docker"` (`fetch.env` is root-only, and plain `sudo` drops
  `TOTUM_VERSION`), and the `[cast-target] configured N cast target(s)` line, which `totum serve` logs about twice an hour while
  nothing plays, no longer counts as serving.

## 2. Jellyfin resume points go both ways, newest wins (this change)

- **No new account.** The Pi syncs with the Jellyfin user it already knows: `TOTUM_JELLYFIN_USER` names it, or, when that is
  unset and exactly one user is enabled, that one. Several enabled users with no name set means no sync, said in the log
  (`no single Jellyfin user to sync with`), never a guess.
- **One route, one seam.** `GET /jellyfin/progress?ids=…` (at most 50 ids) and `POST /jellyfin/progress` on the Pi, behind
  `HomeServerAuth` like the other Jellyfin routes; `JellyfinProgressSync` (Pi) reads and writes Jellyfin's `UserData`
  (ticks to milliseconds and back); `JellyfinClient.progress/report` (phone) calls it. The decision is one pure function,
  `JellyfinResume.decide(local, remote)` in `:core:data`, used by the phone's `JellyfinResumeStore`, a decorator over
  `PlaybackProgressStore` that only touches ids that start `jellyfin:` (`JellyfinIds.PREFIX`).
- **Newest wins, by timestamp, both ways.** On play the phone asks the Pi for Jellyfin's position (bounded wait; offline or
  slow means the phone's own position, said in the log). Jellyfin's wins only when it is newer and differs by 5 s or more;
  an unplayed or timeless Jellyfin record never overwrites the phone. While playing, the phone pushes its position (throttled
  with a trailing edge so the last position always goes) and the Pi **never overwrites a newer Jellyfin value**. Both sides'
  values and the reason are logged on every decision (`jellyfin-progress`, `jellyfin` and `resume` lines).
- **A position that could not be sent waits (added 2026-12-24).** It was dropped when the phone was offline or the Pi did not
  take it, so a film watched on a train never reached the TV. `UnsentPositions` now keeps the newest one per item in its own
  small file, from the moment it is made, and forgets it only once the Pi has answered and no newer one was made meanwhile.
  `JellyfinResumeStore.sendUnsent` sends what waits when the app starts, when the network comes back, and when the Pi takes
  a position after failing one; each goes with the time it was **made**, so the Pi still refuses it if Jellyfin has moved on.
  One the Pi **refused** goes along with other pushes only every ten minutes, as the film may be gone for good.
  After 30 days it is given up on, with a log line. The Pi also no longer writes when it cannot first read Jellyfin's own
  position, because it could not tell which was newer. It is not a row in the YouTube outbox: every row there goes to YouTube.
- **A home server with nobody to keep places for is asked once (added 2026-12-29).** With no Jellyfin user to sync with, the Pi
  answers 503, and the phone asked again with every push, every 30 s. The answer now has a field of its own, `notSetUp`
  (`NotSetUpAnswer`), and only that counts. Everything else is a fault and is asked again as before: a Jellyfin that is down or still starts
  (the Pi answers 502), a server in front of it, and an older Pi, which said the same for both. `NobodyKeepsPlaces` remembers
  the clear answer: each item asks once, the pushes wait in `UnsentPositions`, and the log says so once. Another item, ten
  minutes, a new sign-in or an app start asks again, and the first yes sends everything that waited. An item that got no
  answer has not been asked for yet.
- **Unverified:** the `UserData` endpoint shape and Jellyfin's server version were written from its documented API and the
  existing client, not run against Jellyfin. First run on the Pi is the test; `jellyfin-progress` lines show what Jellyfin
  answered.

## 3. Send an item or a run to another phone, through the Pi (this change)

- **Polling, not push.** Phones sign in to the Pi with their own token (ADR 90) and each has a `Requester` identity
  (`RequesterIdentity`). A phone polls `GET /inbox?me=&label=` (about every 5 minutes, and when the New page or the picker
  opens); the poll also tells the Pi the phone exists, which is how the picker learns which phones it may send to. No push
  service is added.
- **Pi:** `PhoneInboxStore` (`phone-inbox/inbox.json` in the Pi's data directory) holds a message until the phone acks it,
  so a poll that dies on the way back loses nothing. Same `sendId` twice is held once (an outbox resend is safe). 30 days
  and 200 messages per phone, oldest first; 100 items per send. A phone cannot send to itself, to a phone the Pi has never
  heard from, or nothing. **Amended 2026-12-25:** a list of more than 100 is still cut to its first 100, and the picker and the
  line at the end now say so ("⚠️ Only the first 100 of 250"); it was cut without a word.
- **Phone, send:** a share-sheet action "📲 Send to another phone" on an item and on a group's menu (a run) asks which phone,
  then rides the **ADR 228 outbox** (`QueuedPhoneSend`, kept on disk, shown in the Library's waiting list as "Phone → 📲 name")
  so it survives being offline; the progress strip shows "Sending to …" and ends ✅ / ⏳ held / ❌. It is one `ItemActions`
  capability for video and podcast alike (`BackupItem` is the wire form for both). A send the Pi refuses is not held; an
  older Pi that has no `/inbox` says "needs updating" and is not held either.
- **Phone, receive:** `PhoneInboxSync` files each item under **Library → New from my phones** (`NewFromPhones`, on disk, 500
  kept, 30-day-old messages are gone from the Pi), with Play, Add to queue and Dismiss, and one notification per arrival.
  Playing or queueing takes it off the list. The same item sent twice in different sends appears twice (different send, new
  fact), the same send handed over twice appears once.
- **Claude's calls:** polling every 5 minutes (a push would need FCM, which the app does not use); items not links, so the
  other phone gets the same row facts as anywhere; an inbox rather than playing straight away, because a phone ringing out
  an item the owner did not ask for is worse than a missing one; the picker lists only phones that have polled.

## 4. Overnight TL;DR pre-summaries (this change, switched off by default)

- **Pi:** `OvernightDigests` (`cli/.../serve/tasks`). The phone `PUT`s up to 30 candidates (the queue's and Long ones' items of
  10 minutes or more, in the order it wants them, repeats dropped) to `/digest/candidates`. Between 02:00 and 06:00 local time
  the Pi checks every 15 minutes and summarises at most **3 items a night**, looking at no more than 6 (an item with no
  transcript costs a look, not a summary), through the existing transcript digest prompt (ADR 142) as caller `presummary`:
  **Haiku only (ADR 113), no tools**, in the tools-per-caller table (ADR 121). Results are cached in `ready.json`
  (100 kept); a night's ledger stops a restart summarising a fourth. `TOTUM_PRESUMMARY=off` turns the job off on the Pi.
  `POST /digest/now` runs one pass outside the window (still obeying both limits) for dry runs.
  **Amended 2026-12-25:** the ledger was new every night, so six items without a transcript at the front used up the six looks
  every night and nothing behind them was ever summarised. It now remembers, from night to night, when it last looked at an item
  and got no transcript, and those items go last, the one looked at longest ago first. That holds for one that could not be
  fetched as well: a removed video or a dead feed cannot be told from a short outage here, and keeping its place would let it
  block the others for good. The price is that after a night without internet the first six wait behind the rest once. An item the model failed on keeps its
  place, because that says nothing about the item (the model may be down). Known limit: six items the model fails on every
  night would still use up the six looks and block the ones behind them. The limits, the prompt and what the model is sent are as they were.
- **Phone:** `PreSummarySync` (about every 3 hours, and once shortly after start) sends the candidates and takes what is
  ready into the digest cache (`DigestService.adoptFromHome`), so the Transcript tab shows the TL;DR with no wait. The home
  summary agrees with the phone's own transcript when its block count is within about 5 % (at least 2 blocks); a phone summary
  already there is never replaced. **Corrected 2026-12-25:** this said a summary that did not agree was not kept, but the
  Transcript tab showed it without a look. It is still shown, now with "⚠️ Made from another version of the transcript, so the
  times may be off" above 🔄 Summarise again, by the same rule for a summary made on the phone (`StoredDigest.checkAgainst`).
  It is compared only with a transcript that has loaded, and not when no count was kept; both counts are logged; nothing is
  asked of the AI by itself.
- **Setting: `🌙 Summaries ready overnight`, default OFF** until the orchestrator has done the dry runs CLAUDE.md requires
  (*"Anything that asks an AI gets dry runs before it ships"*). `tools/ai-dry-runs/presummary_run.py` is the rig: it puts
  candidates, runs one pass with `/digest/now`, then checks every summary against the prompt's rules (length, openers,
  chapters in order). **No model was run by the builder, so the prompt is unproven and the runs are still owed**; record
  them in this ADR when done.
- **Claude's call:** 3 a night and a 10-minute floor (the cost bound, and the same floor as the Summarise button); the
  night window avoids the hours Dewi uses the Pi; the setting is a phone switch; switching it off sends the Pi an empty
  candidate list once, so "off" means the Pi has nothing to do.

## Consequences

- Items 2 to 4 add routes to the Pi (`/jellyfin/progress`, `/inbox*`, `/digest/*`); a phone newer than its Pi gets "needs
  updating" (item 3) or silence in the log (items 2 and 4), which the item-1 banner is there to prevent.
  **Amended 2026-12-12 ([ADR 240](0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
  sections 6 to 8):** the banner at one release apart fired for any Pi not redeployed within the hour, so it now waits for ten
  releases or for a phone call that got "no such route" (the signal the banner was really there to catch); and the inbox did
  not keep that answer: New from my phones said "📭 Nothing new" and the send picker "did not answer" for a Pi that answered
  404 `no such route: GET /inbox`. Both now read one `PiReach` state and say "needs updating".
- Nothing here was run on the Pi, the emulator or the model. Compose screens were compiled, not looked at.
- Scale (Dewi's 5,857 queue items, 1,623 subscriptions, 509 downloads): candidates are capped at 30 per list before any
  conversion, resume reads are by id and bounded to 50, the inbox is capped at 200 per phone and 500 held, so none of these
  grows with the queue.
