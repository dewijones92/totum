---
title: 🏠 Downloads at home (the Pi fetches; the phone copies when you ask)
kind: feature
status: built — proven end to end 2026-10-31; the 2026-11-13 retry, Move to Phone and filing fixes (ADR 168) are unit-tested but not run against the live TorrServer; playing from the Pi's copy before the phone has its own is not yet proven live
area: downloads
updated: 2026-12-26
---

# 🏠 Downloads at home

When the phone's signal is poor, choose 🏠 At home in the ⬇️ question: the home server downloads it with the app's
own code (torrents, podcasts, YouTube with your sign-in), and you can play it from home straight away. Playing or
queueing a file that is at home never copies it to the phone; the phone copies only when you choose 📥 Copy to the
phone now, or when you turn on the setting below. ADR 110.

## What you see

- ⬇️ asks where (📱 On this phone / 🏠 On the Pi); on mobile data 🏠 is suggested; "remember" keeps it.
- **Every download says what moves and where**, in one wording on every surface (rows, the Library card, the strip,
  notifications): `⬇️ Web → 📱 Phone · 45%`, `⬇️ Web → 🏠 Pi · 45%`, `📥 🏠 Pi → 📱 Phone · 45%`,
  `📤 📱 Phone → 🏠 Pi · 45%`; waiting is `⏳ … · waiting`, failed is `❌ … · failed: why`. When it rests:
  `🏠 Only on the Pi · stays there until you copy it to this phone` (or `… copies to this phone on Wi-Fi`) and
  `📱 On this phone · 🏠 Also on the Pi`. One pure `Transfer` in `:core:domain` and one mapper (`transferText` in `ui/common`).
- The progress strip and a notification while it runs, in the same wording (`⬇️ Web → 🏠 Pi · title`); "✅ Saved on the Pi · title" when done.
- Library → Downloads → 🏠 On the Pi opens with the Pi's space, like the phone's: "🏠 Using 1.8 GB on the Pi ·
  139 GB free" and a meter (Totum's finished downloads, and the disk's free space, from every job-list read).
- **What the Pi is downloading shows under In progress** (2026-12-08, findings 308-310, [ADR 219](../adr/0219-downloads-show-what-the-pi-is-doing-fold-one-torrent-into-one-row-and-cancel-from-every-place-a-running-download-is-shown.md)):
  busy Pi jobs sit in the same list as the phone's with the 🏠 Pi place word and the Pi's progress, retrying ones under Retrying,
  and the 🏠 section below keeps only finished and failed jobs. The files of one torrent fold into one expandable
  "📚 finished of total files" row (here and everywhere), and Cancel on it stops every file shown.
- Library → Downloads → 🏠 On the Pi: every job as an ordinary item row (poster, ⋮ menu, tap to play from the Pi), with
  📥 Copy to 📱 Phone now, Retry, Cancel and 🗑️ Delete from Pi.
- **The 🏠 section sorts by when a job was added** (2026-12-03, report 20261203T070300-21ee3421): it opens on Newest added, using
  the Pi's own record of when each job was queued and finished (`HomeJob.queuedAtEpochMs`, `finishedAtEpochMs`, optional on
  the wire, so any phone and Pi version mix works). A job the Pi finished before it recorded times takes its file's
  modification time; one it cannot see has none and sorts last. An old Pi that sends no times gets newest published and no
  added orders in the menu. The row shows no date of its own, as phone download rows show none. ADR 66 "Amended 2026-12-03".
