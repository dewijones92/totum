---
title: A Jellyfin item whose file is already on the Pi's disk is never downloaded again, and two jobs for one file are one row
kind: adr
status: accepted
updated: 2026-12-25
---

# 208. A Jellyfin item whose file is already on the Pi's disk is never downloaded again, and two jobs for one file are one row

- Status: Accepted, amended 2026-12-25 (a film whose file has gone is fetched when a person asks for it again)
- Date: 2026-12-04
- Builds on: [ADR 111](0111-finished-torrents-at-home-are-filed-into-jellyfin.md) (a finished torrent is filed into the
  library Jellyfin serves, and deleting it at home deletes that file),
  [ADR 154](0154-jellyfin-is-browsed-and-streamed-through-the-pi.md) (`jellyfin:<itemId>` ids, streamed through the Pi),
  [ADR 108](0108-consistent-everywhere-and-its-recorded-exceptions.md) (one answer everywhere)
- Dewi's reports, 4 December 2026: "being torrented twice???" and "why is that duplicate here?". The shape below was chosen
  by the builder.

## Context

A film the Pi had torrented and filed into `/media/videos/movies/...` (job `torrent:<hash>:1`) appeared in Jellyfin, and
Jellyfin items are downloadable. Downloading the Jellyfin item sent a job `jellyfin:<itemId>` to the Pi, which streamed
1.78 GB **out of its own Jellyfin** into `/media/totum/<n>.media`: two jobs, two files of the same film on one disk, two
rows in the phone's Pi list (and in the item page, search and the queue, which all read that list).

Nothing was wrong in either leg. The torrent leg was correct, and the Jellyfin leg did what any Jellyfin download does.
What was missing was any step that asks "is the file Jellyfin would stream already on my disk?" before streaming it.

## Decision

**Pi: ask Jellyfin where the file is, then look at the disk.** Before `HomeDownloads.start` takes a free-space decision or
starts a download for a `jellyfin:` id, `JellyfinHolds.pointAtLibrary` asks `Jellyfin.itemFile` (`/Items?Ids=<id>&Fields=Path,MediaSources`)
for the item's path and size, and `LibraryLookup` decides by what is true on the Pi's own disk:

| What the lookup finds | What happens |
|---|---|
| Jellyfin's path maps onto a library root (`TOTUM_JELLYFIN_MOVIES` / `_SERIES` to `TOTUM_LIBRARY_MOVIES` / `_SERIES`), the canonical file is inside that root, and it is a file | the item is **recorded as a done job on that file, with no copy**. If another job already holds the same file, the log names it |
| the path does not map, or maps to a file that is not on this disk, but Jellyfin gave a size and a job holds a file with the **same name and size** | the item is recorded as done on **that job's file**, logged as "same size and name" |
| none of that (the file is not on this disk), or Jellyfin did not answer | downloaded as before; the log says why ("not on this Pi's disk", "not checked: ...") |
| a path that climbs out of the library root (`..`) | never pointed at; falls through to the download |

The brief for this change said to "answer with that job" when a job already holds the file. The builder **records a
second done job instead of only answering with the holder's id**, for two reasons. The phone asked for
`jellyfin:<id>` and watches `jellyfin:<id>`: a job answered under another id would leave the phone's request with nothing
to follow. And the phone's other jobs (copy to the phone, the item page's "on the Pi" state, search) find a job by the id
they hold. The cost is two job records for one file, which is what part 2 folds.

**A pointer never owns its file.** `DefaultDownloadManager` takes `mayDelete: suspend (MediaItemId, File) -> Boolean`
(default: yes) and asks it before deleting a finished file in `delete`, in `adopt` (replacing an earlier copy) and in
`markUnreadable`. `JellyfinHolds.ownsFile` answers yes for anything but a `jellyfin:` id, and for a Jellyfin id only when
the file is inside the download folder and no other job records it. So cancelling or deleting a `jellyfin:` job that points at
a library file, or at a torrent's not yet filed file, **forgets the job and leaves the file** ("left <path> in place: it is
Jellyfin's own file, not ours to delete"). Deleting the **torrent** job still deletes the file as ADR 111 says; the
pointer's file is then gone and `forgetGone` drops the pointer the next time jobs are read.

