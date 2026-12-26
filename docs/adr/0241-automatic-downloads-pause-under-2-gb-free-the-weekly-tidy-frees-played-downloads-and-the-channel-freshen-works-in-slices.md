---
title: Automatic downloads pause under 2 GB free, the weekly tidy frees played downloads, and the channel freshen works in slices
kind: adr
status: accepted
updated: 2026-12-26
---

# 241. Automatic downloads pause under 2 GB free, the weekly tidy frees played downloads, and the channel freshen works in slices

- Status: Accepted
- Date: 2026-12-12 (wave F, pack F7; the number is the pack's working number and the orchestrator renumbers if it clashes)
- Extends: [ADR 237](0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md) (the `FetchWindow` flow), [ADR 31](0031-downloads-suggest-groups-to-delete.md) (the clean-up groups), [ADR 75](0075-a-locked-download-is-kept-until-unlocked.md) (every delete goes through `LockingDownloadManager`), [ADR 238](0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md) (the background lane)

Three decisions Dewi made on 2026-12-12 after the 11 Dec 2026 ideas pass, each answered "Yes to all". The rest of each section (the
numbers, the shape, the choices the decision left open) is the builder's call, recorded so it can be changed.

## 1. Automatic downloads pause while free space is under 2 GB

### Decision (Dewi, 2026-12-12: "Yes to all")

Automatic downloads (the queue auto-downloader) pause while the free space on the download volume is under **2 GB**. A download
Dewi taps is **not** held.

### How

- **One seam, a third reason.** `QueueAutoDownloader.refused()` already answered "off" and "this network is not allowed". It now
  also answers "paused for space: 1.4 GB free, needs 2 GB", from `DownloadRoom` (`app/.../queue/DownloadRoom.kt`), which reads the
  existing `freeDownloadSpaceBytes` (`AppContainer`). `refused()` runs before every fetch, so space that runs out part-way through
  a queue stops the next fetch, not the one already running. Free space that cannot be read (`null`) never pauses anything: a
  broken reading must not stop the queue.
- **Resuming is the ADR 237 flow, with no second trigger.** `FetchWindow` gained a fourth input, `roomShort`, from
  `DownloadRoom.watch` (one read a minute, emitting only when the answer or the shown size changes). A window is open only when
  automatic downloads are on, the network allows, and room is not short; the pass the window already starts when it opens is the
  resume. The window's `describe()` and its "became allowed / refused" lines say "free space came back over the floor" and "free
  space fell under the floor".
- **It shows on the one strip.** A shell banner ("⚠️ Automatic downloads paused: 1.4 GB free, needs 2 GB", with a line saying
  they start again by themselves and a tapped download still runs) appears under every tab's header, from
  `autoDownloadsPausedForRoom` (only while automatic downloads are on, so switching them off does not leave a banner about
  something that is not happening). The queue's offline summary says "⚠️ Paused for space: N items not downloaded yet". The
  banner layout is the shared `StatusBanner`, which the polite and home-problems banners now use too.
- **Logs.** The refusal line carries `[free=… (… bytes) floor=… (… bytes)]`; so do the `pass over` and `pass done` lines.

### Numbers at Dewi's scale (newest state dump, 2026-11-14 build 0.1.918)

916 downloads take 36.7 GB. The dump does not say how much of the phone is free, so how often the floor bites is not known;
the weekly tidy below returns up to the 10.3 GB the 391 played downloads hold.

## 2. The weekly tidy frees played downloads that are no longer in the queue

### Decision (Dewi, 2026-12-12: "Yes to all")

`QueueTidy` also deletes downloads that are **played and no longer in the queue**, using the existing "finished" group of
`suggestCleanup` (ADR 31) through `LockingDownloadManager` (ADR 75). Music is never deleted, a locked download is kept, and the
playing group is kept.

### How

- **The rule is the ADR 31 groups, not a second copy.** `List<CleanupSuggestion>.finishedAndNotQueued()` (`core/domain`) is the
  overlap of the FINISHED and NOT_QUEUED groups; `DownloadedMedia.asCleanupCandidate` is the one mapping, and `LibraryViewModel`
  uses it too. Items the same tidy takes out of the queue count as unqueued, so their downloads go in the same run. The playing
  item and its group are queued by definition, so they are never candidates.
- **Undo must be real, so the delete waits for the Undo window.** A deleted file cannot come back, so the tidy does not delete: it
  records the ids and sizes in the same `TidyUndoStore` batch as the queue entries it removed, and the one-time
  `QueueTidyFreeWorker` runs when the 6 h Undo window is over. **Undo** puts the entries back in their slots and cancels the
  frees; **swiping the notification away** ends the Undo but the frees still happen (the person has seen the notice and not
  objected). `PendingDownloadDeletes.deleteSoon` (a 12 s in-process hide, committed at start-up) cannot span 6 h, which is why it
  was not used.
- **It frees the phone only; the Pi's copy stays (the coordinator's call, 2026-12-12, Claude's call and not Dewi's words).** The
  tidy exists to give back space on the phone, and the copy at home is how other devices and targets play the item; Dewi's "yes"
  was to freeing played downloads on the phone. The first build deleted both, because `DeletesAtHomeToo` (the seam every delete
  goes through) also cancels or deletes the home copy. `QueueTidy` now calls `DownloadManager.deleteOnThisPhoneOnly(id)`
  (`downloads/home/DeletesAtHomeToo.kt`), which runs the ordinary `delete` with a coroutine-context marker, `KeepsHomeCopy`, that
  `DeletesAtHomeToo` reads and honours by leaving home alone. It is still the one delete path: the same `PendingDownloadDeletes`
  to `DeletesAtHomeToo` to `LockingDownloadManager` chain runs, so the lock refusal applies unchanged, and no flag was added to
  the `DownloadManager` interface or to any other implementation. Every freed line logs `home=kept`. A delete by hand still
  removes the home copy as before.
