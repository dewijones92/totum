---
title: New uploads flow into their shuffled group, or into an inbox
kind: adr
status: accepted
updated: 2026-12-25
---

# 59. New uploads flow into their shuffled group, or into an inbox

- Status: Accepted
- Date: 2026-10-15

## Context

Dewi, 2026-10-15: he shuffles the whole Peep Show channel into the queue for mealtimes, and the channel keeps
uploading; *"is there a slick, elegant way … to pull in the new items from the channel to go in that group?"*. The
product review had also proposed a queue inbox (new items from chosen sources into the queue). Asked, he chose: one
mechanism for both; automatic and a manual pull; a new upload goes **next** in its group; every shuffle-all group,
both pillars; checks every two hours even with the app closed, **on Wi-Fi only**; inbox items in one "📥 New" group
at the end of the queue; the inbox switched on per source (page and Settings) or for every subscription.

## Decision

- `uploads/NewUploads.kt` is the one check. It keeps, per shuffle-all group in the queue (`WatchedGroup`), the
  shuffle that made it (`Pin.ShuffleAllOf`: sources, the Shorts choice) and every item id it has seen. A check reads
  each source's newest items (`LatestUploads`: a channel's public RSS feed, a podcast's feed; a channel known only by
  handle pages its uploads), and anything unseen goes next in the group through `PlaybackQueue.addToGroup(…, NEXT)`:
  straight after what is playing when the group is playing, else at the start of the group's next run ahead, else
  (the group is all behind what is playing) at the end of the group's own section (amended 2026-11-20, below).
  Newest first.
- A group that has left the queue is forgotten. A shuffle group from before this change is **adopted** from the
  Recently entry of its shuffle, with everything queued, played or started counting as seen, so only genuinely new
  uploads arrive.
- The inbox: the sources switched on (or every subscription) that no shuffled group in the queue covers. A source's
  first look only notes what exists; later uploads go to the end of "📥 New" (`inbox:new`). Every id the latest
  fetch lists is remembered (no cap: a podcast feed lists its whole back catalogue), plus up to 200 that have dropped
  out of it; a source covered by a group keeps its inbox memory current while it is an inbox source, so the inbox
  does not re-offer what the group delivered once the group leaves. Memory for a source that is not an inbox source
  is dropped, so switching the inbox on later always starts with a first look. Shorts are left out of the inbox; a group follows its own Shorts choice.
  Members-only items are left out only where the source says so: a channel's RSS feed does not, so they can arrive.
- Only subscribed sources can feed the inbox: the 📥 button shows on a subscribed page only and stores the channel id
  (`inboxKeyOf`); a chosen source no longer subscribed is logged and skipped. A check waits up to 30 s for the YouTube
  subscriptions to load and says when they did not.
- When: `NewUploadsWorker` every two hours on an unmetered network, and 20 s after the app opens unless the network is
  metered (never under instrumentation). By hand: the group's ⋮ → 🔄 Pull new uploads, on any network, with a
  snackbar saying what happened. All requests go through the polite gate (RSS is about 6 KB per channel), four at
  a time; the lock is held only to read and write the state, never across the fetches. A check waits for the saved
  queue to load first (up to 60 s, said when it gives up), so a background run in a fresh process cannot mistake an
  unloaded queue for an empty one, and a group removed while its feeds were fetched is left alone, not re-created.
  The inbox's sources are read before the lock, so a 30 s wait for subscriptions never holds a shuffle up.
- State lives in `files/new_uploads.json` (not Room, so no schema bump); settings `inboxAll` and `inboxSources` are in
  `AppPreferences`, backed up and in reports.

## Consequences

- An inbox with every subscription on is one feed request per subscription every two hours on Wi-Fi.
- A channel feed lists its newest 15 uploads, so more than 15 between checks loses the oldest of them.
- Not yet confirmed against a live feed: whether a channel's RSS lists scheduled premieres; if it does, one could be
  queued before it can play.
- Verified on totum-api35 (2026-10-15): the worker scheduled and ran, the check on opening ran, a shuffle of a
  one-video channel was watched, and Pull new uploads fetched its live feed (1 latest, 0 new). Not seen on a device:
  a real new upload arriving, and the Settings sheet.
- Logs (`uploads`): every watched group's check (latest, new, added), each adoption, each inbox source's first look,
  every failure; reports carry `uploads.lastCheck`, `uploads.watchedGroups` and `settings.inbox`.
- Tests: `NewUploadsTest`, `NewUploadsOverTheQueueTest` (the real queue), `AddedToGroupTest`, `PreferenceBackupTest`.

## Amended 2026-11-20: uploads never play next from behind the cursor

Reports of 15, 16 and 18 November: with Peep Show's 1,290-item shuffle group wholly behind the play cursor, every new
upload was put straight after whatever was playing (the `?: (place + 1)` fallback in `QueuePlace.nextSpotIn`), so
new uploads of a group that had been played through jumped ahead of the rest of the queue. Dewi chose, from two
options, that **new uploads join the end of the group's own section and never play next** when the whole group is
behind the cursor. The other cases are unchanged (the group is playing: straight after it; another item is playing
and the group has a run ahead: the head of that run; nothing playing: the head of the group; group not in the
queue: the end). The cursor moves along when the insertion is before it, as for any add.

- Cost accepted: an upload added behind the cursor plays only when the group is repeated or reshuffled, or when it
  is chosen by hand; it still counts as new and is announced by the group page.
- Logging: `QueuePlace.nextSpotIn` writes one `uploads` line per add: the index chosen, the branch taken and why,
  with the group size, the play cursor and the queue size.
- The `uploads` and `queue` tags are now in the diagnostics report's longer-kept lane (`Breadcrumbs.KEPT_TAGS`),
  so a report sent a day later still has the new-uploads decisions. The per-source lines of a check are counted, not
  listed: sources covered by a group, first looks and failed feeds are each one line naming the first five (a
  1,623-subscription inbox used to write a line per source per check into a lane capped at 1,000 lines).
- Tests: `AddedToGroupTest` (a group wholly behind the cursor, including 1,290 rows), `BreadcrumbsKeptLaneTest`.

## Amended 2026-12-25: a feed that fails, for now or for good

A channel whose feed fails for now is not read, keeps its memory and is named as failed. One whose feed is gone (404 or 410) is read from
its uploads page, with a memory of its own ([ADR 280](0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md)). Before, any failure read the page, and its older videos were queued as new.
