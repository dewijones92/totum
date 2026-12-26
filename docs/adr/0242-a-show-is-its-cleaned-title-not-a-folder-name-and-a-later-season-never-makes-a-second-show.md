---
title: A show is its cleaned title, not a folder name, and a later season never makes a second show
kind: adr
status: accepted
updated: 2026-12-12
---

# 242. A show is its cleaned title, not a folder name, and a later season never makes a second show

- Status: Accepted
- Date: 2026-12-12 (wave F, pack F8; the number is the pack's working number and the orchestrator renumbers if it clashes)
- Extends: [ADR 111](0111-finished-torrents-at-home-are-filed-into-jellyfin.md) (filing a finished torrent into Jellyfin),
  [ADR 168](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md) (an unwritable folder is skipped for a fresh one)

Dewi, 2026-12-12: *"[My lamp is mended] is not categorized properly on jellyfin. Why is that? What can we do better in the future?
It's like series 2 is a different show"*.

## Context

The incident, read from the code (the Pi's evidence is the orchestrator's, not re-checked here):

- Series 1 arrived as one torrent folder, `My.Lamp.Is.Mended.S01.COMPLETE.720p.BluRay.x264-GalaxyTV[TGx]`, files loose at its top,
  owned by uid 911, so the Pi user that `totum serve` files as could not write into it.
- On 2026-12-08 series 2 was filed. `Filing.byRules` scored that release folder 1.0 (`titleWords` cuts at `S01`) and planned
  `<release folder>/Season 02`; the Haiku prompt also said "use an existing folder exactly as written".
- `LibraryFiler.placeIn` could not make `Season 02` there, took its fallback and numbered a **sibling top-level** folder,
  `<release folder> (2)/Season 02`. Jellyfin reads every top-level folder as its own show, so series 2 was a different show.
  Only a `Diag` line recorded it; nothing reached `problems`, so nobody heard.

Two things were wrong at the root: the code knew a show by **a folder's name** (a release name was as good as a clean one, and
a numbered copy was "a fresh clean folder"), and a fallback could split a show **silently**.

Checked against the brief: `downloads.json` does **not** carry an IMDb id (it is on the phone's `TorrentResult` only, and
`BackupItem` has no such field), so a year can only come from the release, torrent or file name, or from the brain.

## Decision

1. **`ShowIdentity` is the one seam for "which show is this".** Two names are the same show when `Filing.titleWords` agree
   (non-empty) and their years do not disagree. The year is read only from the title part of a name (the first marker, when it is
   a year: `Doctor.Owl.2005.S01` and `Doctor Owl (2005)` have 2005; `Slow.Otters.S02E03.2160p.2022` has none), so a release folder
   and `Title (Year)` are one show, and `Doctor Owl (1963)` and `Doctor Owl (2005)` are two. `ShowIdentity.foldersFor` lists the
   same-show top-level folders, a **clean** one (`Title` or `Title (Year)`, no release markers, no dotted release style) before
   a release-named one. It is used by `Filing.byRules` (the old fuzzy score `>= 0.5` stays as the second choice, years permitting),
   by `PlanCheck.snapped` (the brain's show folder is snapped onto the preferred same-show folder, so a brain that invents a
   second folder, or picks a release folder when a clean one exists, is put right in code, and a season folder is matched by its
   number) and by `Filing.context` (a "Same show already in "series": ..." line first, then the nearest by score). The Haiku
   prompt says the same, in words.
2. **A new show folder is `Title (Year)`**, as a film already was: `ShowIdentity.folderName` (the year when the name carries it),
   else `Title`. The brain may add the year when it is sure of it. `Season NN` underneath. Never a release name.
