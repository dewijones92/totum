---
title: Shared links recover their titles after an offline arrival
kind: feature
status: shipped
area: queue/downloads
updated: 2026-12-24
---

# Shared-link metadata

Report `20261005T062054-903c8da3`, v0.1.558 / `73b5db8`, Dewi: "title not downloaded???".
The share for `4kKd9-vCPts` arrived during a DNS failure, so its title was the placeholder
`YouTube video 4kKd9-vCPts`. The audio downloaded successfully at 07:16:50; subsequent plays
routed to that local copy and never resolved metadata, leaving the placeholder in both stores.

`SharedMetadataRepair` runs in the application scope. It observes placeholder entries from both
the queue and download records, waits for a validated network, and describes them through the
existing `VideoPlaybackLauncher`/`VideoResolver`. It never holds up playback of a local file.
Failed lookups retry after 30 seconds without needing a queue edit. Changes to the candidate list
cancel obsolete work; an item no longer held in either store is not repaired. Since 2026-12-24
([ADR 271](../adr/0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md)) candidates are looked for off the main thread, in one
pass, and a download's progress does not start a look (`ADownloadTickDoesNotScanTheQueueTest`).

The queue and download record fill only missing facts through `fillingSilenceFrom`. File paths,
audio-only flags, handles and download states survive. Repairing an already-downloaded item does
not download its bytes again. Existing placeholder downloads are candidates on the next launch.

Repair at a big queue's scale (2026-11-14, report 20261114T050301, v0.1.918: 5,857 queue rows, 114 torrent rows
from 8 torrents). The application scope is the main thread and a lookup's reply was read on it, so every poster lookup
threw `NetworkOnMainThreadException`; every lookup now runs on `Dispatchers.IO` (`off`), and only the adoption and the
download write come back to the caller. A pass asks for a poster once per torrent name (30 files of one torrent are
one lookup, a failure is shared too), works in batches of 20 rows with a second between batches, and checks the
network before each batch. The `[metadata]` trail is one `pass:` line per pass (rows due of the candidates,
repaired/none/failed per need, poster lookups and reuses, gave up and retrying, failure reasons by class name,
batches, time, a few examples) and one warning with the stack for the first failure of the pass, never a line per
row. Coverage: `SharedMetadataRepairTest` on the JVM; `RoomDownloadStoreTest` for actual persistence,
preserving facts across an older download write and refusing to recreate deleted rows.

## 2026-11-27: rows with no views learn them too ([ADR 192](../adr/0192-one-watch-page-parse-fills-views-everywhere.md))

233 of 234 `shared` queue rows had no view count. `SharedMetadataRepair` has a fifth need, `VIEWS`: a video or song row
near what plays (5 before, 30 after) or a download with no `viewsText`, asked through the same `/next` read that gives the
date (`factsOf` replaced `dateOf`), so a row lacking both costs one request. A date is filled only when the row has none and
is not a song; views only when it has none. It is ADR 171's repair: batches of 20, a second apart, off the main thread, two
tries. On a 5,857-row queue it asks for 36 rows, not 5,857 (`SharedMetadataRepairTest`). The `pass:` line adds
`watch page gave dates=N views=N`.

## 2026-12-04: rows with no length learn it too ([ADR 211](../adr/0211-every-shown-or-queued-video-gets-a-length-from-one-back-fill-that-reuses-the-long-ones-look-up.md))

`SharedMetadataRepair` has a sixth need, `LENGTH`: a YouTube video row near what plays (5 before, 30 after) or a download that
is running, with no length and not live, asked through `LengthBackfill.lengthOf` (the kept lengths, the lookup store, then the
polite gate), the same source the rows on screen use. Same batches, gaps and two tries; the `pass:` line counts `length`. On a
5,857-row queue it asks for 36 rows plus the running downloads (`SharedMetadataRepairTest`). See [video-lengths.md](video-lengths.md).
