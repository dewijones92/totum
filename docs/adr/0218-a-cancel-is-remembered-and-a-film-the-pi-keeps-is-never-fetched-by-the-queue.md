---
title: A cancelled download is remembered until you ask for it again, and a film the Pi keeps is never fetched to the phone by the queue
kind: adr
status: accepted
updated: 2026-12-08
---

# 218. A cancelled download is remembered until you ask for it again, and a film the Pi keeps is never fetched to the phone by the queue

- Status: Accepted
- Date: 2026-12-08
- Builds on: [ADR 197](0197-the-auto-downloader-counts-every-skip-and-restarts-a-download-nothing-is-running.md) (the
  auto-download pass and its counted skips), [ADR 75](0075-a-locked-download-is-kept-until-unlocked.md) (downloads
  go through one manager), [ADR 154](0154-jellyfin-is-browsed-and-streamed-through-the-pi.md) (`jellyfin:<itemId>`
  ids), [ADR 208](0208-a-jellyfin-item-already-on-the-pis-disk-is-never-downloaded-again.md) (a Jellyfin
  item already on the Pi is one row), [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md) (one answer
  everywhere)
- Dewi's reports of 5 December 2026 (diagnostics 20261205T173157, 20261205T173442). The shape below was chosen by the
  builder.

## Context

1. **Cancel did not stick.** A cancel stopped the fetch and removed its record. The auto-download pass is re-run by every
   queue change and asks for each queued item with no copy, so the item it had just been told to stop came back at the
   next change: four cancels in six minutes, four re-queues.
2. **A film kept on the Pi was fetched to the phone.** `hasAudioOnlyFetch` excluded only torrents. A Jellyfin film in the
   queue passed it, the pass asked for it with `audioOnly = true`, and because a Jellyfin download is the whole file
   (ADR 108) that became a full-size copy on the phone, paused or not. The pass's own `atHome` check did not catch it: it
   only matches a *finished Pi job under the same id*, and a Jellyfin item streams from the Pi with no such job.
3. **A Jellyfin search hit.** Report 20261205T173003 said a Jellyfin film played from search was treated as music or a
   podcast. The evidence does not show that: its log has `picture=YES`, the item's id, source and author are those of
   every other Jellyfin item, and the one mapping (`JellyfinItem.toPlayable`) is the only way a Jellyfin item is built.
   What the log does show is the player finding 0 track groups in an MKV (`NoTracksWatch`), which is a media-layer
   matter and not changed here. The one real inconsistency in the search path is that a Jellyfin film also held on the
   phone or at home under the same id showed the phone's or the Pi's *stored copy* of it, which has lost its
   description, instead of what Jellyfin says.

## Decision

**One predicate for "its bytes live on the home server" (`MediaItem.keptOnTheHomeServer`, `:core:domain`): a torrent or a
Jellyfin item.** `hasAudioOnlyFetch` is `!keptOnTheHomeServer`, so the queue's auto-download, its banner, the diagnostics
count, trip mode and the group choice all stop fetching such an item together; `WayOut` uses the same predicate.
`HomeDownloads.atHome` stays what it was (a finished Pi job under that id) and is asked as before. A deliberate tap on
Download still fetches the whole file. The skip is logged once per item, names the item and says why, and is counted in
the pass-skips line.

**A cancel is remembered by the download manager, in the place the other per-download facts live.** `DownloadNotes`
(`download-notes.txt`, next to the heights, resume counts and origins) gains a `cancelled` set. `DownloadManager` exposes it
as `cancelledByUser: StateFlow<Set<MediaItemId>>` and `forgetCancelled(ids)`; no Room column and no second file.

| Event | Effect on the memory |
|---|---|
| `cancel` stops a download that is running (or recorded as running) | the item is remembered |
| `cancel` when nothing was running, or cancelling a replacement that keeps the old copy | nothing is remembered |
| a cancel that stops a **busy Pi job** (`HomeDownloads.cancelRunning`: Downloads page, item page and sheet, notification, the strip's Cancel, a cancelled episode batch) | the item is remembered (`DownloadManager.rememberCancelled`), so a queued item cancelled at home is not then fetched to the phone by the next pass; a finished Pi copy is never cancelled and never remembered |
| a download asked for by hand (not marked automatic, not marked Wi-Fi only), or an item sent home by hand (`HomeDownloads.start`; the queue's own "keep ahead at home" send passes `automatic = true` and leaves the memory alone) | the item is forgotten |
| `delete` | the item is forgotten |
| a pass has SEEN the item in the queue, and a later non-empty pass no longer finds it there | the item is forgotten |
| an item that no pass has ever seen in the queue (a Pi film cancelled while copying, a Pi job cancelled at home) | kept: the queue does not decide when it is forgotten |
| an automatic download or a Wi-Fi only copy (the Pi follower, trip mode) | the memory is left alone |

The Pi follower (`HomeFollower`, copy home on Wi-Fi, off by default) reads the same memory: a finished job whose id is in
`cancelledByUser` is not copied by itself, with one logged line per job, while Copy now still copies it. The follower copies
every finished Pi job, queued or not, so the queue pass must not wipe a memory the follower relies on: it keeps the ids the
previous pass saw and forgets only `cancelled ∩ (previous queue − current queue)`. A cancel for an item that was never in the
queue therefore stays (logged once per change of count) until a hand ask or a delete clears it. There is one memory and one
test of it (`id in cancelledByUser`); the follower and the queue pass each apply it to their own list.

The pass skips a remembered item with the reason "you cancelled its download, so the queue does not fetch it again by itself;
a tap on Download still does". The queue banner counts it under "downloadable, but only if asked" (the existing
`notAutomatic` count, through `GroupDownloads.fetchesAutomatically`), so it never promises a fetch that will not happen,
and the diagnostics report gains `downloads.cancelledByYou`.

An empty queue forgets nothing and does not move the "previous queue" the pass keeps: the app starts with an empty snapshot
and a pass over it would otherwise wipe every memory before the real queue loads.

**Search shows what Jellyfin says.** In `YoursMerge`, when a Jellyfin hit shares its id with a phone or Pi copy, the row
keeps its places and takes the Jellyfin playable, the freshest and fullest form of the item.

## Consequences

- At Dewi's scale (5,857 queued, 509 downloads) the pass reads one small set per pass and, only when it is non-empty, builds
  one set of the queue's ids; a test runs 5,857 entries with all but three cancelled and expects exactly those three.
- The memory is bounded by what the person cancels and is cleaned when an item the queue held leaves it, is deleted or is asked
  for again. It survives a restart (the notes file). A cancel at home of an item that was never queued stays until then:
  one id per cancel, which is small.
- Review follow-up (8 Dec 2026, batch D): the queue pass used to forget every remembered id absent from a non-empty queue,
  which wiped a Pi-film cancel the follower relied on; and a cancel of a busy Pi job was not remembered at all. Both are
  fixed as described above (`QueueAutoDownloader.cancelledAndStillQueued`, `HomeDownloads.cancelRunning`).
- Not decided here, on purpose: the queue does not skip an item the Pi is still downloading (a separate decision).
- `FakeDownloadManager` mirrors the rule (remember on cancelling something in flight, forget on a download not marked
  automatic or Wi-Fi only, and on delete), so a test double cannot be more forgiving than the real manager.
- Not done, recorded: `BackupItem` carries no `description` for any kind, so a Jellyfin item that went through a backup, a
  pin or a Pi job shows no overview until it is searched or browsed again (backlog:
  [a backed-up item carries no description](../todos/backup-item-carries-no-description.md)); and the 0-track MKV in
  report 20261205T173003 is untouched (another builder has it).
