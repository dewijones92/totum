---
title: An MKV whose Tracks come last is read from the SeekHead in the one extractor chain, and an empty track list is told even while the clock runs
kind: adr
status: accepted
updated: 2026-12-24
---

# 223. An MKV whose Tracks come last is read from the SeekHead in the one extractor chain

- Amended 2026-12-24: Media3 1.11 makes the same detour itself (see the end)
- Status: Accepted (proved on `totum-api35` against a replica of the real file; not yet played from a phone)
- Date: 2026-12-08
- Amends: [ADR 164](0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md) (what Media3 does with Tracks at the end, and
  the toast's words), [ADR 179](0179-a-silent-cast-moves-to-the-next-codec-and-an-unmeasured-tv-gets-h264-first.md)
  (`NoTracksWatch` does not speak while the file is playing), [ADR 168](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md)
  (the remux at filing covers only files filed after 13 November)

## Context

Finding 299, report 20261205T173003-a723b0d8: a Jellyfin film opened from search played with no picture and no sound while the
clock ran. The service's own player had `0` track groups and `getTracksAvailable=true`, so the empty list was real, not the
controller's view of it.

The stream is Jellyfin's `static=true` original through the Pi's `/jellyfin/stream/<id>.mkv` proxy (ranges kept). Read from the Pi
with `ffprobe`, `mkvinfo` and `xxd` (read only): the file is a 5.5 GB MKV filed on 7 November, six days before ADR 168 made the Pi
remux a late-Tracks MKV at filing. Its layout is EBML header, Segment, a SeekHead that names Info, Cues, Tags, Chapters and
Tracks, the first Cluster at byte 12 703, and then Cues, Tags and a 7 509-byte Tracks as the last elements of the file (Tracks at
5 507 975 572 of 5 507 983 081).

What Media3 1.10.1 does with it, measured on the emulator over a replica of that file (its first 4 MB and its last 3 MB, the rest
served as zeros by a range server on loopback; `ARealFilmWhoseTracksComeLastTest`):

- At the first Cluster `MatroskaExtractor` jumps to the Cues the SeekHead names, builds the seek map, and returns to the Cluster.
  The Tracks sit after the Cues, so the detour never reaches them.
- A real `ExoPlayer` through the bare chain prepares with **0 track groups**: ready, a running clock, nothing to render.
  Through the Totum chain with the change below it prepares with 2 (`video/hevc`, `audio/eac3`).
- ADR 164 recorded that a small local MKV "finds the track list because it reads on until it reaches it" and said the real case
  was not reproduced. It is reproduced now: the real extractor does not read on, it stops at the seek map.
- ADR 179 took the 5.2 s to 7.7 s position of "a Spinal Tap MKV served by the Pi" as proof the file was fine and silenced
  `NoTracksWatch` whenever the clock advanced. That is the same 5.5 GB film (ADR 168 lists it as the torrent's main file); the two copies were not compared byte for
  byte. An empty track list plays exactly like that, so the "false positive" was very likely this bug, and the rule meant to
  prevent a false toast hid the true one.

## Decision

- **One wrapper in the one chain.** `TracksFromTheSeekHead` wraps every `MatroskaExtractor` that `totumExtractors()` builds, so a
  Jellyfin stream, a torrent stream, a Pi file and a downloaded file all take it (the service's media source factory and the
  cast audio engine are the only two places the chain is used). It peeks 4 KB first and only grows the window (x4, capped at 64 KB)
  while `MatroskaHead.read` answers `NeedMore`, i.e. while an element or id it needs runs past the bytes peeked so far. It reads
  the EBML header, the Segment and the SeekHead, and decides (`MatroskaHead`): Tracks before the first Cluster (no change),
  Tracks after it and named by the SeekHead (detour), anything else (no change, logged with the reason). The verdict is taken the
  moment a Tracks or Cluster id is seen, so an ordinary file (SeekHead, Info, Tracks within a few hundred bytes) decides from
  4 KB and no stream waits for 64 KB before it can start (a low-bitrate Opus/WebM on a weak link can be 10 s of audio in 64 KB).
  `NeedMore` is kept apart from `Unreadable`: at the cap, at the end of the file or at a short read `read(..., complete = true)`
  turns a still-missing answer into `Unreadable`. The `no Tracks detour` and `Tracks come after the first Cluster` log lines say
  how many bytes had been peeked when the verdict was taken.
- **The detour is three reads.** The head up to the first Cluster (through `BoundedInput`, so the extractor reads the header,
  Segment, SeekHead and Info and stops at the Cluster); the Tracks element the SeekHead names, bounded at its own end, which makes
  `endTracks` fire; then back to the first Cluster, where Media3's own Cues detour and playback carry on as before. Every step
  goes through `RESULT_SEEK`, which `ProgressiveMediaPeriod` honours by reopening the data source at the position, so it is a ranged
  request and works over the Pi's proxy. A Tracks element over 8 MB, one the SeekHead mislocates, or an extractor that refuses
  it gives the detour up (`giveUp`: logged with why, `inner.seek(clusterAt)` and a `RESULT_SEEK` to the first Cluster, so the
  file carries on from there as it did before this change).
  **A seek that arrives mid-detour does something different** (`TracksFromTheSeekHead.seek`, corrected 2026-12-08: the first
  wording said it too "carries on from the first Cluster"): it drops the detour (`Tracks detour dropped: a seek to N arrived in
  phase=...`, the phase becomes `DONE`) and hands the seek to the extractor, which carries on from the position that was asked
  for. It does NOT return to the first Cluster, and the Tracks are never read. A seek to position 0 in the starting phase is
  the load's own opening seek and is kept. This is acceptable because ExoPlayer cannot seek a period before its tracks are
  known (Media3's `ProgressiveMediaPeriod` is prepared only after the tracks and the seek map arrive, and the detour's own
  steps are `RESULT_SEEK` replies that it honours without calling the extractor's `seek`), so no user seek can arrive while the
  detour is running; the only way to reach this branch is a load restarted at a position (for example after an error), and
  there the file simply plays as it did before this change, with `NoTracksWatch` to tell it if the track list stays empty.
  That reasoning is the orchestrator's brief, not something re-proved here: no test starts a load mid-detour on a device.
- **Logged with its inputs** (`Diag`, tag `mkv`): the cluster and Tracks positions and the file length, the detour's duration, and
  every reason for not detouring or giving up.
- **`NoTracksWatch` speaks while the clock runs.** It stays silent only when the controller cannot read tracks at all
  (`COMMAND_GET_TRACKS` unavailable, so an empty list means nothing). A player whose tracks are readable and empty is told as
  `PlaybackProblem.NoTrackList` even when `isPlaying` and the position moves. The check line now logs `isPlaying`, whether the
  clock advanced, and whether tracks are readable, and the warning carries the same.
- **The toast's words** drop "The Pi will repair it when it is filed": true only for files filed after ADR 168, and this film was
  not. The cast message (`CastFailures.TRACK_LIST_AT_THE_END`) now says the same words as the toast ("this file's track list is
  at its end, so this phone can't read it").

## Rejected

- **Fall back to a Jellyfin remux or transcode stream when a direct stream yields no tracks.** The remux the Pi has is audio
  only, a Jellyfin HLS fallback would transcode audio on a device that already decodes it in software, a route through the Pi
  needs a deploy, and it would cover Jellyfin only while torrents, Pi files and downloads need the same cure. The extractor is
  the seam all of them already share, and the file is not wrong, so nothing needs rewriting.
- **Read on until the Tracks arrive** (what a small file does): five gigabytes before a first frame.

## Consequences

- A film filed before 13 November prepares in three ranged requests instead of preparing empty. The first request peeks 4 KB
  (up to 64 KB for a head with a large element before the first Cluster), so a Segment whose first Cluster is further in than
  64 KB (a large attachment before the first Cluster) is logged as "an element ... runs past the first N bytes" and behaves as
  before.
- Still unreadable: a late-Tracks MKV whose SeekHead does not name its Tracks (`no SeekHead names the Tracks` in the log). Only
  `NoTracksWatch`'s toast helps there. A Pi-side one-off repair of the library's older MKVs would still be worth having.
- When playback reaches the end of the file the extractor reads the Tracks element a second time; Media3 re-announces the same
  track ids, which `ProgressiveMediaPeriod` reuses. Not exercised past the end of a 5.5 GB film.
- `StampsFrameRate` and `FramedAvi` now share `DelegatingExtractor` / `ForwardingExtractorOutput` with the new wrapper: three
  extractor wrappers, one copy of the pass-through.

## Verification

- Host: `MatroskaHeadTest` (the head parse, six cases), `TracksFromTheSeekHeadTest` (a Matroska-shaped fake: tracks found
  without reading the clusters, the reopen sequence tracks, first Cluster, Cues; tracks-first takes no detour; an unnamed or
  mislocated Tracks does no harm; a seek drops the detour), `NoTracksWatchTest`.
  Red first: with the wrapper bypassed the fake read 207 758 bytes of a 207 192-byte cluster region; with the old silence rule a
  readable, empty, advancing player gave `expected:<1> but was:<0>`.
- Device (`totum-api35`, `:core:playback` instrumented, run with `am instrument`): `AnMkvWhoseTracksComeLastTest` (the real
  extractor over a 2 MB virtual film: bare Media3 finds `[]` after 312 bytes, the Totum chain finds both tracks after 78 KB) and
  `ARealFilmWhoseTracksComeLastTest` (the replica of the real film, over HTTP with ranges: bare chain `tracks=[]` and 0 groups in
  ExoPlayer; Totum chain `[audio/eac3, video/hevc]` and 2 groups; requests `from 0`, `from <Tracks>`, `from <first Cluster>`).
  The red run of each was the chain with the wrapper removed.
- Not done: the real stream through the Pi's proxy to a phone, and a full play to the end of the real film.

## Amendment (2026-12-24, Media3 1.11.1)

`MatroskaExtractor` 1.11 follows a SeekHead entry for Tracks that lie after the first Cluster by itself (`maybeSeekForTracks`,
read in its source), so the "bare chain finds nothing" measurements above are true of 1.10.1 only, and the two tests that pinned
them now expect the bare chain to find the tracks. `TracksFromTheSeekHead` stays for now: it still runs first, and it alone caps
the size of a Tracks element, gives up to the first Cluster and logs why. Whether upstream's detour can replace it is a separate
question, because it must be answered with a replica of a real late-Tracks film, and CI has none.
