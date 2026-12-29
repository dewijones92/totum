---
title: Trip mode: fill the phone before you leave
kind: feature
area: downloads
status: built 2026-11-07, Batch A (tests written; not run on a device)
updated: 2026-12-29
---

# 🧳 Trip mode

Decision: [ADR 149](../adr/0149-trip-mode-fills-the-phone-through-the-existing-download-paths.md). Backlog item:
[todos/trip-mode](../todos/trip-mode.md).

## What a person sees

- **Library → 🧰 Everything in Totum → 🧳 Trip mode** opens the page ([ADR 342](../adr/0342-one-list-of-totums-parts-each-one-like-its-own-app.md)).
  Off, the icon says nothing more.
- **The page:** "When are you leaving?" (In 1, 2, 4 or 8 hours; 2 is chosen) and "How many from each group?" (3, 5 or
  10; 5 is chosen), then **🧳 Get ready**. Armed, the page and the icon say "🧳 Leaving 17:30" and, as it goes,
  "✅ 12 of 18 queued items are on this phone", "⬇️ 4 more on the way", "🏠 2 files from the Pi are being copied",
  "⚠️ 1 item skipped: a film, a torrent, or one that cannot be fetched", "❌ 1 item failed and will not be asked for
  again", "📶 Waiting for Wi-Fi: the phone fetches nothing on mobile data" and "⚠️ Under 2 GB is free, so nothing more
  is fetched". **⏹️ Stop trip mode** ends it.
- **While it runs**, on Wi-Fi, the phone fetches the next N unplayed items of every queue group (and the ungrouped run)
  as one task in the progress strip, "⬇️ Downloading 🧳 your trip", with Cancel and a result toast. Cancelling it also
  switches trip mode off. Items are sound unless the person's remembered download choice is a video quality.
- **The Pi:** queued items the Pi has finished, and any other finished file on the Pi that fits, are copied to the phone
  through the same "📥 Copy to the phone now" path as the Pi's own menu (never one the person deleted from the phone and
  kept at home).
- **It never starts** a torrent or film, an item with nothing to fetch yet, one that failed for good or twice, one you
  cancelled (ADR 226: the same cancel memory the queue and the Pi follower read, `DownloadManager.cancelledByUser`;
  Copy now on the item still copies it), or anything when under 2 GB is free. A cancelled item is left out of the
  fetch, the queued Pi copy and the other Pi files alike, and `trip: not fetching "<title>": you cancelled its download`
  says so once.
- It ends at the departure time, and says how it went (9 December 2026, [ADR 149](../adr/0149-trip-mode-fills-the-phone-through-the-existing-download-paths.md)
  amended): one notification, "🧳 Ready to go: all 12 items are on this phone", or "⚠️ Not all ready: 9 of 12 are on this phone"
  with how many are still to come and up to three items that were not fetched, each with its reason. Stopping the trip, or
  cancelling its batch in the strip, says nothing; neither does an empty queue. The titles in it go through the spoiler
  shield (`ItemShields.titleOf`, ADR 141), so a notification on the lock screen never shows a result.

## Seams

`trip/TripPlan` (pure: `planTrip` over `aheadFor`), `trip/TripMode` (arming, stored `TripSettings`, the passes, status),
`trip/TripWiring` (ports from the container: queue, download states, Pi jobs, `HomeDownloads.copyNow`,
`EpisodeDownloads.fetchBatch`, free space, the strip's Cancel), `jobs/TripWorker` (a `PeriodicJob`, 15 minutes,
unmetered), `ui/trip/TripScreen` and `TripText`, `ui/library/TripTile`. `aheadFor` (`downloads/home/HomeAhead`) gained a
`groupOf` parameter so the ungrouped run counts as a group; `EpisodeDownloads.fetchBatch` was split out of `start`.

## Diagnostics

