---
title: Offline queue
kind: feature
status: shipped
area: downloads
updated: 2026-12-29
---

# Offline queue

Everything in the queue is fetched as audio automatically, so the queue plays with no signal —
and the app says plainly how far along that is.

Dewi, 2026-08-02: *"I expect everything in the queue to have an auto download for audio and for
it to work offline … I expect the gui / labels etc to be very very clear"*.

## What happens

`QueueAutoDownloader` watches the queue and fetches the audio of every entry. Playback prefers
the local file — decided by `routeNow` in `:core:domain`, **for both pillars** — so a downloaded
item never touches the network. Leaving the queue keeps the file, and it is removed from Library like any other download. The
one automatic delete is the weekly [queue tidy](queue-tidy-up.md) (2026-12-12, ADR 241): a played download that is no longer in
the queue is deleted 6 hours after its notification, so Undo works; music, locked and queued downloads are never touched.

**A full phone pauses the fetching (2026-12-12, [ADR 241](../adr/0241-automatic-downloads-pause-under-2-gb-free-the-weekly-tidy-frees-played-downloads-and-the-channel-freshen-works-in-slices.md)).**
While free space on the download volume is under **2 GB** (`DownloadRoom`), automatic downloads do not start, a download you
tap still runs, and the shell banner says "⚠️ Automatic downloads paused: 1.4 GB free, needs 2 GB" on every tab (with the queue's
summary line "⚠️ Paused for space: N items not downloaded yet"). The shell banner is yellow, so it **hides itself after 5
seconds on screen** ([ADR 255](../adr/0255-a-yellow-banner-hides-itself-after-five-seconds-and-a-red-one-stays.md); it
stays hidden while downloads stay paused, even as the free space it quotes changes, until the pause ends and comes back or
the app is reopened; the queue summary line stays). Space is read once a minute; when it is back over the floor
the `FetchWindow` flow (ADR 237) opens and the pass runs by itself. A reading that fails never pauses.
Until 24 Dec 2026 the reading failed on every phone that had not downloaded anything yet, because it asked the downloads folder,
which the first download makes; it now asks the app's own folder on the same disk (`freeSpaceForDownloads`). The refusal line and the
`pass over` / `pass done` lines carry `free=… floor=…`.

**Never a film by itself (2026-12-29, [ADR 345](../adr/0345-a-sound-only-download-never-fetches-a-film-by-itself.md)).** The queue asks for sound only.
When yt-dlp has none by itself, the app's own signed-in route is asked, and only when that has none either the smallest film with sound is taken. A file
far too big to be the sound of that length is stopped in its first bytes. When there is nothing smaller, nothing is fetched and the row under Failed says
`🎬 There was only the whole film, 1.05 GB …`, with **🎬 Fetch it anyway**. A podcast's own file is fetched however big it is.

**One fetch per item (2026-11-20, [ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md)).**
The playing item is not fetched beside its own stream. A YouTube audio stream playing through the playback cache is its own
download: the audio is completed from the cache's bytes (only the ranges the player did not read are fetched) and copied out,
with no player swap. An item that streams and cannot be teed is left alone until it pauses, ends or another item takes over,
and is then fetched if it is still queued. A finished download never replaces a healthy stream: the switch waits for a pause, a
stall or a seek. The log says which (`tee`, `download`, `playback` lines) and the completion line gives the network bytes as a
multiple of the file. Podcast enclosures, SABR, live streams and torrents that cannot be teed are still held, and the hold line says why
(`TeeVerdict`: SABR, live, torrent, local file, or no audio stream opened through the cache). Until 24 December 2026, as far as reports show, this did not work on
a phone: the stream was filed under YouTube's own `o-…` id instead of the video's, so the sound was fetched again. It is now matched by the
exact stream the player was handed for the item (ADR 186 amended). From 27 November to 29 December no phone could make this copy at all, because the
player read through a source that did not tell the copy where the cache is (ADR 345). Not yet seen on a phone. The copy is made only from a sound a download
would choose (full quality, not volume-levelled, the language downloads look for), only with room for it, and only over a network that
download may use: an automatic one that leaves Wi-Fi half way waits for it and goes on from there.

