---
title: Finished torrents at home are filed into Jellyfin by Haiku
kind: adr
status: accepted
updated: 2026-12-25
---

# 111. Finished torrents at home are filed into Jellyfin by Haiku

- Status: Accepted
- Date: 2026-10-31

## Context

Dewi: *"it downloads on the Raspberry Pi in a temporary location … when it's finished, move it into like the
Jellyfin series or movies and pick the appropriate subfolder … do some dry runs with what's already there … parent
folder, [Slow Otters], subfolder series one, existing episodes … for the new file to go to the correct node … make
sure … we can still play it from our app … the move needs to somehow trigger the Jellyfin update library thing."*
He chose "Haiku decides every time" over rules.

The library (1,611 videos on 2026-10-31) is named every way a release can be: `Slow Otters/Series 1`,
`…Pellew S01-S13 720p…/s10`, `Alston 2024 S02 720p WEB-DL…`, loose `Elderberry.2023….mkv` files, films in their
release folders. Jellyfin has online metadata off, so the names are all it has.

## Decision

- **When a torrent job at home finishes, `totum serve` files it** (`LibraryFiler`, `cli/…/serve/filing/`): it shows
  Haiku the file's name, the torrent's name and the closest folders in both libraries (their season folders and
  files, three levels deep) and every other top-level name, and Haiku answers one structured plan: episode, film or
  leave; the library; the folder (existing names reused exactly, the season folder that already holds that season
  whatever it is called); the file name.
- **The plan is checked before anything moves** (`Filing.valid`): a relative path inside the library, a plain file
  name keeping its extension, and the same SxxEyy as the file. A refused plan, a failure or a Pi not signed in to
  Claude files **by rules** instead (`Filing.byRules`: the best-matching show and its season folder, or
  "Title (Year)/Title (Year).ext"). A folder name copied with a changed separator snaps to the folder that exists
  (`Filing.snapped`).
- **A rename, not a copy**: the container mounts the whole media disk as `/media`, so the download folder and the
  library are one filesystem. It runs as uid 1000 so what it creates is pi's. A name already taken gets " (2)"; a
  folder it cannot write to leaves the file where it is, logged with the reason.
- **The app keeps finding it**: the download record's path is moved with the file (`JsonDownloadStore.relocate`),
  so `/files`, the 🏠 rows, copying to the phone and deleting all follow it. At start a record whose file is no
  longer where it says but is in the download folder is pointed at it (the mount change moved every path).
- **Jellyfin is told**: `POST /Library/Media/Updated` with the file's path as Jellyfin sees it (`/data/movies`,
  `/data/tvshows`), falling back to a full `/Library/Refresh`; the key is an API key named "Totum" in `fetch.env`.
- Only torrents, only video files, and never a sound-only copy; podcast downloads stay in `totum/` (YouTube videos
  are filed too since 2026-11-01, below).
