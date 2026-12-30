---
title: Managing downloads — cancel, retry, sort, and see what failed
kind: feature
status: shipped
area: downloads
updated: 2026-12-30
---

# Managing downloads

> 🎧 **The download of a playing item says why it creeps (2026-12-25, [ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md)).** A
> YouTube sound that plays is its own download and fills only as fast as the player reads, so its line ends in "🎧 saved as you
> play it" after the percentage, on every row, on the item's page, here and in the notification. It goes when the item is paused or is downloaded on its own.
> Tests: `ACopySavedAsItPlaysSaysSoTest`, instrumented `ADownloadSavedAsYouPlayItSaysSoTest`, `TransferTextTest`.

> 🪶 **A running download costs one read, or no write (2026-12-24, [ADR 271](../adr/0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md)).** The phone
> reads its downloads table once per change for every screen and job that watches it (`SharedDownloadRows`); a look straight
> after a write still sees it. The Pi holds a running download's bytes in memory and writes `downloads.json` for them at most
> every 30 s; a change of state, path, item or request is written at once, before anybody is told. Tests:
> `TheDownloadsTableIsReadOnceForEverybodyTest`, `ProgressIsNotWrittenEverySecondTest`, instrumented `RoomDownloadStoreTest`.

> 💾 **The download list is written before it is published (2026-11-20).** `JsonDownloadStore` (the Pi's store; the app's is Room)
> used to set its in-memory list and then write the file, so a failed write left the screen ahead of the disk until the next
> restart. It now writes first, publishes only on success, logs the failure (`dewidebug the download list … could not be
> written`) and rethrows it to the caller. See also [ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md):
> a playing YouTube audio stream is its own download, so the audio is no longer fetched twice.

> 🚚 **A film deleted while it is being filed does not stay behind (2026-12-29).** On the Pi, a delete could read the film's old
> place while the new one was already on the disk, or come between the move and the note of it: the row went and the film stayed,
> with nothing that names it. Now whoever reads `JsonDownloadStore` waits for a change in hand, `DownloadStore.remove` says where the
> file was by then and `DefaultDownloadManager` deletes it there too, and `FiledPlaces` deletes a film whose row went during its move
> (`dewidebug … was deleted while it was filed`). A film with any row at all, also one that cannot be read, is left alone. Found by a test that went red
> once and by reading, not on the Pi. Tests: `JsonDownloadStoreTest`, `AFileMovedWhileItIsDeletedTest`, `AFilmFiledWhereAnOlderOneWasTest`.

> 🗂️ **A download list that cannot be read is kept, not forgotten (2026-12-04, [ADR 213](../adr/0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)).**
> `JsonDownloadStore` used to treat an unreadable `downloads.json` as empty and the first new job wrote `[]` over it. It now
> reads the list row by row: a row that cannot be decoded is dropped and logged with its index and reason
> (`dewidebug … row N could not be read`), the others load, and whenever anything was lost (a bad row, or the whole file)
> the original is copied to `downloads.json.unreadable-<UTC time>` beside it, once per distinct content, before any write can
> replace it. On the Pi that is `/var/lib/totum-fetch/home/.totum/`. Nothing deletes those copies. The write itself is the
> shared `writeTextReplacing`, which now forces the temp file to disk before moving it into place.

> 🐛 **A Python error inside a download could crash the app. Fixed 2026-12-04.** Report `20261203T212037-3f4ae8cd`: Android had
> emptied the app's cache while the phone was downloading, Chaquopy's `TMPDIR` (`cache/chaquopy/tmp`) was gone, yt-dlp's
> `tempfile.NamedTemporaryFile` raised `No usable temporary directory found`, and the `PyException` escaped `download` and
> killed the process. The bridge now re-creates the directory before every call (`dewidebug tempdir missing, re-created
> <path>` in the report says how often Android does it), a `PyException` is turned into the bridge's failure value by one
> wrapper, and `EngineDownloadStrategy` ends any download whose engine throws as
> `❌ The downloader hit an internal error and stopped this download (<Class>: <message>)`, which is not a permanent or refused
> failure and so is retried, and the bytes fetched so far are kept for that retry ([ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md)). See the amendment to [ADR 189](../adr/0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md).
> Tests: `TempDirTest` (python), `FaultSafeBridgeTest`, `BridgeFaultTest`, `EngineDownloadStrategyTest`. At Dewi's scale (509
> downloads, the queue auto-downloading) this path is hit most often, so a transient fault now costs one retry, not the app. Since 2026-12-26 a finished file that cannot be
> put in its place ends the same way; its row used to stay "downloading" with nothing running, until the app was restarted.

> 🐛 **A download that ended at once could crash the app. Fixed 2026-10-31.** CI run of e294d360 crashed with
> `ForegroundServiceDidNotStartInTimeException` in `DownloadKeepAliveService`: `hold(true)` asks Android to start a
> foreground service and `hold(false)` stopped it, and when a download started and ended (or failed) within moments,
> the stop came before the service had called `startForeground`, which Android punishes by killing the app. Every
> start is now counted, and a release that arrives while any is pending is deferred until the service has started
> (logged `hold released before the service started … it lets go once started`). `DownloadHoldReleasedAtOnceTest`
> (device) reproduced the exact crash before the fix.


Since 2026-10-22 the download manager is its own page: Library → **Downloads** (the tile counts what is on the
phone, running and failed), with the finished list headed "On this phone" ([ADR 73](../adr/0073-the-library-is-a-hub-and-downloads-have-their-own-page.md)).

