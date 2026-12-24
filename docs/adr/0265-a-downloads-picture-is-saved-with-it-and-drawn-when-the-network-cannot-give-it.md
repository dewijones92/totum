---
title: A download's picture is saved with it and drawn when the network cannot give it
kind: adr
status: accepted
updated: 2026-12-24
---

# 265. A download's picture is saved with it and drawn when the network cannot give it

- Status: Accepted
- Date: 2026-12-24
- Extends: [ADR 212](0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md)
  (a bad network is not a failure)
- Related: [ADR 75](0075-a-locked-download-is-kept-until-unlocked.md) (the one delete door), [ADR 129](0129-periodic-jobs-remember-their-last-run-and-data-is-counted-from-the-uid.md)
  (periodic jobs, the daily mobile-data limit), [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md)
- Source: diagnostics report `20261224T112010-ee5e68cb`, finding 348. Dewi's words were about downloaded videos in the Queue
  showing a grey placeholder on one bar of signal. What it should do is the orchestrator's brief; the numbers and the shape
  below are the builder's calls.

## Context

About 800 items were downloaded on the phone, their rows had ordinary picture links, and the rows were grey. The report has no
line about a picture failing, because nothing logged one, so the cause below is read from the code and not proven by the report.

1. Nothing saved a picture with a download. The sound was on the phone and its picture was still a link.
2. The only copy was in the image loader's cache. That lives in the cache folder, which Android may empty, and it is 2% of the
   free space (10 MB to 250 MB), so it shrinks as downloads fill the phone.
3. A picture that failed stayed failed for as long as its row was on screen. Nothing asked again when the signal came back.

A failed answer sticking in the cache was looked at and ruled out: the loader does not keep a 504. It does keep a 404.

## Decision

**One store, both pillars.** `SavedPictures` (`:core:data`, `data/pictures/`) keeps pictures as files in the app's no-backup
folder, which Android does not empty. A file is named from a hash of the link, so a show's artwork shared by a hundred
episodes is one file. All sizes of one YouTube video's picture count as the same picture.

**Fed from outside the download manager.** `PictureKeeper` watches what is downloaded (through `LockingDownloadManager`), the
queue and the shows' artwork, and works out which pictures are needed. The download manager does not know it exists, so a
picture cannot delay or fail a download. It holds still while the player is buffering or the phone has under 200 MB free.

**Drawn by the one image loader.** `SavedPictureFetcher` sits in front of the network in the app's single loader, so rows, Up
next, the mini player, the player, Downloads, pins and shortcuts all get it. A saved copy of the same link is drawn at once. A saved copy
of another size of the same video lets the network try first for 3 seconds. The media notification and lock screen load through
Media3 and get the same file through `savedPictureFirst`.

**Kept while needed.** A picture goes when no download needs it, 10 minutes after the last one went, so an undone delete keeps
its picture. The whole store is capped at 150 MB, pictures over 1280 px or 400 KB are made smaller first, and Library's storage
line counts them.

**Filling in the ones already there.** The image cache is copied first, which costs no data. Then links are fetched two at a
time, next in the queue first and then newest. A `saved-pictures` job repeats it every 2 hours on unmetered networks. The files
are the progress, so a restart carries on where it stopped. A 404 or 410 is remembered per link and never asked for
again while a download needs it; other refusals back off from an hour to a week; three failures in a row stop the round.

**A little on mobile data.** The pictures of the next 50 queued downloads, and of anything downloaded in the last 24 hours, may
be fetched on mobile data: one at a time, 300 KB at most each. At about 20 KB a picture the 50 come to about 1 MB. This is off
when "Wi-Fi only" is set for automatic downloads or the daily mobile-data limit is reached. The reason for allowing any: the
report came from a phone on mobile data, and waiting for Wi-Fi would have left exactly those rows grey.

**A failed picture is asked for again.** A row on screen asks again when the connection gets better: back after none, onto
Wi-Fi from mobile data, or no longer weak. Because the phone can say it is online throughout a dead patch, it also asks after 30
seconds, 2 minutes and 10 minutes, then only when the connection gets better. A
404 or 410 is not asked for again.

**Not through the YouTube gate.** Pictures on `i.ytimg.com` are plain files and not YouTube API calls, as before.

## Consequences

- A report now has `pictures.*`: how many downloaded items have a saved picture, how many lack one and why, and how many loads
  failed by cause. One `saved pictures:` line at most every 30 minutes, and never a link or a title.
- Up to 150 MB more storage, more likely 20 to 40 MB for 800 items (an estimate from 20 to 50 KB each, not measured).
- Rejected: a bigger image cache (Android may still empty it), a column in the database (a migration for what a file name can
  say), and saving inside the download itself (it could then fail or slow one).
- Home-server pictures are fetched by the image client that already adds the token as a header, only for that server.