**It is whole when the player has read it all (25 Dec 2026, ADR 186 amended).** The player reads only about 4 to 5 minutes ahead, so the download of a
long item that plays finishes a few minutes before the item does, on any network. Meanwhile its percentage follows what the cache holds, in steps
of 5 MB, never goes back, and stops at 99 % until the file is made and checked. The log (`tee`) says when it starts to wait and when it goes on.

**A video playing over HLS gets its audio while it plays (2026-11-28, ADR 186 amended).** A YouTube video that plays as one HLS playlist
(`route=hls`, the default for a shared link that opens as a video) has no audio stream to copy, so by Dewi's decision its audio is
fetched **beside the stream**, about 8% of the bytes the stream carries (35 MB beside 435 MB in the nightly's case), and the offline
copy lands while he watches. The line says so: `fetching "<title>" beside its stream, on purpose: it plays as a YouTube HLS playlist …
[route=hls]`. Nothing else changes: the finished copy still never replaces a healthy stream, and an audio-only copy does not stand in for a
video being watched.

**The hold starts when the play is decided (2026-11-28).** The queue told the downloader an item was streaming only once the player had it,
several seconds after the play began, so the playing item (first in the pass) was fetched by yt-dlp beside its own stream before the hold or
the tee existed (`ttiLcMUQq80`: download at 23:15:34.740, `PLAY wanted` at 23:15:35.379). It is now told when the route is decided
(`StreamingIntent`; log `<id> is about to stream; the auto-download is told now`), and released a moment after the call that plays it
returns if the player never took it, or 1.5 s after a pause or the end, so nothing flickers it off between the call and the player.

**A cancel sticks, and a film the Pi keeps is never fetched (2026-12-08, [ADR 218](../adr/0218-a-cancel-is-remembered-and-a-film-the-pi-keeps-is-never-fetched-by-the-queue.md)).**
Cancelling a running download is remembered (`DownloadManager.cancelledByUser`, kept in `download-notes.txt`), and the pass
skips that item with the reason "you cancelled its download" until you tap Download for it, delete it, or it leaves the
queue; the queue banner counts it as downloadable only if asked and the report carries `downloads.cancelledByYou`. A torrent
or Jellyfin item (`keptOnTheHomeServer`) has no audio-only fetch, so the queue never copies it to the phone; the skip is logged
once and counted as "no audio-only fetch". The same goes for what cannot be downloaded at all, a file on this phone or a karaoke
song. A group with nothing in it that the queue could fetch is not asked about, and its menu does not offer it (26 Dec 2026). The Pi follower (copy home on Wi-Fi) reads the same memory and does not copy a job
you cancelled by itself (one logged line per job); Copy now still does.

**Every skip is counted (2026-11-27, [ADR 197](../adr/0197-the-auto-downloader-counts-every-skip-and-restarts-a-download-nothing-is-running.md)).**
A pass ends with one `dewidebug pass skips:` line giving a count per reason (already on the phone, a local file, downloading
with or without bytes, held while it streams, no fetch address yet, in a group not downloaded automatically, finished on
the Pi, no audio-only fetch, failed for good, gave up after retries), logged only when it differs from the last pass's line, so
a 6,164-item queue is one line. A `Downloading` row with no download running behind it (a *stranded* one) is restarted at the
start of a pass through `DownloadManager.recoverStranded()`, the start-up resume made callable at any time (at most two fresh
starts, then Failed for Retry), and named in a `dewidebug stranded downloads:` line.

**Audio only, video on request.** Small, quick, and it matches how a queue is used. A full video
stays a deliberate per-item choice from the row menu.

**And only what HAS an audio-only form.** A torrent does not: the home server's audio is a live HLS
playlist, so `audioOnly = true` fetched the whole film instead (proven on a device 2026-08-06,
`copy=full`). Films are therefore left for a deliberate tap, and the banner counts them as
`2 to download by hand` rather than promising a fetch that is never coming.

**And never a Pi file.** An item already finished at home is skipped (logged once with the reason): the queue
plays it from there, and copying it to the phone is only ever a choice (ADR 110).

## Three things were wrong, and only one was the machinery

**It only ran on Wi-Fi.** The default was Wi-Fi-only, so the queue was ready offline exactly when
you were somewhere you did not need it, and the pause was completely silent. It now downloads on
any network; the setting remains for whoever wants it, and the queue states when it is what is
holding things up.

**It was never sequential**, despite its own comment saying so. `DownloadManager.download`
launches into its own scope and returns at once, so the loop fired the whole queue together —
report 0.1.313 caught **nine at once**, each crawling, competing with playback for the
connection. It became one at a time, and is now **three at a time** — see *Several at once*
below. Manual downloads are untouched either way: a tap still starts immediately rather than
queueing behind seventy background fetches.

**Nothing showed readiness.** A per-row headphones glyph was the only signal, so "is my queue
ready?" could only be answered by scrolling 77 rows and counting.

## And a fourth, found on a plane (2026-08-06)

The whole feature did not work for **videos** — which is nearly everything in the queue. Playback
asked the download store for a local copy on the podcast branch and never on the video branch, so
a downloaded YouTube item was refused in airplane mode with its file on the disk. Fixed by giving
both pillars one routing decision (`routeNow`); the full account, including the deliberate
"an audio-only copy does not replace the picture while you are watching" rule, is in
[`../todos/downloaded-video-not-played-offline.md`](../todos/downloaded-video-not-played-offline.md).

Also worth knowing: an item YouTube serves but will not let yt-dlp download (members-only —
Norvale's `AD FREE` uploads) can play with signal and never offline. The app marks these
`Online only` rather than pretending.

## Several at once, and it keeps going in the background (2026-08-31)

Dewi: *"background downloading should work for multiple files in parallel and should be rock
solid"*. Five changes, four of them about the second half of that sentence.

**Three lanes, not one.** `maxParallel` lanes claim entries from one ordered channel, so queue
order — and the playing item's place at the front of it — still decides who goes next. Three
rather than "as many as there are": these share one connection with whatever is playing, and
unbounded parallelism is what left nine crawling in 0.1.313. Most of a fetch is a yt-dlp resolve
waiting on YouTube rather than bytes moving, so three lanes drain an 80-item queue several times
faster without taking the pipe from playback. `awaitSettled` is what bounds it — a lane holds its
item until it finishes, so the limit is real.

**The process is held open while downloads run.** Downloads live in the application scope, which
lasts exactly as long as the process, and a backgrounded app with nothing playing is a cached
process Android reclaims whenever it wants the memory. Playback had a foreground service and
downloading did not, so "download the queue, put the phone in your pocket" worked only while music
happened to be playing. `DownloadKeepAliveService` (`dataSync`) is started the moment a download
begins and stopped when the last one ends; it adopts the progress notification the notifier
already posts, so there is one notification, not two. A refusal — Android 12+ blocks a foreground
service started from the background, Android 15 caps `dataSync` by the day — is logged and
downgrades to the old behaviour rather than crashing.

**A download the app died during is now retryable, not gone.** It used to be deleted at the next
launch, on the reasoning that its coroutine was gone. True, but the row vanished with it, the
partial file became bytes nothing pointed at, and nobody was told. It is recorded
`Failed("the app stopped before the download finished")` — worded so `isPermanent` cannot match
it — so Library offers Retry and the next automatic pass asks again.

**Part-fetched bytes are kept and continued.** Bytes land in a `.part` beside the target and only
move into place when whole, so a partial file can never be mistaken for a download. Next time,
`Range: bytes=N-` continues it. Appending happens **only** on a `206` from exactly the offset
asked for; a `200` (server ignored the range) starts clean and a `416` (the part outlives the
resource) drops the part. The signed-in YouTube fallback route is deliberately constructed
`resumable = false`: it re-resolves its URL each attempt and can be handed a different audio
format, and splicing two formats produces a file that will never play and that no retry can
detect.

**The gate is read before every fetch.** It used to be read once per pass, and a pass is the whole
queue — so a queue that started on Wi-Fi carried on over mobile data for the rest of it, and
switching automatic downloads off only took effect on the next one.

**A pass runs when fetching becomes allowed (2026-12-11, [ADR 237](../adr/0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md)).**
The gate was only ever read when something else started a pass, so a queue built on mobile data sat undownloaded after the
phone joined Wi-Fi, and after Wi-Fi only was switched off, until the queue next changed (the refusal lines are in five state
dumps; "fetching is allowed again" was only logged at the next queue change). `QueueAutoDownloader` now also collects a
`FetchWindow` flow (`enabled`, `wifiOnly`, `metered`; distinct, so only a real change emits) built in `AppContainer` from
`networkHealth.changes()` and the settings. Becoming allowed starts a pass and says why
(`fetching became allowed: the phone joined an unmetered network [enabled=true wifiOnly=true metered=false, before: ...]`);
becoming disallowed cancels the pass in flight, and `refused()` says why nothing is fetched. `FetchWindow.networkAllows` is the
one definition of the Wi-Fi-only rule, read by the gate, this window and the queue screen's summary. At the size of the newest
dump (about 6,700 rows, 900 downloads) a window change is one pass, the cost of one queue edit. Not seen on a device.

**Before every fetch, not every item (2026-10-30, report 0.1.762).** Until then it was read before
every item the pass looked at, fetched or not. With Wi-Fi only on, the network question is two
binder calls to Android's connectivity service, made on the main thread, and a pass runs after every
queue change; Dewi's queue held 5,739 items, so each crossover, play-instead and play-next froze the
UI for about two seconds while the pass asked the same question eleven thousand times about items it
was only going to pass over (held groups, already on the phone). Now an item is judged first, and the
network is asked only when it is about to be fetched; a failed item asks before its retry is counted,
so a failed item met by a disallowed network mid-pass keeps its retries for when the network is allowed again. On totum-api35 with 5,740 items, Wi-Fi only on
and four presses of ⏭, main-thread samples in the downloader went from 226 to 39 and in the network
check from 177 to 6. The `pass done` line now says how long the pass took, and counts only the items
it actually asked for.

The pass also runs under `collectLatest` now, so dragging something to the top of the queue takes
effect at once instead of after the pass in flight finishes. Cancelling a pass costs nothing: the
downloads themselves live in the manager's scope and carry on, and the next pass skips whatever is
already in flight.

### The bug parallelism exposed within a minute

On the first device run, three queued videos started **six** downloads. `download` asked the
*store* whether an item was already being fetched, and the store is Room: its first `Downloading`
row lands milliseconds later, so two lanes inside that window both read `NotDownloaded`, both
claimed the item, and two coroutines wrote the same file for twice the data. The claim is now
taken from the in-memory job map under the mutex that guards it.

It was reachable before parallelism too — any two things asking at once — which is why the second
test for it shares three links into the app in quick succession (Dewi: *"make sure this works also
by sharing to the app multiple urls in quick succession"*). On a device that path produced two
`already fetching … — not starting a second` lines, i.e. two duplicate downloads prevented, out of
three shares.

## What you see now

| Where | What it says |
|---|---|
| Queue banner | `All 77 on this phone, ready to play offline` · `62 on this phone · 2 to download by hand` · `73 on this phone · ☁️ 4 online only` · `60 of 77 on this phone · 17 still to fetch` · `Waiting for Wi-Fi to download 9 items` · `Automatic downloads are off · 5 items not saved`. What can only be streamed is not in "x of y" and stands at the end: `60 of 77 on this phone · 17 still to fetch · ☁️ 2 online only` |
| Queue row, fetching | `Downloading 42%`, or `Downloading…` when the server sends no length |
| Queue row, impossible | `Online only`, in words |
| Library | An in-progress section at the top, with a bar **and** a percentage |

`OfflineReadiness` (`:core:domain`) does the counting, so the screens only render. It asks `offlineStanding`, the rule collections
use, so a file of the phone itself is ready and an item with no address to fetch from is counted apart (`streamOnly`, 2026-12-25).
The page and the diagnostics report count through one `queueReadiness`. A **retryable**
failure counts as *waiting*, not as a problem — the app is still trying, and asking for a decision
that is not the person's to make would read as a broken queue on a flaky connection.

Items that can never download — members-only, removed, region-blocked — are **kept and marked**,
not removed. They still play with signal, and deleting somebody's queue items to make a number
tidy is not the app's call.

## Tests

- `OfflineReadinessTest` — the counting, including the case that bit: downloaded items plus
  permanent failures must read as *settled*, not as forever in progress.
- `QueueReadinessTest` — phone files, streams and episodes in one queue.
- `OfflineSummaryTest` (instrumented, runs on CI's emulator) — the wording itself, because that
  is what a person actually reads.
- `QueueAutoDownloaderTest` — that lanes are used and that the limit holds, that one lane still
  means one at a time, that a never-settling download does not wedge the queue, and that dropping
  onto a disallowed network stops a pass part-way, and that the network is asked about only before a
  fetch (a 5,000-item held group plus one new item asks at most twice). Since 2026-12-11 also that joining
  an unmetered network, switching Wi-Fi only off and switching automatic downloads on each start the
  downloads that were waiting, that a change which leaves fetching refused fetches nothing, and that the
  line which starts such a pass names why and the inputs (5 tests).
- `DefaultDownloadManagerTest` — two callers claiming one item start one download, and a download
  interrupted by the app stopping is left retryable with its request intact. The first needs a
  store that commits a moment late, as Room does; against a synchronous one the race is unreachable
  and the test passes against broken code.
- `QueueAutoDownloaderSkipsAreCountedTest` (6) — one summary line per pass with a count per reason, 6,164 finished items
  as one line, the same picture not said twice, and a stranded row recovered and named while a really running one is left
  alone. `StrandedDownloadsTest` (5, `:core:data`) — a row with nothing running it is started again as asked, a running
  download and one being cancelled are left alone, two recoveries at once start it once, and a metered network leaves it
  failed for Retry.
- `AnInterruptedDownloadResumesTest` — resume against a real HTTP server: the range asked for,
  progress counted from what is already on disk, a server that ignores the range, a 416, a dropped
  connection keeping its bytes, and the non-resumable route never sending a range.
- `DownloadsHoldTheProcessOpenTest` (instrumented, no network) — the keep-alive is genuinely a
  *foreground* service and is released afterwards. Nothing on the JVM can prove that.
- `AutoDownloadFetchesTheAudioTest.severalQueuedItemsAreFetchedAtOnce` and
  `SeveralSharedLinksAllLandTest` (both live) — several really do run at once in the real graph,
  and three links shared in quick succession all land and are each fetched exactly once (the last share plays as a
  video, so the test pauses it once all three are queued: a video streaming as HLS is held until it pauses, ADR 186).
- `PlayRouteTest` + `OfflineSkipsUnavailableTest` — the routing decision itself, per pillar, per
  copy variant, online and off. Reverting the 2026-08-06 fix turns 9 of them red.
- `OfflineQueuePlaybackTest` and `LiveDownloadedVideoOfflineTest` (instrumented, radios genuinely
  off) — a downloaded **video** plays from its file with no network; the live one downloads a real
  YouTube video through yt-dlp first, via CI's residential egress.