- Every delete says where from. Any item's menu, once it is on the Pi: 📥 Copy to 📱 Phone now (any network),
  🗑️ Delete from both, 🗑️ Delete from phone (keep on Pi) (it then stays there until copied again by hand),
  🗑️ Delete from Pi (keep on phone); with no Pi copy the one row is 🗑️ Delete from phone. A bulk delete asks first and
  is labelled 🗑️ Delete from both when any selected item has a Pi copy (the row's tick says "delete from both" too).
- 🏠 Send home in any app's share sheet: a YouTube link or a magnet goes straight to the Pi, without opening Totum; a
  toast says "⬇️ Web → 🏠 Pi · …" or "❌ Not sent home: …" (`SendHome`, `SendHomeActivity`).
- A download on the phone offers 📤 Copy to 🏠 Pi and 📤 Move to 🏠 Pi in its menu. **The phone's file is really sent**
  (`PUT /files?id=`, ADR 126): a `📤 📱 Phone → 🏠 Pi · 45%` strip row and notification, Cancel stops it, and a move
  deletes the phone copy once the Pi's job list shows the file. Only a phone copy with no file on disk falls back to the
  Pi fetching it from the web. The Pi refuses a file above its limit (free space less 20 GB, at most 64 GB) and says why. A video that finishes at home (torrent or YouTube) is filed into Jellyfin when Haiku sees a whole film
  or episode (ADR 111).
- A queue group's ⋮ → 🏠 Keep the next 2 (or 5) on the Pi: the next unplayed members go home and are topped up as you
  listen; on the 📥 New group or a shuffled channel this fetches new uploads at home as they arrive (`HomeAhead`).
- An episode whose address leads into the home network is not fetched: the row says "🏠 … is on the home network, so it is not
  fetched for a feed", and it is not retried. A feed served at home is allowed by naming it in `TOTUM_REWRITE` (ADR 110).
- Settings → Downloads → 🏠 Copy Pi downloads to the phone (off by default: everything stays home until asked; on copies it on Wi-Fi by itself). The queue's automatic
  download skips anything already at home.
- **A copy that failed is not asked for again on every refresh** (2026-12-08, ADR 226): the follower that copies finished
  Pi files to the phone shares the queue's rule (`FailedAskGate`). A failure that cannot be helped (members-only,
  private, unavailable) is never asked for again by itself; any other failure, a full phone included, gets one fresh
  ask per app session. The line `ready at home but not copied to the phone by itself (<why>)` says so once per item;
  Copy now always copies.
- A finished torrent (film or episode) is filed into Jellyfin's movies or series library by Haiku, into the show's
  existing season folder, and Jellyfin is told; the app still plays, copies and deletes it there (ADR 111).
- Deleting the download from the phone's usual delete deletes both copies. Under 20 GB free at home a job is refused
  with the reason.