3. **A folder that cannot be written never makes a numbered sibling show.** `FolderPlacer` (taken out of `LibraryFiler`) tries, for
   an episode: another **existing** same-show folder that is writable; then the **clean** `Title (Year)/Season NN` (made if it is
   not there); then, only if the clean name exists and is not writable either, a **tagged** copy of the clean name,
   `Title (Year) [totum-split]` (then `[totum-split-2]` ...). Each fallback is a `FilingProblems` entry the app shows ("⚠️ ... was
   filed into ...: ...; this show may appear twice in Jellyfin until its folders are merged (totum library tidy-shows)"), and a
   `Diag` line gives the inputs: `wanted=`, `writable=`, `chosen=`, `reason=`. A film keeps its clean-folder fallback (numbered
   `Title (Year) (2)` copies); it is a problem entry too.
   - *Why a tag, not a number or a year:* any sibling is a second show to Jellyfin whatever it is called; no name merges it. A
     number reads as a different show (that was the bug). A `[...]` suffix is the form Jellyfin's naming rules strip from a
     display name (not confirmed against the Pi's Jellyfin, see below), and the tag is a marker in `Filing`, so `ShowIdentity`
     still reads the tagged folder as the same show and `tidy-shows` finds it.
4. **`totum library tidy-shows [--apply]`** is a one-off repair, never automatic. It groups the series library's top-level folders
   by show identity (a title shared by two different years is skipped, not guessed), picks the clean folder as the target (else
   a new `Title (Year)`), and for each file of the other folders that is a video or subtitle with a season (from its `SxxExx` or
   the nearest folder named like a season) plans a move to `<target>/<season folder>/<same file name>`, reusing the target's own
   season folder names. A dry run prints every move, every file left (an extra, a sample, no season, a name already taken) and
   every move **blocked** because a folder is not writable (with its owner). `--apply` moves with `Files.move`, never
   overwriting, never deleting (emptied folders stay), then tells Jellyfin about each target folder.
5. **The record says what happened.** `downloads.json` rows gain an optional `filing` text (`EPISODE series/<folder>: <the plan's
   reason>; fallback: <what the fallback did>`), written with the new path by `JsonDownloadStore.relocate`, kept across a
   later `put`, dropped when the download starts again. An older file reads fine (the field defaults to null).
6. **Moved files do not strand their records.** `tidy-shows --apply` is a separate process from `totum serve`, and two writers on
   `downloads.json` would clobber each other, so it appends each move to `library-moves.tsv` in the data directory
   (`MoveJournal`). At its next start `HomeFiling` points every record whose file moved at its new path, then sets the journal
   aside as `library-moves.applied-<time>.tsv`. A restart of `totum-fetch` after `--apply` finishes the repair.

## Dry runs of the prompt (CLAUDE.md: anything that asks an AI)

Real Haiku through `totum file-check --try`, against a made-up listing (a locked release folder, a clean `Title (2019)` folder, a
`Slow Otters/Season 1` and a release-named `Bobbins` folder):

| File (from) | Plan | Right? |
|---|---|---|
| `My.Lamp.Is.Mended.S02E02...` (a series 2 torrent), clean and release folders both there | `My Lamp Is Mended (2019)/Season 02` | yes, the clean one |
| `Bobbins.S01E02...` (release folder only) | `Bobbins.S01.COMPLETE.1080p.WEB.H264-X/Season 01` | yes, the show's one folder |
| `Severnside.S01E01...`, none there | `Severnside (2022)/Season 01` | yes (the year is the brain's, and right) |
| `Doctor.Owl.2005.S03E04...`, none there | `Doctor Owl (2005)/Season 03` | yes |
| `Slow.Otters.S02E01...`, existing `Season 1` | `Slow Otters/Season 02` | the show right; season folder named `Season 02` beside `Season 1` (the prompt asks for the same style; it kept `Season NN`, as before this change) |

The rules (not the brain) are what the code enforces after the call: `PlanCheck.snapped` and the placer do not depend on the
brain obeying.

## Consequences

- A later season, or any episode, of a show that has a folder lands in it, however it is named; a clean folder wins over a release
  name. A show Totum has to put in a second folder is said, in the app's problems and in `downloads.json`.
- A show already split on the Pi stays split until `tidy-shows --apply` is run (and a locked folder needs its owner changed first:
  the dry run lists those moves as BLOCKED).
- Not confirmed: that Jellyfin reads `Title (Year) [totum-split]` as the same display name as `Title (Year)`; the Pi's Jellyfin was
  not reached. The tag is chosen so that it is harmless if it does not.
- `FilingProblems` entries expire after 24 hours (the existing rule); the durable record is `downloads.json`.
- Tests: `ShowIdentityTest`, `ShowFilingTest` (the incident, red first), `ShowTidyTest`, `TidyShowsTest`, `HomeFilingTest`,
  `JsonDownloadStoreTest`, `CommandParsingTest` (`:cli`, `:core:data`).