Dewi, 2026-08-07: *"improve the download manager experience ... e.g. cancel inprogress download, sort
by size, sort by other stuff etc etc etc etc etc comprehensve please"*.

Three of these were things that could not be done or seen **at all**.

## Three sections, one at a time (2026-10-31)

Dewi: *"I find the download page in the app quite difficult to use. There's like a load of failed
downloads"*. The page now opens on chips — ⏳ In progress (N) · ❌ Failed (N) · 📱 On this phone (N) — and
shows one section at a time (In progress when anything runs, else On this phone), so failures no
longer sit above everything you have. In progress holds the running downloads (bars), the ones
⏳ waiting for a free slot, and 🔁 the failures retrying by themselves ("Retry 2 of 4 in 3 min —
timeout", with Retry now; ADR 103). Failed holds only what stopped for good or ran out of retries,
with 🔁 Retry all and 🧹 Clear all. A notification opens the page at its section. ADR 104.

## Cancel

There was no cancel, and the reason was structural: nothing held the coroutine doing the fetching.
`scope.launch { … }` and the job was gone. Once a download started it ran to completion whatever you
did — on a phone, minutes and hundreds of megabytes for a video started by accident.

`DefaultDownloadManager` now holds the job per item behind a mutex, and `cancel(id)`:

- stops the coroutine (`cancelAndJoin`, so the strategy's flow really unwinds rather than being
  forgotten about). Since 2026-12-25 yt-dlp is told too, on the phone as on the Pi, so a stop ends the fetch from YouTube
  and does not only stop listening to it (ADR 189; `AStoppedDownloadLetsGoTest`, `AStoppedDownloadTest` in python,
  `YtDlpEngineContract`);
- deletes the **partial file**, which otherwise becomes invisible bytes — no record points at it, so
  nothing in the app could show it, play it or delete it;
- forgets the record and emits so notifications settle.

Cancelling something already finished is a no-op, not an error: by the time a tap arrives the
download may have completed, and that race must not throw at the person who tapped.

A job releases only its own entry when it ends (`running.remove(id, job)`, 2026-12-08, ADR 226): cancel then Download
again used to let the first job's late completion handler remove the second job's entry, so a later Cancel found nothing
and `recoverStranded()` restarted a download that was running (`ALateFinishDoesNotReleaseANewerDownloadTest`).

### The latent bug it uncovered

`delete()` on a download **in flight** removed the record while the coroutine carried on and wrote
its next progress update straight back — so the row reappeared seconds later and the bytes kept
arriving. A deletion that undid itself. Nobody had reported it because there was no way to watch a
download closely enough to notice. `delete` now stops the job first.

## Retry

A failed download had nowhere to be seen and nothing to do about it. `retry(id)` starts it over —
and fetches **the variant originally asked for**, which needed the request persisting: a finished
download states its own `audioOnly` but a failed row did not, so a retry of one of the queue's
audio-only downloads would quietly have fetched the whole video, spending several times the data on
a connection the person had already been careful about.

## A bad network pauses a download, it never fails it (2026-12-04)

Dewi's train-day reports of 3 Dec ([ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md)):
failures on a poor connection, retries that restarted from zero, and rows stuck on "starting…".

- **One retry brain.** `DefaultDownloadManager` decides every retry through `RetryPolicy`; the old `TransientRetries` and the
  auto-downloader's "retry N of 3" loop are gone. A failure carries a `DownloadFailureCause`.
- **No signal is a pause.** The row stays In progress as "⏸️ Waiting for signal · N MB kept" and goes on by itself when a
  usable connection returns; those attempts are not counted. With a connection a network failure retries at 15 s, 1, 4, 15
  and 30 minutes and then every 30 minutes for ever, and from the first step again after an attempt that got
  1 MiB further than any before it (not after a 429). Other failures give up after 30 s, 2, 8 and 32 minutes. Removed,
  members-only and out-of-space fail at once, with the reason, and drop the held bytes. **Try again now** on a paused row
  starts it at once.
- **YouTube asked us to wait is a pause too** (2026-12-25): a bot check, or a session it has rate-limited. The signed-in route is
  tried first. If that cannot help, the row says "⏳ YouTube asked us to wait · trying again at 14:32", keeps its bytes, and goes
  on when the back-off is over, however often that happens. While eight videos wait like that the queue asks for no further
  video by itself except one each hour, and goes on with them all when one lands; podcasts go on.
- **What failed is judged by its type** where there is one, and 403 or 410 count only as an HTTP status, never as digits in a
  port or a length. When the signed-in route also fails, its reason decides if it is one that passes (network, full disk, wait).
- **The bytes are kept** across failures (the yt-dlp work directory) and dropped on success, cancel, a permanent failure,
  or when untouched for 7 days or over 8 GiB.
- **A picture that is cut goes on where it stopped** on the signed-in route too (2026-12-25). Its sound is fetched first. After
  four tries in a row that each brought under 1 MiB of new picture, the sound is given and the row says "🎧 The sound is here. The
  picture stopped at 40% because the connection kept dropping"; asking for the video again goes on from there. The finished
  row on the Downloads page says the same.
  The half picture counts as space taken by that row. When YouTube refuses the picture halfway, as
  it does when the phone changes its network, a fresh address is asked for and the picture goes on: up to five times for each ask, and only
  while it gets further in between. After that the row says "… because YouTube stopped giving it", and the half picture stays.
- **Mobile data is allowed, with no daily cap.** Only the **Wi-Fi only** setting gates automatic downloads, shown as
  "📶 Waiting for Wi-Fi"; a download started by hand, and its retries, use any network.
- **"starting…" says which**: "⏳ Waiting for a slot (2 ahead)", "🔍 Looking up the stream…", the bytes so far when the
  total is unknown, or the percent. A batch's strip says how many are waiting for signal.
- **Diagnostics**: each pause, resume and give-up logs `dewidebug` lines with the cause, the bytes held and the attempts made
  with and without a network.

### After the end-of-batch review (2026-12-04, ADR 212 amendment)

Nine findings, each confirmed in the code first:

- **Offline, the queue no longer parks itself row by row.** Every waiting row used to open its own network callback and the
  system stops an app at about 100 of them. There is now one shared watch (`SharedConnectivity`), the auto-downloader holds
  its lane for a row waiting on signal or Wi-Fi (so three rows wait, not the whole queue; they all go on when the signal
  returns), allows at most eight rows in a timed-retry wait, and `applicationScope` logs an uncaught failure instead of dying.
- **A download the app lost keeps its allowance while it moves bytes.** Only a restart that did begin to fetch and moved nothing
  counts toward the two, and a wait for Wi-Fi, a signal or a turn is no restart at all (ADR 212, 2026-12-25).
- **The notification service lets go while everything is paused**, and stops itself when Android's dataSync time runs out.
- **A hold Android refused is asked for again (2026-12-25)**, once each time a Totum screen shows. A download that began in the
  background was refused the hold and never asked again, so it died with the next cleaning of memory even after Totum had been
  opened. The same for the pinned alarm board. One seam, `askAgainWhenAScreenShows`, on the app's one count of screens
  (`ScreensShown`). Report: `downloads.holdRefused`. Tests: `AskAgainTest`.
- **A copy from the Pi and a Trip Mode fetch wait for Wi-Fi through their retries** instead of retrying on mobile data
  (`DownloadOrigin.WIFI_ONLY`).
- **🔁 Download again fetches** (`DownloadManager.replace`, locked copies still ask first).
- **The Library's Downloads list shows each copy's height** (`DownloadedMedia.height`), like every other list.
- **Paused rows are called paused** in the queue summary ("⏸️ Waiting for signal · N paused") and in the shade, with the words
  the row uses. The item page shows an in-flight or paused download's line (the same `TransferText`).
- **"Trying again in 4 minutes" is now "🔁 Retrying at 14:32"**, so it does not go stale on screen. Every retry line says it
  the same way, through the one `clockTime` helper (`ui/common/ClockTime.kt`): the Transfer row, the Downloads page's
  "Retrying by themselves" rows ("🔁 Retry 2 of 5 at 14:32 — reason"), the operations strip ("⏳ Retrying 2 of 5 at 14:32:
  reason") and a Pi copy's retry line. The countdown helper (`retryWait`) and its plurals are gone.

Tests: `ManyWaitingDownloadsShareOneWatchTest`, `AnOfflineQueueDoesNotParkEveryItemTest`,
`ARestartedDownloadThatMadeProgressIsNotGivenUpOnTest`, `DownloadAgainAtAnotherHeightTest`,
`AHomeCopyStopsRetryingOnMobileDataTest`, `DownloadNoticeTrackerTest`, `OfflineReadinessPausedTest`,
`AFinishedCopyListedForTheLibraryKnowsItsHeightTest`, `ItemFactsTest`, instrumented `TransferTextTest`.

## Seeing what failed

The Library listed finished downloads and in-flight ones. A failure simply vanished from the UI while
its row sat in the database, so an episode that never arrived came with no explanation. There is now
a section for them, showing **the reason verbatim** — "members only", "no space" and "the home server
was not there" are the three things worth telling apart, and a generic "download failed" hides all
three. Each offers *Try again* or *Delete*.

## Sorting, including by size

`MediaSort` orders by what a `MediaItem` knows, and an item does not know how many bytes its file
takes — only a download does. So `DownloadSort` **wraps** the shared sort rather than restating it:
every item-based order is the same comparator every other list uses, and only the two about the file
are new. `DownloadSort.ALL` is derived from `MediaSort.entries`, so adding an option there appears
here with nothing kept in step by hand.

`SectionHeaderWithSortOptions` and `SortControl` became generic over their option type, so the menu
looks and behaves identically wherever it appears.

**Sizing happens before ordering.** The one way this can be wired wrongly and still compile: sorting
a list that does not know its sizes yet silently produces source order.

### A real bug the tests caught first

`DownloadSort.ALL` was a stored `val` in the companion object. The companion of a sealed interface
initialises **before** the nested objects it declares, so the list captured `Largest` while it was
still null — the menu really did contain `[…, null, Smallest]`. It is a `get()` now. That would have
shipped as a null entry in the sort menu.

## One stream behind all of it

The in-progress row used to print the raw media id — a downloading video appeared as `chxbS3N3Llc` —
because `observeDownloads()` gives states with no items and `observeDownloaded()` gives items only
for **finished** downloads. So anything running or failed could be counted but not named.

`observeRecords()` carries the item with its state for every row, and the Library's three sections
are all derived from it: they cannot disagree with each other, and a row that has not finished can
still show a title.

## Coverage

| Level | What it holds |
|---|---|
| JVM unit | `CancelAndRetryTest` (8) — cancel stops the strategy's flow, forgets the record and deletes the partial file; cancelling nothing is a no-op; **delete-in-flight stops it** rather than letting it write itself back; retry restarts and keeps `audioOnly`; retrying an unknown id does nothing |
| JVM unit | `DownloadSortTest` (7) — largest/smallest; every item order proven identical to `MediaSort`'s; the menu derived rather than listed; stable for equal sizes |
| JVM unit | `DownloadFilesDoNotCollideTest` (7, 2026-12-08, four seen red against the hash-code names) — two ids that hash alike get two files and deleting one keeps the other's; an old-named copy is found, deleted, and replaced at its own path with nothing left over; a file another item's record names survives a delete, also for a leftover with no record; `DownloadFileNamesTest` (3) — the digest is pinned, the old name is what it was, a new name never equals an old one |
| JVM unit | `DownloadManagementTest` (6) — in-flight rows named not id'd, failures listed with reasons, retry and dismiss |
| JVM unit | `DownloadCancelTest` (6, 2026-12-08) — the one cancel path: a group stops its phone downloads and running Pi jobs only, a finished Pi copy is never deleted by a cancel, cancel-all takes a snapshot of phone and Pi, a cancel that stops a busy Pi job is remembered, the phone notifications' Cancel all (`PHONE_ONLY`) leaves Pi jobs running (these replace the view model's own cancel and cancel-all, which ADR 219 removed as a second path) |
| JVM unit | `CancelMemoryAcrossQueueAndHomeTest` (5, 2026-12-08) — a queue pass keeps the cancel of an item the queue never held (the Pi follower relies on it), forgets one the queue held and dropped, a Pi cancel of a queued item is not fetched by the next pass, a send home by hand forgets while the queue's send ahead does not, the strip's Cancel of a Pi job is remembered; `HomeSectionCancelTest` (2) — a busy Pi row is stopped through `DownloadCancel`, a done or failed one removed; `EpisodeBatchProgressTest` — the strip's Cancel of an episode batch also stops a Pi job |
| Instrumented | `DownloadRowStatesTest` (7) — the row shows a title, the cancel button works, cancel-all appears only with more than one running, a failure shows its reason with working *Try again* and *Delete* |

## The Pi's downloads, one torrent as one row, and Cancel everywhere (2026-12-08, findings 308-310, ADR 219)

- **In progress counts the Pi.** `activeDownloads` adds every busy, non-retrying Pi job to the phone's In-progress list (marked
  🏠 Pi, with the Pi's own byte progress); a retrying Pi job joins the Retrying list. "On the Pi" now lists only DONE and FAILED jobs.
  The Library hub summary counts the same lists, so a retrying phone download is running there (it used to read as failed).
- **One torrent, one row.** Two or more files of `torrent:<hash>:<index>` fold into one group row in In progress, Retrying, Failed,
  Finished and the Pi section: "<kind emoji> finished of total files" (the emoji follows the files' kind through `KindEmoji`: 🎵 music, 🎧 audiobook, 📺 video, 📚 when they differ or say nothing; it was a fixed 📚 until 2026-12-08), a progress bar, expand to the files, and a Cancel that stops every
  file shown. `DownloadFolds` (`:core:data`) holds the rule; `ui/library/ActiveDownloads.kt` and `DownloadGroups.kt` hold the rows.
- **Cancel from every place a running download is shown**, through `DownloadCancel` (`DownloadManager.cancel` and
  `HomeDownloads.cancelRunning`): Downloads rows and retry rows, group cards, a row's progress ring, the item sheet and page, a
  torrent search result, and the notifications (per download and Cancel all). The ADR lists each place.
- **Batch D review follow-up:** the phone notifications' Cancel all stops phone downloads only (`CancelScope.PHONE_ONLY`; the
  Downloads page's Cancel all still stops the Pi too); a Pi row that is still running is stopped through `DownloadCancel`; the
  strip's Cancel of an episode batch and of a Pi job reaches the Pi; a cancel of a busy Pi job is remembered, so the queue does
  not fetch it to the phone; a group cancel logs one summary line; an item the phone and the Pi both run shows and counts once
  (`runningDownloads`).
- **A group with failed files has "🔁 Try all N failed files again" (2026-12-25, [ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md) amended),** on the phone and on the
  Pi, for its failed files only. On the phone each keeps its network rule: one meant for Wi-Fi waits for Wi-Fi. Tests:
  `AGroupTriedAgainKeepsItsNetworkTest`, `DownloadManagementTest`, `AnUnreachablePiIsSaidTest`, `DownloadGroupCardTest`.
- **Not done:** no group-level remove for finished or failed groups; a Pi-busy item in an ordinary row has Cancel in the sheet and
  item page only (the ring is phone state).
- **Tests:** `DownloadFoldsTest`, `TorrentIdsTest`, `ActiveDownloadsTest`, `CopyOffersTest`, `TorrentAtHomeTest` (JVM);
  `DownloadGroupCardTest`, `HomeJobsScreenTest`, `DownloadRowStatesTest`, `RetryClockScreensTest` (instrumented, not run: no emulator
  in the builder's session).

## A download row's title always gets the row's width (2026-12-08)

- **Bug found at CI's 320x640@160 screen:** a downloading row put its transfer text ("⬇️ Web → 📱 Phone · 25%") and the cancel
  button in `DownloadCardHeader`'s trailing slot. The unweighted text was measured before the weighted title column and took
  the width, so the title was 0 px wide and wrapped one letter per line (a row ~550 px tall).
- **Fix, through the one seam:** `DownloadCardHeader(item, status, trailing)` shows the status as its own full-width line under the
  thumbnail-and-title row; `trailing` keeps only the fixed-size Cancel button. Every download row (downloading, waiting, retrying,
  failed, group cards) uses that header or the same weighted-title shape, so they all lay out alike. Nothing is truncated.
- **Test:** `DownloadGroupCardTest` now lays the list out 320 dp wide, and "a downloading row keeps real width for its title beside a
  long status" asserts the title is one line and wider than it is tall (the title is wrap-content, so its width is the width of its words, not a share of the list; old code gave 6 px wide, about 200 px tall). Run on the emulator by the orchestrator.

## What acts on the list stays in reach (2026-12-28, ADR 326)

- **The section chips, sort, filter, Try all again and Clear** are in the page's header. They slide away on scrolling down and come back with a
  small scroll up. With TalkBack on or animations off they are the first row of the list, as before. Choosing a section starts at its top.
- **The card of an open group of files stays at the top** while its files go by, in a short form: its name, how many files, and the fold. Closing
  it there keeps your place and brings back the whole card, with its progress and its Cancel or Try again.

## A download file's name cannot be shared (2026-12-08, ADR 226)

A file used to be named from the item id's `hashCode()`, so two ids that hash alike (`"Aa"` and `"BB"`) were fetched into one
file and deleting one deleted the other's bytes. A new file is now named from a SHA-256 of the id (`DownloadFileNames`, 32 hex
characters), so two ids never share one. The files already on the phone keep their old `<hashCode>.media` name, because the
record holds the path and playing, listing and deleting read it from there. A replacement (sound to video, or an adopted file)
lands at the old copy's own path, and a delete never removes a file another item's record still names (the record goes, the
file stays, and the log says so). Logs: the `start` line carries `[file=…]`.

## Not done

- **Pause and resume.** Cancel throws the partial file away; a pause would have to keep it and the
  strategies have no notion of resuming a byte range. Worth doing, bigger than this.
- **Reordering the download queue.** Downloads start when asked and there is no queue of pending ones
  to order — the auto-downloader starts them as the play queue advances.

## Every row's download control is live (2026-09-06)

`onDownload`/`onDeleteDownload` were the only two `MediaItemRow` callbacks without an app-wide default,
so Related, Notifications and Search passed `{}` and drew a download icon that did nothing. They now
default to `LocalItemActions` like every other action (full media, as a screen's own Download tap
fetches), and a row with nothing behind them draws no control rather than an inert one. Previews keep
their `{}` and simply show no icon. `MediaItemRowKeepsActionsTest` drives the default.

## Deleting one download (2026-09-20)

Dewi: *"in the 'download' section in the app it has said I have used lots of space on my phone …
give option to delete file (the offline file) on each item please"*.

The capability was already there — and had been since the beginning. The problem was that the only
way to reach it was the trailing control, which for a downloaded item is a **green filled tick**.
Everything about that glyph says *status*: this is held offline. Nothing about it says *tap me to
free 300MB*, and its content description (`Downloaded — tap to remove`) is read by TalkBack and
nobody else. A destructive action that can only be found by guessing has not been offered.

So **"Delete downloaded file" is now a named entry in the action sheet**, added once in
`ActionSheet` and therefore present on every surface that shows one — rows, the full player, the
shorts reel — shown only when there is actually a copy on disk. That also gives it to the **queue**,
whose trailing slot is the drag handle, so its rows previously had no delete at all.

Deliberately **no confirmation**. Clearing space means working down a list, a confirm per item is
exactly the friction that stops that, and a download is re-fetchable. Every row's copy line carries
the copy's size (`📱 On this phone · Sound · 9.4 MB`, ADR 292), which is what makes the Library worth working down —
and the Library is where clearing space actually happens. (This paragraph said the other surfaces
showed no size and that the Library had its own `💾` size line; both stopped being true on 2026-12-04:
the copy line is the one place a size is written, on every list.)

### The sheet had already outgrown a short screen

Adding a thirteenth action is what exposed it, but the fault was older: `ActionSheet` opened
**partially expanded** and its content could not scroll, so anything past the fold was unreachable
with nothing to suggest it existed. At 1080x2400 "Go to channel" was already sitting on the very
bottom edge — visible in the screenshot taken to check this change, and not registered at the time.

CI caught it on a smaller emulator than this laptop's, and it reproduced here at **1080x1920 @
480dpi** (`adb shell wm size` / `wm density`), which is how the fix was checked rather than
guessed. The partially-expanded state was the half that mattered: it offsets the whole sheet rather
than constraining its content, so an inner scroll had nothing to scroll against. The sheet now
opens fully expanded AND scrolls, verified down to a 426dp-tall screen.

## Metadata learned after the download

`DownloadManager.learnFacts` fills missing facts on an existing record through the same domain rule
the queue uses (`fillingSilenceFrom`). The Room update is transactional, preserves the file, state,
variant and handle, and does not recreate a deleted record. Later download-progress writes preserve
facts already learned, so an in-flight download cannot restore its original placeholder title.
See [shared-link metadata](shared-link-metadata.md) for the background retry that uses this seam.

## Progress is written at most once a second (2026-10-14)

Report `20261014T184802` (0.1.613, *"video player page very leggy???"*): while the queue auto-download fetched 78
Pond Show items three at a time, the app ran a garbage collection every 2–3 s freeing ~185 MB each, with two
"Skipped 41/54 frames" warnings, and it stopped the second the last download finished. Every yt-dlp progress tick
(one per network block) was a Room write, and each write made every observer re-query all ~400 download rows and
recompose. `DefaultDownloadManager` now writes a `Downloading` state at most once a second per download (the
first, then one a second); started, finished and failed states are always written, and the number held back is
logged when the download ends. `DefaultDownloadManagerTest`: 1,000 ticks in a burst were each written before (the test failed), at
most 4 after.

## At most four at once (2026-10-14)

Dewi: *"limit maximum concurrent downloads to like four … so we don't smash their servers"*. Automatic queue
downloads were already three lanes; a tapped download bypassed that. `DefaultDownloadManager` now holds four
slots for every download, both pillars, whoever asked; a fifth waits and the log says *waiting for a free slot*.
`DefaultDownloadManagerTest` (six started, four ran; red on the old code).

**On a weak link, two at once (8 December 2026, [ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md) amended, [ADR 227](../adr/0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md)).**
The cap follows `NetworkHealth`: four while the link is good, two while it is `WEAK`, four again when it recovers
(`AdjustableSlots`, first come first served). A running download is never stopped to get under a lower limit. The log
says `downloads at once 4 -> 2: the link is WEAK`, and *waiting for a free slot* names the limit and the link.

⚠️ Correction to the section above: the once-a-second progress write did not end the lag. Report
`20261014T195237` (0.1.614, *"laggy just now?"*) still shows ~100 MB collections every 1–3 s and eight
"Skipped frames" while Shorts finished every 2–3 s, with the throttle visibly working. The cause is still open
and is being profiled; the progress write was at most part of it.

## Locked downloads (2026-10-22)

🔒 Lock this download (any item's sheet, beside Delete) keeps a copy from clean-up suggestions and from every delete: a delete asks "🔓 Unlock and delete" or Keep. [ADR 75](../adr/0075-a-locked-download-is-kept-until-unlocked.md).

## An unreadable copy streams instead (2026-10-22)

Report 0.1.679 ("live video not working??"): a downloaded audio copy the player could not parse
(`ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED`) was filed as "Unreachable", because Media3's parse errors are
`IOException`s, so recovery waited for a network and replayed the same file: 48 times in five minutes, which also
filled the report's buffer so only five minutes of history survived. Now a parse error, or a file the data source
cannot open, on a local file is `UnreadableCopy`: the download is marked failed ("⚠️ the saved file could not be read;
try again to fetch it fresh"), its file deleted, and the item streams. A parse error on a stream gets one fresh lookup
(`Rejected`), never a wait for the network. `AnUnreadableCopyIsNotANetworkFaultTest`, `StreamRecoveryTest`, both seen
red; verified on totum-api35 with a copy overwritten by junk in audio mode (copy marked failed, then streamed).

## Labels say what will be fetched (2026-10-22)

The item menu's plain "Download" fetched sound only for a video, while the row's icon fetched the whole video. Labels
now come from one rule (`downloadLabel`): 🎧 Download the sound only · 🎬 Download the video · 🎧 Download the song ·
⬇️ Download the whole file; the full player's menu offers both sound and video for a video; bulk, album and queue-group
downloads say sound or in full. Since 2026-10-24 anything outside the YouTube pillar says "the whole file", picture or
not: a torrent's film or a video podcast is one HTTP download that has no sound-only form, and its menu had said "🎧
Download the sound only" while fetching the film (report 0.1.709).

## Choose episodes, and resuming (2026-10-23)

A queue group's ⋮ → ⬇️ Choose episodes to download…, or a torrent result's ⬇️, opens one sheet listing every episode
(already on the phone unticked), the sound / video choice for YouTube items, and "Download N". A download the app died
during starts again by itself at the next launch, with its height, at most twice
([ADR 80](../adr/0080-choose-episodes-to-download-and-resume-interrupted-ones.md)). Since 2026-11-27 the same resume runs
at any time, through `DownloadManager.recoverStranded()`, for a row left `Downloading` with no download running it, and
the queue's automatic pass calls it ([ADR 197](../adr/0197-the-auto-downloader-counts-every-skip-and-restarts-a-download-nothing-is-running.md)).

## Sound or video, and which quality (2026-10-23)

⬇️ asks 🎧 Sound or 🎬 Video (best, 1080p, 720p, 480p), with "Remember for next time"; once remembered, ⬇️ just
downloads and press and hold asks again. Podcasts and songs download at once. One seam for every list
(`DownloadChooser`, [ADR 77](../adr/0077-a-download-asks-sound-or-video-and-quality.md)); the height is a ceiling
passed to every strategy. Tests: `DownloadChooserTest`.

Since 2026-11-06 ([ADR 127](../adr/0127-downloads-honour-the-phones-decoders-and-qualities-name-their-codec.md)) the
choice names the codec when the resolver still holds the video's ladder ("The video, 1080p · VP9"), and yt-dlp is told
to skip codecs the phone cannot decode and software AV1 (`[download] <id> yt-dlp selector ...` logs the result); the
tallest height is still taken first. The episode picker (queue groups, torrent packs, books) labels its quality chips
the same way, from the first of its items whose ladder is held.

## An upgrade keeps the old copy until it lands (2026-10-23)

Asking for the video of something saved as sound (or downloading again) fetches into its own file; the old copy and its
record stay until the new one has finished, then the new file takes the item's own path. Before, both shared one path: the
record was overwritten at the start, and a cancel or failure lost the copy.

Since 2026-12-25 ([ADR 212](../adr/0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md),
amended) a bad network **pauses** an upgrade like any other download. It used to end one at the first timeout and throw away
what had arrived, because the failure of an upgrade was settled inside the attempt and never reached the retry loop. Now:

- the old copy's row is never written while the new one is fetched, so it stays playable through every pause and restart;
- the upgrade is remembered in `download-notes.txt`, so an app that stops in the middle goes on from the bytes it had, at
  most twice without a byte moving, then it gives up;
- only a cancel, a delete or a give-up (for good, out of space, or the four tries for another reason) drops the new file
  and its parts. A give-up logs "the new download failed (…); the sound copy is kept" and the notification says it failed;
- Retry on one that failed asks for the same thing again, and the old copy stays until it lands;
- at start-up, parts that belong to no upgrade are cleared, yt-dlp's folder of parts too.

A video asked for **while its sound is being fetched** used to be dropped without a word: "already being downloaded". It
is now remembered the same way and fetched, through the same slots, once the sound has landed. The sound is fetched once.
When that sound is itself waiting (no signal, no slot, a timed retry), it gives way: its parts go and the video is fetched
instead. A cancel of the sound drops the video too. `DownloadManager.upgradesPending` names every item with a new copy on
its way, and a batch (`EpisodeDownloads`) stays on the strip until its items have left that list. Tests:
`UpgradeKeepsTheOldCopyTest`, `AVideoAskedForWhileItsSoundIsFetchedTest`, `EpisodeBatchEndTest`.

## Deleting a download can be undone (2026-11-06)

A delete from a row, a sheet, the Library or a multi-select does not touch the file at once. `PendingDownloadDeletes`
(`app/…/downloads/`, the outermost `DownloadManager`) hides the item from every download flow, says so on the shell's
snackbar with Undo (a batch is one line), and removes the file 12 s later. The pending ids are kept in their own prefs, so
an app that dies inside the window finishes the delete at the next start and nothing is left hidden for ever. Undo
brings it back with its file; a new download of the item also cancels the pending delete. A locked download is not
hidden: the usual "unlock it?" question is asked.
One Undo window serves a whole batch (2026-11-06): the files of an offer go together `windowMs` after the offer is
announced (300 ms after the last delete of the burst), not 12 s after each file's own delete, and a batch announced while
the previous window is still open waits for it, because the snackbar queue shows them one after another. Before, a long
burst of deletes could commit its first files before the Undo had even appeared. The start-up behaviour is unchanged: a
delete still pending when the app stopped is committed at the next start. The call is `DownloadManager.deleteSoon`; plain `delete` is
unchanged for clean-up cards, failed rows and "clear failed", which are already confirmed.

## Tests owed (2026-11-06 consistency sweep)

`PendingDownloadDeletes`: a burst of deletes spread over longer than the window commits nothing before the batch's
offer, one commit for the whole batch, a second batch waiting for the first window, an Undo inside the window, start-up
commit of leftovers (virtual time with the `now` parameter).

## "Best" is the best this device decodes (2026-11-27)

Report 20261123T094934: the Fire tablet downloaded 4K VP9 (2.7 GB) it decodes only to 1080p. "Video best" now has a
ceiling, `VideoCodecSupport.bestHeight()` (the highest rung of 4320…144 that a usable codec reaches; null when the top is
reachable, so a Pixel is unchanged), and the yt-dlp selector takes the capped form an explicit height builds. The
selector log carries `deviceBestHeight=`. The same code runs for "At home" through `PhoneCodecs`. A refused home
download logs that nothing falls back to the phone by itself. [ADR 194](../adr/0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md).
Test: `ABestDownloadIsTheBestThisDeviceDecodesTest`.

**Since 28 December 2026 ([ADR 313](../adr/0313-what-stays-on-this-device-is-capped-at-what-it-decodes-and-the-pi-keeps-the-best.md)):**

- The cap is on every download kept on this device: a height picked by hand, the copy taken from home, and the signed-in
  fallback route too. It counts hardware reach, and only the codecs YouTube publishes at that height, so an AVC or HEVC
  decoder that reaches 2160p no longer makes 4K VP9 look playable.
- A copy meant for the Pi has no height cap: it is for the TVs. It still avoids the codecs the asking device cannot decode.
- A YouTube copy at home that is taller than this device decodes is not streamed here; a smaller one comes from YouTube.
  Listening, casting, and anything that comes in one size are unchanged. When the stream will not play (the video is gone, or
  recovery gave up on it and no other picture is left), the taller copy is tried after all, with its picture. Only its sound plays
  if this device then turns out not to show it.

Tests: `HomeCopyRespectsDeviceReachTest`, `PlayRouteTest`, `ATallerCopyAtHomeIsTheLastWayLeftTest`, `PictureDecoderWatchTest`.

## A finished video remembers its height (2026-12-04, report #278, ADR 209)

When `DefaultDownloadManager` records a finished video copy it asks one shared `VideoHeightProbe` (`:core:cast`, ffprobe on the
first video stream) for the file's real height (since 28 Dec 2026 its shorter side, so an upright 1080 × 1920 video is 1080p;
heights stored earlier stay) and stores it in `DownloadState.Downloaded.height`: the phone's Room column
`downloads.videoHeight` (schema 30, nullable), the Pi's JSON store, and the optional `HomeJob.height`. A sound-only copy never
has one; a copy made before this change, or a file ffprobe could not read, says nothing about quality rather than guess (logged
`dewidebug … height probe failed`). Rows and the About card show it (`📱 On this phone · Video · 720p · 412 MB`), and the item page can
remove a copy or download again. Tests: `ADownloadedVideoRemembersItsHeightTest`, `JsonDownloadStoreTest`, `VideoHeightProbeTest`,
instrumented `RoomDownloadStoreTest`.

**2026-12-09 (Wave E, builder F):** an upgrade to video is not reported Done while the sound copies it replaces are all that
is on the phone: `EpisodeDownloads.fetchBatch` follows the replaced items to a non-audio copy, and a started-then-back-to-sound
item counts as failed. Test: `EpisodeBatchEndTest`.

## A resumed download is the same file (2026-12-24, [ADR 262](../adr/0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md))

A podcast host may replace a file under the same address, and a copy at home can stand in for the web's. The part keeps a note
of the size and version it was cut from; a rest that does not match is not joined on, and the next attempt starts over. Also,
on the Pi, a finished download whose row could not be written is written again until it is, and one deleted while its recovery
waits for room stays deleted. On the phone a full disk is Room's own error, not an `IOException`, so there the row still waits
for `recoverStranded()`.

## Sound only is never a film by itself (2026-12-29, [ADR 345](../adr/0345-a-sound-only-download-never-fetches-a-film-by-itself.md))

- **Where the sound is looked for:** the copy at home or the bytes of the playing stream, then yt-dlp's sound by itself, then the app's own signed-in
  route, and only when none has it the smallest film that has sound. A site with one file per video still gives that file.
- **A file far too big to be only the sound** of that length is noticed as soon as its size is known. What the app fetches by itself is stopped in its
  first bytes and deleted. What you tapped goes on, and a message says how big it is, once.
- **Under Failed** such a row says `🎬 There was only the whole film, 1.05 GB. Only its sound was wanted (at most …), so the film was not fetched`, with
  **🎬 Fetch it anyway**. 🔁 Try all again, and a group tried again, look for the sound once more and fetch no film, whatever the row failed of
  before. On the Pi's list the same words and the same rule.
- **The log says once per file what comes**: `dewidebug <id> fetches 🎧 sound by itself, format 251, webm, … by yt-dlp [asked for its sound; offered …;
  passed over: …]`. The pages say it too, see below.
- Not tried on a phone. Tests: [the list](../tests/_index.md).

## What a download is, on every page (2026-12-29, [ADR 346](../adr/0346-a-download-says-what-it-is.md))

- **On the row:** `🎧 Sound only · Opus 128 kbit/s` or `🎬 Film · 1080p · H.264`, and under it how much of how much, the speed and the time left. Before
  the file is known: `🎧 Sound only was asked for`, or `🎬 The film was asked for · at most 1080p`. A film that comes for its sound says
  `🎬 A film, for its sound · 144p · H.264`. ℹ️ stands under the ✕ of a running row, and among the buttons of any other.
- **ℹ️ Details:** codec, bitrate, container and format number, language, the route, what was tried before it, what there was to choose from, who asked,
  when it began and ended, which try this is and what stopped the last one, the network it may use, where it is kept and the space left there. 📋 Copy takes
  it all as text.
  They stay open while the download goes from one section to the next.
- **On top of the page:** how many run, wait and failed, on the phone and on the Pi, what is still to come, the space left on the phone and the mobile data
  used today. What waits for Wi-Fi, for signal or for its next try counts as waiting.
- **While a new copy is on its way** the finished row still tells the older one, and so it does when the new one fails or is cancelled.
- **📱 On this phone:** the row names the file; Details are in the row's menu. A copy from before this change says nothing of it.
- **🏠 On the Pi:** the same, from the Pi. A Pi that is not updated yet says only what it always said.
- What is known outlives a restart (`download-facts.json`, the newest 1,000 that have ended). A deleted download takes its facts along.
- Not tried on a phone. Tests: [the list](../tests/_index.md).

## Captions that could not be fetched (2026-12-30)

- A finished download whose captions did not come says `⚠️ Its captions could not be fetched` on its row, and its details say that they are tried again.
  A video that has none, and a sound-only copy for which nobody asked, say nothing.
- They are tried again when a new copy lands, and when the saved copy is played with a connection. The play that tries does not show them yet; the next
  one does. A language that was kept before stays when it cannot be fetched again.
- A sound-only copy asks for no lookup only for its captions, except then: it said that they are missing, so the play that tries looks them up.
- They are written down as owed before they are fetched. When the app goes away half-way, the copy says nothing, and the next play fetches them.
- An episode that its feed lists no longer has no captions; nothing has failed.
- `CaptionsOfDownloads` does it, and `DownloadFacts.captions` holds it, so it outlives a restart. A copy from before this change says nothing.
- Not tried on a phone. Tests: [the list](../tests/_index.md).
