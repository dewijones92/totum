---
title: A tick, a poll and a badge read only what they use
kind: adr
status: accepted
updated: 2026-12-25
---

# 271. A tick, a poll and a badge read only what they use

- Status: Accepted
- Date: 2026-12-24
- Related: [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (no work per tick),
  [ADR 107](0107-a-tab-says-what-is-new-since-you-looked.md) (the badge),
  [ADR 110](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md) and
  [ADR 113](0113-an-ai-service-on-the-pi-and-health-the-pi-judges.md) (the Pi's jobs and health),
  [ADR 171](0171-repair-runs-off-the-main-thread-once-per-torrent-in-batches-and-logs-one-line-per-pass.md) (the repair),
  [ADR 213](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md) (the Pi's list on disk)
- Source: seven places found by reading the code. None was measured on a phone or on the Pi. The details are Claude's call.

## Context

A running download changes its row about once a second. A phone asks the Pi for its jobs every 2 seconds. Each of those
small events made something read, sort, hash or write everything it had: a queue of up to 6,000 rows, 800 downloads, every
episode of every show. Nothing a user sees may change except the speed, nothing may be out of date after an action, and no
download may be lost in a crash.

## Decision

1. **The metadata repair looks for candidates off the main thread, and only when what is held has changed.** A download's
   bytes are not part of what it looks at. One pass over the queue answers all six needs (`repairCandidates`).
2. **The downloads table is read once per change for everybody who watches it** (`SharedDownloadRows`). Each collection still
   begins with a read of its own, so `.first()` straight after a write sees that write. Reads are numbered as they begin, and
   a collector drops a shared read older than the last one it was given, so no list goes back in time. A list equal to the one
   before is not sent again. The app has one `RoomDownloadStore`; it had two.
3. **The Pi holds a running download's bytes in memory and writes its list for them at most every 30 seconds.** A change of
   state, path, item or request is on the disk before it is published, as before. A restart resumes from the part file and
   never reads the bytes in the list.
4. **The Pi's job list costs what has changed.** The AI service and Jellyfin are each asked at most once every 15 seconds
   (`KeptAnswer`). A check that fails or hangs is kept the same way, and while one request asks, the others get the answer
   before. Free space, stalled downloads, filing and YouTube are still read for every answer. A finished file is sized once
   per answer, and its key is hashed once until the file goes, moves or changes size (`FinishedFiles`). The AI usage log keeps
   today's tally and is read whole once a day, once per start, or when its size is not the one the service left.
5. **One show's episodes are asked for by show** (`PodcastRepository.episodesOf`), in the order the whole list has. The group
   page, a pinned show and Shuffle use it.
6. **The Podcasts badge reads ids and dates newer than its 60 days** (`observeEpisodesSince`), never whole episodes. The
   window is worked out when the app comes to the front; the count is still made against the time it is made at.
7. **A list on screen is sorted when it or its order changes** (`SortedOnce`), above 200 rows off the main thread, and travels
   with the order it is in. Podcasts, Videos and playlist pages use it. The Channel page already sorted only on a change.

## The rule for a one-shot look at the downloads

`.first()` on a store or manager flow is a fresh read, by the store's contract and not by each caller's care. These rely on it:
the queue's automatic downloads, a show's and a collection's downloads, cancel, pending deletes, clear failed, the queue tidy,
trip mode, recovery of stranded downloads, skip segments on disk, the home hand-off and follower, notified items, the
activity snapshot, taste and known items for Ask, the state dump, and the file paths a delete must not take. A new shared or
cached flow in front of the store must keep that promise (`TheDownloadsTableIsReadOnceForEverybodyTest`).

## Consequences

- A home problem about the AI service or Jellyfin can appear or clear up to 15 seconds late, or about 25 if the next check
  hangs.
- After a crash the Pi's list can show a running download up to 30 seconds behind. The part file decides where it goes on.
- ADR 107 says an audiobook's chapters never count. The database does not keep an item's kind, so the badge's check for it
  never matched a stored episode and is gone. Chapters stay out because the Archive's items carry no date.
  [Knowing them by their feed](../todos/the-podcasts-badge-reads-every-episode.md) is still open.
- **Left as it is:** a download that replaces a finished copy with a better one saves "Downloaded" on every tick, so the Pi
  still writes its list each second during one. The 2-second poll sent every job each time; since 25 Dec 2026 it sends what changed
  ([ADR 279](0279-the-phone-names-the-pi-job-list-it-holds-and-is-sent-only-what-changed.md)). Long ones and Explore still read every episode, because they use many shows at once.
- Log lines that show it in a report, each counted and none per tick: `the downloads table was read N time(s)`,
  `N progress update(s) held in memory`, `🩺 … answers from … checks`, `🔑 file keys`, `🧮 usage log read whole`,
  `🆕 the Podcasts badge watches`, and `📶 … sorts so far`.