- **Subtitles inside the file become `.srt` files beside it** (2026-11-01, Dewi: *"Jellyfin … only supports subtitles if
  it's not within the actual file … extract it … to a separate SRT file in the same directory"*), before Jellyfin is
  told, by `SidecarMaker` with ffprobe and ffmpeg, not by Haiku (it is mechanical): English text tracks (an untagged one
  only when no track claims a language), `<name>.eng[.forced|.sdh][.N].srt`, ffmpeg's ASS `<font>` styling stripped,
  identical tracks dropped, an existing sidecar left alone. Picture subtitles (PGS) cannot become text and are left.
  `totum sidecars <file…>` runs the same code on files already in the library (it replaces the Pi's hand-kept
  `~/bin/ass2srt.py`).
- A refused plan is reported to the AI service as a failure (ADR 113), so it shows on the health dashboard.

- **YouTube videos are filed too** (2026-11-01, report 20261101T092142: *"move this to the raspberry pi … the AI to
  intelligently put it in the jellyfin film or series"*; Dewi chose "Haiku decides"): a video (never a sound-only copy)
  that finishes at home is offered to the filer under its title, "from" its YouTube channel. Haiku files it only when it
  is a whole film or a whole TV episode (an SxxEyy code or "full episode" in the name; an episode with no code has its
  season and number found by a web search, or is left); clips, compilations, vlogs and essays stay in Totum's folder.
  A new show always gets a "Season NN" folder. A YouTube video is never filed by rules: with no accepted plan (Haiku
  unavailable, not signed in, or its plan refused) it is left where it is, because the rules would call a vlog a film. `totum file-check <listing> --try="<name>|<from>"` plans a new file
  against the real library without moving anything. Dry runs (3 rounds, 15 names against the 5,133-entry library):
  round 1 filed a new show with and without a season folder; round 2 left "Pond Show S01E01 … from Channel 9 Comedy" as
  a possible clip and numbered Murky Paddles from memory; round 3, all five right (Pond Show and Pimmy episodes into
  "Season 01" with the number confirmed on the web, a clip and a vlog left, a torrent film and an existing show's
  episode unchanged).

## Consequences

- Dry runs against the real library (`totum file-check <listing> --samples=N --seed=S [--rules]`: each sampled video
  is hidden, a film's whole folder with it, and the plan scored against where it really lives):

  | Run | Haiku: library / show or film / exact folder | Rules: exact folder |
  |---|---|---|
  | 40 videos, seed 1 | 40 / 40 / 40 | 29 |
  | 120 videos, seed 7 | 120 / 120 / 116 | 94 |
  | 80 videos, seed 11 | 80 / 80 / 80 | 67 |

  About 5 s a file. The first seed-7 run (117/120) found three faults that are now guarded: a folder name copied
  with `-` turned into `.` (snapped), a show missed because `01e06 Belief.avi` looked like a film (the context now
  shows both libraries), and S01E03 written as S03E03 (a different episode is refused). Of the four seed-7 misses
  left, two wrote the show's folder twice (`Succession/Succession/…`, now taken once) and two are the scoring's own
  limits: an "Extra" filed as an episode, and an episode put in its season folder rather than the per-episode release
  folder a fresh download would not have.
- 🏠 Delete at home now deletes a filed film from the Jellyfin library too, which is what "delete" said all along.
- A Haiku call per finished torrent (about 5 s, on the Pi's Claude account).
- The container can now write anywhere on the media disk; the filer refuses any target outside the two library
  roots.

Amended 2026-11-13 ([ADR 168](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md)): a late-Tracks MKV is remuxed before filing, a folder it cannot write to is replaced by a fresh clean-named one, and a failure is a home problem rather than only a log line.

Amended 2026-11-29 (report 20261129T015018-eb628f80): after filing (and on startup for already-filed downloads), `HomeFiling` pre-extracts embedded text subtitle tracks (`subrip`/`webvtt`) for TV casting in a single `ffmpeg` pass via `EmbeddedSubtitles.prepare` (sharing `PiStreams`'s `MediaTools`, serialised on `Dispatchers.IO`), so casting a downloaded film on the Pi carries captions on the very first cast without waiting.

Amended 2026-12-25 ([ADR 280](0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md)): the move is noted before it is made and the new place is saved straight after it, before the subtitles. A
filing that was stopped halfway is finished at the next start, and a film lost earlier is looked for by title, date and extension.

Amended 2026-12-25, a film filed where an older one was: when a filing lands at a path, any other record that names that exact path is
forgotten (`FiledPlaces`), and only its row goes.

- Why: a film removed outside Totum, in Jellyfin for example, left its record behind. Another release of it was then filed under the
  freed name, so two records named one file, and deleting the older one, also by deleting its old copy on the phone, deleted the newer film.
- The path had no file just before the move, so the older record's own file was already gone. No delete rule changed and no file is touched.
- Refusing to delete a file two records name was not chosen: the phone shows such a pair as one row
  ([ADR 208](0208-a-jellyfin-item-already-on-the-pis-disk-is-never-downloaded-again.md)), so a delete there would have left the film on
  the disk, which is what [ADR 226](0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md)'s
  first guard did wrong.
- A Jellyfin item that names the path is kept: it means whatever film Jellyfin has there.
- A stop at any point ends, at the next start, with the newer film named and the older record gone, because the note of the move is
  kept until the new place is saved.
- If the library's disk is not mounted while a film is filed, an older record at that exact path is forgotten though its film is still on
  that disk; the film is not deleted, but Totum no longer lists it.

Found by reading. Tests: `AFilmFiledWhereAnOlderOneWasTest`. Not run on the real Pi. Pairs made before this are
[not repaired](../todos/two-records-on-one-library-file-are-not-repaired.md).
