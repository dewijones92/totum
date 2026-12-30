---
title: A download asks sound or video, and which quality
in_short: What a download asks (sound or video, which quality), what it remembers and how to be asked again
kind: adr
status: accepted
updated: 2026-12-04
---

# 77. A download asks sound or video, and which quality

- Status: Accepted
- Date: 2026-10-23

## Context

Dewi, 2026-10-22: choose audio, video and its quality when downloading, with a "remember" tick, and long-press asks
again. Until now ⬇️ on a row fetched the best full video and the sheet's two entries chose sound or video, never a
quality. On 2026-10-23 he dropped "Both": a video file plays with its picture off in Listen, so a second sound copy
only costs space.

## Decision

- One seam, `DownloadChooser` (`app/…/downloads/`), reached through `ItemActions.chooseDownload` for every list and the
  item sheet. An item with no picture (a podcast episode, a song) downloads at once; otherwise it asks:
  🎧 Sound · 🎬 Video best / 1080p / 720p / 480p, and "Remember for next time".
- The remembered answer is a setting (`download_choice`: `sound`, `video:best`, `video:<height>`); with one set, ⬇️
  downloads without asking and **press and hold** asks again. The sheet's "video" entry asks unless the remembered
  answer is a video.
- The height is a ceiling carried from `DownloadManager.download(…, maxHeight)` to every strategy: yt-dlp's selector
  becomes `bv*[height<=H]+ba/b[height<=H]/bv*+ba/b`, and the signed-in path takes the best quality at or below it
  (else the lowest offered).
- Six screens had their own copy of "download this" in their view models, which is how they skipped the question;
  they now all use `rememberChooseDownload()` and the copies are gone.

## Consequences

- A download's log line says `audioOnly=… maxHeight=…`, and the chooser logs whether it asked, why, and what was
  chosen or remembered.
- Music keeps downloading sound directly (an album's ⬇️ is always sound).

## Amended 2026-10-31 (consistency audit)

- **Every download button goes through the chooser**: the queue, Library, the Videos feed and the player's ⋮ had
  their own direct calls (the queue's said "Download the video" and fetched sound; the player's always fetched
  sound; Library and Queue ignored the quality ceiling; the Videos feed's "Download video" did nothing when Sound was
  remembered). "Download video" is now offered by every row for a YouTube item, through the chooser with
  `videoOnly`.
- **The menu says what Download will do**, from the remembered choice: 🎧 sound only, 🎬 video, or ⬇️ (sound or
  video) when nothing is remembered and it will ask.
- **Only a YouTube item has a choice** (`offersDownloadChoice`): a torrent's film or a video podcast is one file,
  fetched whole, so it is never offered Sound or a height it cannot honour.

## Amended 2026-11-27 (best means the best this device decodes)

- "Video best" carried no height, so a tablet that decodes VP9 only to 1080p downloaded a 2.7 GB 4K VP9 file it could
  not play (report 20261123T094934). It is now capped at `bestHeight()`, the highest height any codec the device
  decodes reaches, through the same capped selector an explicit height builds; an explicit height still wins. See
  [ADR 194](0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md).

## Amended 2026-12-04 (the item page asks too, and a finished copy says what it is)

- The About card offers 🔁 Download again through the same `DownloadChooser` (`chooseDownload(…, askAnyway = true)`), so the
  question is the one a long-press on ⬇️ asks. A finished video copy now records the height it was measured at (ffprobe),
  so a row or the card can say `720p` rather than only "video". See
  [ADR 209](0209-every-row-and-the-item-page-say-where-copies-are-and-what-they-are.md).
