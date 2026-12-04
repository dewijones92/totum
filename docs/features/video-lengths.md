---
title: Video lengths: every row that can have one gets one
kind: feature
area: library/queue
status: built 2026-12-04 (JVM tests; seen on the emulator, signed in, 320x640 and a taller screen; not run on the phone)
updated: 2026-12-04
---

# ⏱️ Video lengths

Report 20261203T105346 (0.1.1026), Dewi: *"why no video length?? fix inconsistencies throughout the app please"*. A subscribed
channel's 13-hour-old upload in New uploads had no length badge while its neighbours said 26:30 and 14:57.
Decision: [ADR 211](../adr/0211-every-shown-or-queued-video-gets-a-length-from-one-back-fill-that-reuses-the-long-ones-look-up.md)
(the source it reuses: [ADR 185](../adr/0185-long-ones-are-built-from-what-is-cached-and-fill-in-lengths-lazily.md)).

## What a person sees

- The compact thumbnails say it too, in a smaller chip: the Downloads card header, Up next, the mini player, the device bar and
  a pinned video card. Same source, same spoiler-shield rule, none for a live item.
- A row's thumbnail shows its length (`26:30`) wherever the row component is used. A video whose length was missing gets it a
  moment after it appears, without a reload. A row still without one shows no badge; a **live** row keeps its 🔴 LIVE badge.
- The item's Details section lists `⏱️ 26:30` once it is known.
- A spoiler-shielded row still hides its length (ADR 141).

## Where a length comes from

| Rung | Source | Cost |
|---|---|---|
| 1 | the item itself (a feed tile's clock overlay, a podcast's `itunes:duration`, a resolved video) | none |
| 2 | `VideoLengths` (`files/video_lengths.json`, kept for good) | none |
| 3 | the lookup store (`VideoResolver.knownLength`) | none |
| 4 | the player reporting a length for what plays (`LengthsFromPlayback`) | none |
| 5 | `VideoResolver.lengthCheck`, the anonymous `player` call (93 to 195 KB) | one polite-gate slot |

## How it works

- `MediaItem.wantsALength` (`:core:domain`): no length, not live, the item's own link is its own YouTube watch URL.
- `LengthBackfill` (`app/.../durations/`): rows report in when composed (`rowShown`) and out when they leave (`rowGone`); held
  400 ms, newest first, 4 at a time in the gate's background lane, at most 60 asks per 10 minutes on Wi-Fi and 10 on mobile data.
  `known` is one `StateFlow<Map>`; each row reads only its own id (`shownLength`), so a fill recomposes one row.
- Writes go through `PlaybackQueue.adoptFacts` and `DownloadManager.learnFacts`: the queue row, the library copy and the
  download record all carry it, and an existing length is never overwritten.
- Two callers asking about one video at once (a row on screen and the repairer) share one ask.
- `SharedMetadataRepair` has `Need.LENGTH` for the queue's near window (5 before, 30 after the playhead) and the downloads in
  flight, asking the same back-fill, so there is one repairer and one kept file.
- At Dewi's scale (6,100 queue rows, 1,628 subscriptions, 509 downloads) nothing walks the lot: rows on screen, what plays next
  and what is downloading are asked; everything else waits until it is met.

## Diagnostics

`[durations]` lines: `dewidebug durations: <id> learned <n>s from <source>`; `durations: N of M rows shown since launch still unknown;
filled K via {…}; asked YouTube A this run, B in the window (cap C); W waiting, H answers held back`; one line per window when the
cap is reached; a warning with the stack for a failed look-up or a failed write-back. Report vital `durations.summary`.
The `[metadata]` `pass:` line counts `length` repairs like any other need.

## Known limits

- On the 48 dp now-playing artwork (mini player and the device bar) the chip is at the top-start because the pillar badge
  holds the bottom-end corner (and a bottom-start chip ran under it); everywhere else it is bottom-end. Open question for Dewi.
- A Short's tile carries no length and a Short fills only when it is met.
- A stream that is live or has no length is set aside for an hour or six (ADR 185) and keeps no badge meanwhile.
- Torrents, Jellyfin and phone files do not ask YouTube; they carry what their source gave.
- Seen on `totum-api35` on 4 Dec 2026 (queue rows seeded with no length): the near-window rows filled through the repairer and
  a row far from the playhead filled through the back-fill, each asked once; the Queue showed 14:48, 0:19, 10:54, 12:11, 12:14,
  4:12 and 4:42. Not seen: New uploads or Carry on rows with no length (the Carry on cards looked at all carried
  one), and the phone itself.