`trip` lines: `trip mode armed from <why>: leaving in N min (…), N per group`, `trip pass: A of B wanted on the phone,
C on the way, to fetch D, copy E queued and F other from the Pi, skipped G, failed H, low space=…` (logged when it
changes, with why), `trip: asking for N download(s) as sound: "…"`, `trip: copying N queued and M other file(s) from the
Pi`, `trip: not fetching "<title>": <reason>` (once per item), `waiting: this network is metered …`, `a trip batch is
still running …`, `trip mode off (<why>); the last pass said …`. Jobs: `trip-mode starting …`. The report's state block
has `trip.armed`, `trip.departureAtMs`, `trip.perGroup`, `trip.progress`.

## The 15-minute job with the app closed (25 December 2026)

- **A pass waits up to 30 seconds for the saved queue.** The job starts the app, and the queue was still empty when the pass
  looked at it. It wanted nothing, fetched nothing and wrote "0 of 0". Now it waits, and says so when the queue never comes.
- **The job stays while downloads come in**, at most nine minutes, and leaves once nothing has moved for 20 seconds. It used
  to end as soon as it had asked, and Android then froze or stopped the app with the first download hardly begun. Android ends a
  job after about ten minutes; what is left goes on at the next one, from the bytes it had.
- Logged as `dewidebug trip: the job stayed until …`. Tests: `TripModeTest`. Not seen on a phone.

## Not done / needs a device

- Not run on a phone. First checks: arm with a queue of mixed groups on Wi-Fi, switch to mobile data and back, kill the
  app and see the 15-minute job carry on, and arm with a Pi that has finished files.
- The departure verdict is seen by the app while it is open or by the 15-minute job, which needs Wi-Fi. A phone that was
  off Wi-Fi with the app closed across the departure time gets a LATE verdict the next time the app starts (11 Dec 2026:
  `TripMode.start()` used to clear the trip silently): the same notification, worked out from the plan as it is then, and
  logged as `dewidebug trip departure verdict (late: the departure passed while the app was closed)`. Not run on a phone.
  Since 24 Dec 2026 it waits up to 30 seconds for the saved queue ([ADR 274](../adr/0274-a-found-thing-is-said-in-full-and-text-is-read-as-the-characters-it-was-sent-as.md)):
  at launch the queue was still empty, so the verdict wanted nothing and was never shown.
- Everything on the phone with under 2 GB free reads "⚠️ All 12 items are on this phone, but under 2 GB is free"
  (`Readiness.EVERYTHING_BUT_LOW_SPACE`), not "Not all ready: 12 of 12".
- The hour and count choices, the 2 GB reserve and two attempts per item are the builder's calls. The two attempts apply
  to fetches, Pi copies and other Pi files alike, and are saved with the trip, so a restart does not reset them.

## Tests (Batch A testing stretch, part A, 2026-11-07)

`TripPlanTest` and `TripModeTest` cover the plan and the controller; new `EpisodeBatchEndTest` covers
`EpisodeDownloads.fetchBatch` (some failed ends done but partial, all failed ends nothing, the quality passed to every
item, tracked as a download batch).

`TripVerdictTest` and three `TripModeTest` cases cover the departure verdict (9 December 2026).

**24 December 2026:** a change in the queue or the downloads at the very moment of departure used to end the trip without its notice;
the notice now comes from the next look, logged as `the verdict was interrupted; the next look gives it` (`TripModeTest`, 2 new).

**25 December 2026 ([ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md)):** a queued film that
is on the Pi and does not fit beside the 2 GB reserve is passed over with its reason ("it needs 6.0 GB and there is room for 5.0 GB"). It
used to be asked for at every look, once a minute, each time with a notice. Queued files share the room
in queue order, and other Pi files get what is left (`TripPlanTest`).

**25 December 2026:** the 15-minute job took its look on a background thread, so arming the trip again at that moment could
break it off with an error. It now looks on the same thread as everything else of the trip (`TripModeTest`, 1 new).

Still owed: a Compose test of the tile and page, and a live run on a phone and a Pi.