- **Judged again before deleting.** At commit time the worker waits for the queue to load (a queue that has not loaded would make
  every download look unqueued) and re-judges every planned id: queued again, locked since, played state changed, music, or file
  already gone, and it is kept and logged as kept.
- **The tidy switch covers it.** There is no separate switch: "Tidy the queue each week" off means nothing is planned, and a free
  already planned is dropped if the switch is turned off before it runs. The Settings summary now says the tidy deletes played
  downloads.
- **Logs.** One planning line per run (downloaded, played, how many will be freed and their bytes, and what was kept for being
  queued, locked or music), up to 50 `will free <id> (size): played and no longer in the queue` lines, one `frees <id> (size)`
  line per deletion at commit time, one `keeps <id>` per item kept, and a total.

### Numbers at Dewi's scale

391 played downloads (10.3 GB), 255 of them not in the queue. The first weekly run plans those 255 (at most 10.3 GB, the exact
figure is whatever the files measure) and, 6 hours after the notification, frees whichever still qualify.

## 3. The channel freshen works in slices of 400

### Decision (Dewi, 2026-12-12: "Yes to all")

Each freshen run checks at most **400 channels**, the stalest first, and still finishes inside its 8-minute budget, on the
background lane (ADR 238).

### How

- `ChannelLatestUploads.refresh(ids, force, atMost)` orders the channels due by when they were last checked (never checked first)
  and takes the first `atMost`; the summary says how many were deferred. A channel that failed recently takes no slot.
- `freshenChannels` passes `CHANNELS_PER_RUN = 400` and logs `slice N of M (at most 400 channels a run, the stalest first):
  checked K of T channels, stale before=… after=…, oldest check age before=… after=…`, where M is the number of runs a full cycle
  takes and N is where this run sits in it.

### Numbers at Dewi's scale, and a finding

1,634 channels, so a cycle is five runs (400, 400, 400, 400, 34). The freshen runs from the 2-hourly job and on app open, so a
slice of 400 is about 200 checks an hour against the roughly 272 an hour (1,634 over the 6 h `maxAge`) it takes to keep every
channel inside `maxAge`. Put the other way round, with 2-hourly runs alone **each channel is checked about every 8 hours**
(1,634 channels at about 200 an hour), against a `maxAge` of 6 hours. This ADR does not claim the stale count reaches 0: some
channels will always read as older than 6 hours, and the number the freshen's own line prints settles where it sits. That is a
trade the "400 a run" decision makes visible, not a defect in the slicing; the levers are the slice size, the run cadence or
`maxAge`, and none was changed here.

## Consequences

- A phone that runs low on space stops filling itself, says so on every tab, and starts again without a tap.
- The weekly tidy gives space back on the phone, but only after the Undo window; the Pi's copy of a freed download stays, so
  other devices and targets can still play it.
- The freshen's work per run is bounded by 400 channels whatever the list grows to.

## Amendment 2026-12-26: 2 GB is two thousand million bytes

The floor was 2,147 million bytes and the banner called it "2 GB", while Android's own settings called the same space 2.15 GB. The
floor is now the 2 GB it says, so automatic downloads and trip mode run 147 MB further before they pause. Why every size changed:
[ADR 292](0292-the-copy-in-your-hand-comes-first-and-says-so.md).