- **A film that is already on the Pi is never fetched again, and shows once** (2026-12-04, ADR 208): downloading a 🎞️
  Jellyfin item whose file is already in the Pi's library (a torrent the Pi filed, say) streams nothing. The Pi asks Jellyfin
  for the file, finds it on its own disk and records the item as ✅ done on that very file, so the 🏠 section holds one row for
  the film under Jellyfin's title (for example "A Made Up Film", not its release name), the storage meter counts the file once
  and auto-copy copies it once. Deleting that Jellyfin job only forgets it; the film stays in the library. A file the Pi
  cannot see on its own disk, or a Jellyfin that does not answer, downloads as before, and the Pi's log says why
  (`home dedupe: ...`). The other way round (a torrent finishing for a film whose Jellyfin item is already downloaded) is
  not merged: the file is filed beside the other as a second version. Three guards were added the same day after review: a
  pointer is forgotten only when the library folder it sits in is really there (a folder that is missing, unreadable or EMPTY,
  as an unmounted disk's mount point is, forgets nothing and the log says why) and its file has been missing for 2 minutes of
  reads; asking again for an item the Pi already holds as its own copy leaves that copy tracked, so deleting the job still
  deletes it; and a pointer records whether sound only was asked for.
- **Asking again for a film whose file has gone fetches it** (2026-12-25,
  [ADR 208](../adr/0208-a-jellyfin-item-already-on-the-pis-disk-is-never-downloaded-again.md) amended): when a person asks, the Pi
  looks whether the file is still there. Gone for 2 minutes: it is fetched as new. Missed only now, or the film disk seems to be away: nothing
  is fetched and the phone says why, by notification if the ask had waited for the Pi. A film that is there is not refused for a full disk.
  Keep-ahead and older phones are answered from the record as before. Log (`home`): `dewidebug … asked for again by hand, its file … is
  missing: …`. Test: `AskingAgainForAFilmWhoseFileWentTest`. Not run on the real Pi.
- **A finished job records the copy that landed as well as the one asked for** (2026-12-09, ADR 226 section 7): the Pi's store
  keeps `audioOnly` (asked for, what a retry and the Jellyfin pointer use) and `landedAudioOnly` (what is on disk, what a
  Downloaded state reads as); a file from before the field reads the landed copy as the asked-for one. Test:
  `JsonDownloadStoreTest`.
- **A job list is cheap for the Pi to answer** (2026-12-24,
  [ADR 271](../adr/0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md)): the AI service and Jellyfin are asked at most
  once every 15 s however many phones ask, a finished file is sized once per answer and its key is hashed once. Tests: `HomeAnswersAskOnceTest`, `TodaysTallyTest`.

## Seams

- Phone: `downloads/home/` (`HomeDownloads`, `SendHome`, `HomeAhead`, `HomeFollower`, `HomeNotifications`, `DeletesAtHomeToo`),
  `DownloadChooser`/`EpisodeDownloads` (where), `PlaceChips`, `LocalHomeJobs`, `HomeSection`.
- One row per file: `HomeJobFolds.rows` (`:core:data`), over `HomeJob.fileKey`; the phone's `HomeDownloads.rows` / `rowsRead`
  are what every list reads, `jobs` keeps every id. On the Pi, `JellyfinHolds` and `LibraryLookup` (`cli/.../serve/`), and
  `DefaultDownloadManager`'s `mayDelete`.
- Shared: `HomeJobsClient`/`HomeJobsApi` and the wire types in `core/data/.../home/`, `HomeCopyFirst`,
  `routeNow(atHome = …)`, `PhoneCodecs`/`VideoCodecFamily`.
- Home: `totum serve` (`HomeDownloads`, `HomeRoutes` in the CLI, `receive` for uploads), `server/totum-fetch`.
- One authed call shell for every Pi call: `HomePiCall`; the upload body is `HomeUploadBody`/`HomeUploadFrame`; the phone side
  is `PhoneUploads`.

## Saved files on the Pi (2026-12-04, [ADR 213](../adr/0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md))

The Pi's `downloads.json` is read row by row and kept aside (`downloads.json.unreadable-<UTC time>`) when anything in it
cannot be read, so a bad shutdown or one incompatible row no longer forgets every job
([download management](download-management.md) has the detail). `youtube.json`, the Pi's YouTube sign-in, is now replaced
atomically by the same helper and stays `rw-------`; a read failure of it is logged by class only, because the parser's
message quotes the token. `decoders.json` (`HomeDownloads`) and `youtube-owner.json` (`YouTubeOwnership`) are replaced the same
way since 8 Dec 2026 ([ADR 225](../adr/0225-wave-e-robustness-the-newest-reply-wins-state-files-are-replaced-whole-and-a-start-cannot-take-a-deck-down.md)).
`HomeDecodersFileTest` pins that a save replaces the file and that one that cannot finish leaves the old list.

## Status

*Status correction (2026-11-14): the frontmatter said `refining` although this section had described a built, proven feature since
2026-10-31. It is built; tests exist on both sides (`HomeDownloadsTest`, `HomeCopyFirstTest` in the app and `:core:data`, and
`HomeTorrentJobsTest`, `HomeFilingTest`, `HomeRoutesTest` on the Pi in `:cli`). What is not confirmed on a device or the real Pi:
the 2026-11-13 work below (ADR 168 says the TorrServer drop-and-re-add is "not run against the live TorrServer") and playing
from the Pi's copy before the phone has its own.*

*Filing survives a failed write (2026-11-20): `HomeFiling` logs a record it cannot write (`filing: ... failed, so filing carries on with
the next one`) instead of letting the exception end its coroutine, which in `totum serve` ended the whole server. Found as a CI flake:
a test removed its temp folder while that write was still running; `HomeFilingTest`, `HomeTorrentJobsTest` and `YouTubeGateTest` now
join their background scope before it goes.*

*Embedded subtitles pre-extracted after filing (2026-11-29, report 20261129T015018-eb628f80): `HomeFiling` shares `PiStreams`'s
`MediaTools` and pre-extracts each filed (and already-filed on startup) MKV/`.media`'s text subtitle tracks in one `ffmpeg` pass via
`EmbeddedSubtitles.prepare` on `Dispatchers.IO` (serialised so the USB disk is not thrashed), so the first TV cast carries captions
with no wait.*

Built and unit-tested on both sides, and proven end to end on 2026-10-31 (v0.1.807 on the Pi, the emulator as the
phone): a podcast episode sent home (8.8 MB in 2 s), announced "🏠 Ready at home" and copied over Wi-Fi through
`HomeCopyFirst`; a YouTube video sent home as 480p handed the sign-in over, was refused by yt-dlp and fetched by the
signed-in route on the Pi (147 MB, n solved by Node), then replaced the phone's sound-only copy; deleting either on
the phone deleted the copy at home. Not yet proven live: playing from the Pi's copy before the phone has its own
(unit-tested; the same URL and token served the copy).

First real use (report 20261031T193811-51dfc9b5, v0.1.811): Tin Stork 5 (1080p 10-bit x265, 1.96 GB) sent home from
the phone, done on the Pi in 7 minutes, copied to the phone over Wi-Fi in ~70 s. The phone's copy showed as a plain
"⬇️ Downloading 70%", which read as the Pi lagging; it now says "📥 Copying from home".

## Retries, Move to Phone and the event tail (2026-11-13, [ADR 168](../adr/0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md))

- **A job the Pi is retrying is not "failed".** `HomeJob.retry` carries attempt, of and the planned time; the strip and the
  row say "Retrying 2 of 4 in 1 minute: reason", polling stays at the busy pace, "Try again now" is offered, and only a job
  out of retries ends as failed. Torrent reads wait 10 minutes (TorrServer holds a request open for pieces) and a failed
  torrent job makes TorrServer drop and re-add the torrent before the retry.
- **The Pi keeps the phone's own address** in a job's item; the rewrite to `gluetun:8090` happens only when fetching.
- **📥 Move to 📱 Phone** (row button and sheet, any finished file at home): copy first, then the copy at home is deleted
  only once the phone's copy has landed, is the same kind and the same size (`PhoneMoves`, `totum_moving_to_phone`).
- **Not enough room is refused first** (2026-11-14): Move to Phone and Copy to Phone compare the file's size with the
  phone's free space and say "⚠️ Not enough space on the phone (needs X, has Y)" instead of starting a copy that cannot
  finish. The moves kept from before a restart are not settled until the Pi's jobs have been read once. Tests:
  `HomeDownloadsTest`.
- **Filing**: a late-Tracks MKV is remuxed with `ffmpeg -c copy`; an unwritable target folder is skipped for a fresh
  clean-named one; either failure is a home problem on the health banner.
- **A later season joins its show's folder** (12 Dec 2026, [ADR 242](../adr/0242-a-show-is-its-cleaned-title-not-a-folder-name-and-a-later-season-never-makes-a-second-show.md);
  status: unit-tested and dry-run with the real model, **not yet run against the Pi's library**). Before this, series 2 of a
  show whose series 1 folder was owned by another uid went into `<release folder> (2)/Season 02`, a sibling top-level folder,
  which Jellyfin reads as a different show, and nothing said so. Now: a show is its cleaned title (`ShowIdentity`), so a
  release-named folder and `Title (Year)` are one show and the clean one is preferred; a new show is `Title (Year)/Season NN`;
  an unwritable show folder is skipped for another writable folder of the same show, then the clean folder, then
  `Title (Year) [totum-split]`, never a numbered sibling, and each fallback is a ⚠️ problem on the health banner ("this show may
  appear twice in Jellyfin ...") and a `wanted=/writable=/chosen=/reason=` log line (look for `docker logs totum-fetch | grep
  'filing'`). `downloads.json` rows carry an optional `filing` text: the plan's reason and any fallback. A show already split is
  folded by `totum library tidy-shows` (dry run), then `... --apply` after Dewi's say-so (see `docs/features/command-line.md`);
  `--apply` writes `library-moves.tsv` and a restart of `totum-fetch` points the records at the moved files. Tests:
  `ShowIdentityTest`, `ShowFilingTest`, `ShowTidyTest`, `TidyShowsTest`, `HomeFilingTest`, `JsonDownloadStoreTest`.
  Not confirmed: that Jellyfin reads a `[totum-split]` folder under the same display name.
- **Pi version banner** (11 Dec 2026, [ADR 235](../adr/0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md)):
  the Pi sends its release on `/health` and in every job list; when it is **10 or more build numbers behind** the phone's (it was
  more than one until 2026-12-12, which fired for any Pi not redeployed within the hour) **or a phone call got "no such route"
  from the Pi** ([ADR 240](../adr/0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
  section 8), the banner (the one the Pi's YouTube back-off lines use) says so, and `tools/pi/deploy-when-idle.sh <release>`
  updates the Pi by hand once nothing plays and nothing was served for 10 minutes. Since 18 Dec 2026
  ([ADR 250](../adr/0250-the-pi-updates-itself-to-each-latest-release-when-idle.md)) the Pi does that itself: the
  `totum-update` timer runs `tools/pi/update-to-latest.sh` every 15 minutes, which deploys each new Latest release (never a
  prerelease) through the same idle guard; what it decided is in `journalctl -u totum-update`. CI also starts that check
  the moment it promotes a release, over an SSH key that can only run `tools/pi/kick-update.sh` (the timer stays as the
  backstop; once the key is set up, `journalctl -t totum-kick` says what each kick did). A hold is the timer disabled
  (`sudo systemctl disable --now totum-update.timer`), set **before** any roll back by hand: then read the last journal
  lines, stop the service by hand only for a run still waiting for quiet, never one deploying, wait for a replacement
  in progress to finish, and only then roll back. A run already going stops at its next check: the kick, the updater (once its
  clock check passes and again before the hand-off) and the timer's route through the deploy (before the pull and
  again before `docker compose up -d`) each ask `systemctl is-enabled` and go no further unless it answers `enabled`,
  so only a replacement already past its last check finishes, and the log says so; an answer that cannot be read
  deploys nothing and counts as a passing fault. A deploy by hand is never held. Every deploy, by hand or
  from the timer, holds one lock, deploys only from a clean clone on `main` with nothing unpushed, and the timer's checks
  the Pi is still older after the wait and before it pulls. A fault that only looks passing fails the unit after 6 hours
  without a successful check (a busy Pi counts as one, but busy on every run for 48 hours with no deploy fails it), a build
  that never reports its release on `/health` within 5 minutes fails it at once, and `/health` unreachable fails it about 30
  to 60 minutes after the container dies, given the 15-minute timer and its random delay (cleared only by answers on two
  runs in a row: that catches a container down on alternate runs, but one up for two runs in a row between falls is not
  caught by this and would need the container's own restart count, which every run that reads `/health` logs, under a
  20-second timeout and without failing on it). Nothing is judged until `timedatectl` says the clock is synced, but a
  clock unsynced for 6 hours of uptime exits 15 rather than hide everything. Time powered off does not count towards
  any limit, so a Pi that reboots more often than every 6 hours never exits 10 or 15, nor one rebooting every 30
  minutes 12: the stated trade-off. The unsynced count lives in the unit's own runtime folder, `/run/totum-update`, and
  `timedatectl` is cut off after 10 seconds like a failed one. The units are linked from the clone, so a pull that
  changes them needs `sudo systemctl daemon-reload`: after every deploy, the journal says "the unit files changed; run
  sudo systemctl daemon-reload" with the units named when systemd says so for any unit in `server/systemd` (the script
  never runs it). The deploy builds first, checks for quiet again and only then replaces the container; a request in the
  seconds between that check and the replacement can still be cut (closing it needs an admission guard in the server).
  `server/README.md` has the hold (disable the timer, wait for quiet, stop only a run that is waiting for quiet, and
  roll back only after a replacement in progress has finished) and the recovery when `totum-fetch` is
  down. Since 24 Dec 2026 ([ADR 267](../adr/0267-the-pi-goes-back-to-its-last-healthy-release-when-an-update-is-not-healthy.md)) a release that is not healthy is
  gone back from by itself, and the phone's home banner says "↩️ The Pi went back to 0.1.A: 0.1.N did not work there"; a
  newer release can also replace a server that is down. `systemctl --failed` shows only the latest run; the journal keeps them
  all. This doc said "not yet installed or run on the Pi" until 18 Dec 2026, which was stale by then: the orchestrator
  reported the timer deploying 0.1.1182 by itself that afternoon (the build in `docker compose build`, `/health` back
  in 13 s). The hold checks above are not yet on the Pi: they arrive with the timer's own pull of the release that
  contains them, and until then a run already going finishes regardless. A route the Pi did not know is held in
  `PiRouteMisses` until the Pi's version changes. The decision is logged with both versions and the routes
  (`Pi version check: phone=… pi=… routesNotKnownByPi=N -> banner|no banner (…)`). **A Pi newer than the phone raises nothing
  here** (since 23 Dec 2026, ADR 240 section 8's amendment): it makes the phone ask GitHub at once, and only a newer Latest
  release shows, on the red [out-of-date banner](out-of-date-banner.md) with its button.
  **A yellow home banner hides itself
  after 5 seconds on screen** (2026-12-18, [ADR 255](../adr/0255-a-yellow-banner-hides-itself-after-five-seconds-and-a-red-one-stays.md);
  a Pi 31 releases behind sat across every tab for days; the 5 s pause while the player or a page covers the shell): the
  Pi version line, the disk line and the other warnings are yellow; a banner holding any `BROKEN` problem is red and stays
  while it lasts. What hid is the set of `HomeProblem.key`s it showed, not their words: a number moving inside a line (for
  example "Only N GB free" dropping a gigabyte) updates the text and keeps it hidden, and so does
  a problem going away or coming back (a stalled download finishing keeps the Pi version line hidden); a key that was not
  in that set, a problem turning `BROKEN` or a new launch shows it again. The `[banner] home-problems-banner` log lines and
  `banner.home-problems-banner` in the report's `vitals`
  say whether it was shown or hidden. Tests: `PiVersionCheckTest`,
  `PiVersionBannerTest`, `AskServerTest`, `tools/pi/deploy_when_idle_test.py`, `tools/pi/update_to_latest_test.py`. Not run
  on the Pi.
- **Send to another device** (11 Dec 2026, ADR 235; "device" since 26 Dec, a tablet is one too): share sheet or a group's menu → "📲 Send to another device" → pick a phone
  that has signed in to the same Pi; it rides this outbox (`QueuedPhoneSend`, shown as "Phone → 📲 name" while held) and lands
  in the other phone's **Library → New from my devices** (Play, Add to queue, Dismiss) within about five minutes. Code:
  `PhoneInbox.kt` (`:core:data`), `PhoneInboxRoutes.kt` (Pi), `PhoneInboxHub`, `ui/inbox/`. Tests: `PhoneInboxSyncTest`,
  `PhoneInboxRoutesTest`, `SendToPhoneOutboxTest`, `HomeOutboxTest`. Not run between two real phones; the screens were not
  looked at. Since 2026-12-12 (ADR 240 section 6): a Pi older than the phone answers `no such route: GET /inbox`; New from my
  phones then shows "⚠️ The home server needs updating…" in place of "📭 Nothing new" and the send picker says the same, both from
  one `PiReach` state (`PhoneInboxSync.reach`). Checking now no longer parses the address on the main thread (section 7).
  One send carries at most 100 items. Since 25 Dec 2026 the picker and the "✅ Sent" line say so for a longer list ("⚠️ Only the first
  100 of 250"); until then the rest was dropped and only the log knew. Picture `send-to-phone-long-list` (`SendToPhonePickerTest`).
- **Pi posters**: stored jobs with no picture get one by title and year at start and when a job starts.
- **The last 300 events** are written every 10 seconds (since 25 Dec 2026 only the new lines are added) and restored at the next start marked "[before restart]"; since
  2026-11-28 every line of the long-kept lane (the `queue` tag among them, up to 1,000 lines and 12 hours) is carried too
  ([ADR 56](../adr/0056-player-tabs-and-explore-mode.md), second 2026-11-28 amendment).
- **Height of a finished video** (2026-12-04, [ADR 209](../adr/0209-every-row-and-the-item-page-say-where-copies-are-and-what-they-are.md)):
  `HomeJob.height` is the ffprobe height of the finished copy, optional both ways, so a phone and a Pi on different builds
  still talk (an old Pi's job reads as no height; a new Pi's extra field is ignored by an old phone: deploy order any).
  The row says `🏠 Only on the Pi · Video · 1.8 GB` for a finished job, and a Pi job that is running or failed stays visible
  beside a phone copy. Tests: `HomeJobHeightTest`, `HomeJobCopyHeightTest`.

## When home cannot be reached (2026-12-08, [ADR 228](../adr/0228-when-the-phone-and-the-pi-cannot-reach-each-other.md))

- **Last heard** (built, unit-tested, not run on a phone or the real Pi): the last good job list is kept on the phone
  (`files/home/last-heard-jobs.json`) with its time. While the Pi does not answer (a call that threw an `IOException`;
  an HTTP error or no token does not count), the Downloads tab shows "📶 Last heard from home 5 min ago" above the saved
  rows. A row that was busy says so in words and has no bar or Pi-only button, and is not counted as running. The saved
  list never reaches `known`, `jobsRead`, `atHome()`, `HomeAhead`, `PhoneMoves` or the follower. At Dewi's scale (509
  downloads) the file is about 150 KB, written when the shape changes or once a minute.
  Diagnostics: `home.heard`, `home.cachedJobs`. Tests: `LastHeardTest`, `HomeLastHeardTest`, `HomeJobsClientTest`.
- **The send-home outbox** (built, unit-tested on both sides, not run on a phone or the real Pi): a send you make
  (⬇️ At home, Send home, an episode batch, a shared link) that the Pi does not answer is kept in
  `files/home/send-home-outbox.json` and shown as "⏳ Waiting for home" in the progress strip, as a row at the top of the
  Pi section (Don't send withdraws it) and in the chip count. It is sent after the next good read of the Pi's jobs, every
  30 s while something waits, and never while the phone itself has no signal. The same item sent twice is one entry; a
  refusal is told and dropped; a lost answer is resent and the Pi, which keeps one job per item id, still has one. A shared
  magnet waits as text and is prepared and sent when home is back. No wire change: deploy order any. Diagnostics:
  `home.outbox`, `home.lastAnswerUnreachable`, `home.phoneOnline`. Tests: `SendHomeOutboxTest`, `HomeOutboxTest`, `:cli`
  `HomeJobResendIsIdempotentTest`. At Dewi's scale this is a handful of rows at most; the file is rewritten only when an
  entry is added or leaves.
- **Download at home instead** (built, unit-tested, not run on a phone or the real Pi): a download that stopped (under
  "Failed"; a retry still pausing under ADR 212 is not offered it) and whose cause is not permanent (members-only,
  age-gated, gone) shows "🏠 Download at home instead" when a home server is set up. It is an offer, never automatic. It
  sends through the same path as any send (outbox, refusal wording, idempotency), with the remembered "Download at home"
  choice, and records the hand-off in `totum_handed_off_home` until the Pi lists the job; then the phone's failed row is
  removed (the id is kept at home, not copied back by itself). A refused or held hand-off leaves the row as it was; a copy
  that finished on the phone meanwhile is never deleted. Diagnostics: `home.handedOff`, `dewidebug hand-off:` lines
  (11 Dec 2026: "is not a job at home yet" once per item; the settled line says whether the file is at home, will be, or
  the job failed so there is none; withdrawing a held hand-off releases its record).
  Test: `HomeHandOffTest`. At Dewi's scale only the Failed rows are touched (a handful), never the 509 downloads.
## Wave E, builder F fixes (2026-12-09)

- **A failed file no longer drops the whole torrent.** `TorrServerReset` asks `HomeDownloads.otherFilesOfTorrentInUse`
  (other Downloading records of the same hash, and items a target deck is playing, `TargetDecks.itemsInUse`) and skips the
  drop and re-add, with a `dewidebug` line, when any exist. Tests: `HomeTorrentJobsTest` (two cases).
- **A film downloaded again after it was filed is filed again.** `HomeFiling` forgets an item once it no longer sits unfiled
  in the download folder, so its next fresh download is offered to the filer. A filing that failed and left the file in
  place is still tried once only. Test: `HomeFilingTest`.
- **A torrent server that answers a page that is not JSON** is a failed prepare, not an exception out of `post`.
  Test: `HttpHomeTorrentServerTest`.

**When the Pi stops answering (2026-12-24, [ADR 262](../adr/0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md)):** after three failed reads the phone asks every 30 s instead of
every 2, and while it is offline every 10 minutes; the network coming back or an answer to anything else picks the pace up at
once. The log says each change of pace (`dewidebug asking home at a new pace`). When the Pi took a download but its list could not
be read just after, the phone asks every 30 s until it can (2026-12-26); it used to look again after 10 minutes, and the download
was nowhere to be seen until then. Tests: `AVanishedPiIsAskedSlowlyTest`.

**How often the phone asks, and for what (2026-12-25, [ADR 279](../adr/0279-the-phone-names-the-pi-job-list-it-holds-and-is-sent-only-what-changed.md)):** every 2 s while a job runs and a Totum screen is
shown, every 15 s with no screen shown, and at once when one is shown again. The phone names the list it holds and gets only what changed; an app or a Pi from before this gets
or gives the whole list, as before. A report says how many answers there were and their size (`home.jobListAnswers`), and each side logs one line in 30
minutes (`[home] dewidebug 📋 …`). Tests: `HomeJobListTest`, `JobChangesTest`, `APhoneFollowsThePisJobsByTheirChangesTest`, `ABusyPiIsAskedLessWithNoScreenShownTest`.

**When the Pi cannot be reached and you delete, cancel or retry (2026-12-25, [ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md)):** a notice says it did not
happen there: `⚠️ 🏠 Pi couldn't be reached, so its copy is still there · title`, and the same for a cancel and a retry, in one notice
that counts. Nothing is held to be done later: a delete carried out hours afterwards could remove a file fetched again since. Straight
after a start the phone has only the list as last heard; it now asks the Pi first and then acts, where a delete used to stop at the phone in
silence. A cancel taken from an old list is sent only if the Pi says that download is still running. Log (`home`): `… at home: No(…)`,
`dewidebug told that N delete(s) at home did not happen`. Test: `AnUnreachablePiIsSaidTest`.

**The height you asked for, and a copy that failed (2026-12-25, [ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md) amended):** a height chosen for a
download holds for the Pi's file too. A taller file is passed over for YouTube's copy at that height; when there is no other copy to be
had, the Pi's file comes and a notice gives both heights. "A smaller copy", offered when the phone cannot show the picture, never brings
the same large file: with nothing smaller it says so and is not offered again. If YouTube has only the sound, the Pi's file comes, and a
video already on the phone is never replaced by sound alone. A Pi file taken for want of another goes on after a break. A video from the Pi that fails for good over a sound copy
is no longer started again at each read of the list; a tap, or a newer file on the Pi, still copies it. Tests: `HomeCopyFirstTest`,
`ACopyFromHomeTakenInsteadGoesOnTest`, `AReplacementThatFailsIsRememberedTest`, `HomeDownloadsTest`, `WayOutTest`.

**A filing that is stopped halfway (2026-12-25, [ADR 280](../adr/0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md)):** the Pi writes a move down (`filing-moves.tsv`) before it makes it and saves the new
place straight after. A start-up finishes what was left (`CatchUp`), and looks once for a film whose place was lost earlier
(`LostFilings`: one library video with the same title and year, or show and episode, written about when it was downloaded). Saving that fails is
tried again (`FiledPlaces`). Log (`filing`): `the last run stopped while filing …`, `… is missing from the download folder and nothing says
where it went: N of M library video(s) fit`. Tests: `FilingStoppedHalfwayTest`, `LostFilingsTest`. Not run on the real Pi.

**A film filed where an older one was (2026-12-25, [ADR 111](../adr/0111-finished-torrents-at-home-are-filed-into-jellyfin.md) amended):** when a film's file was removed outside Totum
and another release of it is filed under the same name, the Pi forgets the older record. Before, both named one file, and deleting the
older one deleted the newer film. The older one stops showing as "on the Pi"; its copy on the phone stays, and the newer film may now be
copied to the phone by itself. Log (`filing`): `dewidebug record … is forgotten: its file at … had gone`. Test:
`AFilmFiledWhereAnOlderOneWasTest`. Not run on the real Pi.