**Phone: one row for one file, in one place.** The Pi puts `HomeJob.fileKey` (the first 16 hex characters of the SHA-256 of
the file's canonical path) on every finished job; an old Pi sends none, and a job with no key is never folded. The phone's
`HomeJobFolds.rows` (`:core:data`) takes the jobs and returns one row per file: the row acts on the job that **holds the bytes**
(a non-Jellyfin job if there is one, so a delete or a copy goes to the job that really owns the file) and shows the
**Jellyfin item's title and artist**, because "A Made Up Film" reads better than a release name. Order is kept. The phone's
`HomeDownloads` keeps both views: `jobs` (every id, for every by-id lookup: the follower, the strip, the item page's lookup of
its own id) and `rows` / `rowsRead` (one per file), and the Library's 🏠 section, the trip's Pi files, search holdings
(`HomeHoldings`) and the follower's auto-copy read `rows`. The storage meter and the auto-copy count a file once, and the
follower does not copy a second name for a file whose other name is already on the phone. The fold is logged
(`dewidebug home dedupe: 2 job(s) shown as 1 row(s); one file each: ...`) only when it changes.

## Amendment, 2026-12-04 (end-of-batch review): a library that is briefly away, and the Pi's own copy

- **A pointer is forgotten only when its library is really there and the file has been gone for 2 minutes.** `forgetGone` ran on
  every `jobs()` read and dropped any pointer whose file was not a file, so a library disk that was briefly unmounted (a USB
  re-enumeration, a NAS spinning up) made the Pi forget every pointer, and the next request for each film downloaded a duplicate,
  the outcome this ADR exists to prevent. Now `JellyfinHolds.forgetGone` first checks the library root a pointer sits in
  (`LibraryLookup.rootOf`): a root that is not a folder, cannot be listed or is EMPTY (an unmounted disk leaves its empty mount
  point behind) skips that pointer and says why (`... not forgotten: the library folder <root> is empty`); and a file that is
  missing under a healthy root is noted with the time it was first missed and forgotten only after `FORGET_AFTER_MISSING_MS`
  (2 minutes) of reads that still miss it. A file that comes back clears the note. A film deleted on purpose therefore stays
  listed for up to 2 minutes (a request for its bytes answers 404 meanwhile). An emptied library keeps its stale pointers until a
  file appears there again; the log line says so each time it changes.
- **A request for an item the Pi already holds as its own copy leaves that copy alone.** `HomeDownloads.start` calls
  `pointAtLibrary` first for every request, and only a `Downloading` record was protected, so asking again for a `jellyfin:` item
  whose own `<n>.media` copy was already `Downloaded` replaced the record with a library pointer: the copy stayed on disk with
  nothing tracking it, so it was never deleted (a disk leak). A `Downloaded` record whose file is in the download folder now
  returns without touching it, and the download manager decides (it does nothing when the copy already covers the request, and
  fetches when it does not, for example a sound-only copy and a request for the picture).
- **A pointer records what was asked for.** `store.put`'s third argument is the request's `audioOnly` ("what was ASKED FOR"); the
  pointer wrote `false` whatever was asked. The pointer's own state stays `audioOnly = false`, which is true of the file (the whole
  film) and means it covers every later request.

## Amendment, 2026-12-25: a person who asks again for a film whose file has gone gets it

A film the Pi fetched and filed itself keeps its record when its file is removed outside Totum, in Jellyfin for example. Asking for
the same release again was answered "started" from that record, and nothing was fetched. The person was told something untrue.

**`HomeJobRequest.byHand` says that a person asked.** The phone sets it on everything but keep-ahead (`automatic`), and an ask that
waited in the outbox keeps it. An old phone sends nothing, which reads as `false`; an old Pi ignores it. With `false` nothing changed.

**One judgement, `MissingFiles`, for both questions.** It holds the rules of the first amendment (the library folder is really there,
and the file has been missed for 2 minutes). The sweep of Jellyfin pointers asks it as before and forgets exactly what it did, when it
did. The sweep now also notes when a film the Pi filed itself was first missed, and never forgets one. An ask by hand
(`JellyfinHolds.askedByHand`) then finds:

| The record and its file | The answer to an ask by hand |
|---|---|
| the file is there and covers the ask | accepted, nothing fetched, and a full disk is no reason to refuse it |
| gone | the row is dropped and the film is fetched as new, if there is room; with no room it is refused and the row stays |
| missed for less than 2 minutes | refused: "⏳ Its file went missing a moment ago ... Ask again in 2 minutes" |
| the library folder is missing, unreadable or empty | refused: "💽 The Pi's film disk seems to be away ..." |
| no record, sound held and the picture asked for, or a file missing from the download folder | as before |

**One more check, for an ask only: a film filed earlier has to be there.** A film filed while the disk was away lands on the mount point,
which is then not empty and passes for the disk. So of the other films recorded under the same folder, at least one that landed no
later than this one must be a file. Only when none is older will a newer one do, and with no other film recorded nothing is checked.
"Any other film" would not have been enough: the one on the mount point has a record and is really there.

A refusal is told to the person: at once, or as a notification when the ask had waited for the Pi. The disk is judged when the ask
arrives, not when it was made.

**Limits.** Asking for the *oldest* film while the disk is away and a newer film sits on the mount point still fetches it. If every older
recorded film was removed, the disk is taken to be away although it is not; deleting the row and asking again is the way out, and the text
says so. A Jellyfin item's 2 minutes start when a job list is read, not at the ask. On a Pi without Jellyfin the library folders are not
known here, so the record answers as before.

Tests: `:cli` `AskingAgainForAFilmWhoseFileWentTest`, `:app` `SendHomeOutboxTest`. Not run on the real Pi.

## The reverse case: a torrent finishing for a film whose Jellyfin item is already downloaded

**Not merged by this change, on purpose.** The torrent is a request for new bytes, and the Pi cannot know the file is the same
film until it has been fetched and filed. After filing, the torrent's file is placed in the library next to Jellyfin's own file;
`LibraryFiler` never overwrites, so a second file of the same film appears as `... (2).mkv`, which Jellyfin lists as another
version of the film. There are then two files, and `fileKey` differs, so the phone shows two rows. Avoiding that means refusing
or replacing a finished torrent, a behaviour change to shipped filing (ADR 111) that Dewi has not asked for, so it is recorded
here and left to him. The common order (a Pi torrent first, then the Jellyfin item) is the one fixed.

## Consequences

- **Dewi's scale** (about 5,857 queue items, 1,623 subscriptions, 509 downloads): the fold is one pass over the jobs per
  refresh (509 jobs, a group-by on a string key), and it reads nothing from the queue. On the Pi each finished job costs one
  `canonicalPath` per poll (509 per poll, no file read; the size and time were already read per job), plus one Jellyfin
  request per `jellyfin:` start, never per poll. The lookup runs only when a `jellyfin:` item is started.
- **Wire**: `HomeJob.fileKey` is an optional field with a null default, so an old phone ignores it and an old Pi sends none;
  both keep working, with the old two-row behaviour.
- **Not done**: `PUT /files` (the phone sending the Pi a file it already holds) is not changed. Nothing in the app was found
  that uploads a `jellyfin:` item (the phone holds no copy of a Jellyfin film before the Pi does), so it was left alone; an
  upload for one would still land in the download folder as before.
- **Observed, not changed**: a pointer job finishes at once with no "ready at home" notice, because the job never ran. The
  film was already there, so nothing new is ready; if Dewi wants the toast anyway it is a follow-up.

## Evidence

- `:cli` `HomeJellyfinDedupeTest` (13): a held file starts no download, both jobs done with one key, a library file with no
  job recorded with no copy, a file this Pi cannot see downloaded as before, a Jellyfin that does not answer logged "not
  checked", a path escaping the library never pointed at, same size and name, a different size not the same file, deleting a
  pointer keeps the library file, deleting a pointer keeps a torrent's unfiled file, deleting the torrent deletes the file and
  forgets the pointer, a pointer whose file has gone forgotten, an owned Jellyfin copy still deleted. Seen failing first against
  the unchanged Pi (9 of 12 then red; with the new check stubbed out, `expected:<DONE> but was:<DOWNLOADING>` and `expected:<.../A.Made.Up.Film.2026.1080p.x265.mkv> but was:<null>`;
  with the ownership check stubbed to yes, `the film is still in the library`).
- `:cli` `HomeJobFileKeyTest`; `:core:data` `DefaultDownloadManagerTest` (`mayDelete`), `HomeJobFoldsTest`; `:app`
  `HomeDownloadsTest` (rows, meter, auto-copy).
- Not run against a real Jellyfin or the real Pi; the Jellyfin answer is a stub of its `/Items` reply.
