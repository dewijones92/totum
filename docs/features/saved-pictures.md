---
title: Pictures saved with downloads
kind: feature
status: built 2026-12-24, not yet seen on a phone (ADR 265)
area: downloads
updated: 2026-12-25
---

# Pictures saved with downloads

A downloaded item keeps its picture on the phone, and every place that draws the picture shows the saved one when the network
cannot give it. Decisions and reasons: [ADR 265](../adr/0265-a-downloads-picture-is-saved-with-it-and-drawn-when-the-network-cannot-give-it.md).

| Part | Where | Does |
|---|---|---|
| `SavedPictures` | `:core:data` `data/pictures/` | the files, one per picture, at most 150 MB |
| `neededPictures` | same | what is downloaded, the queue and the shows' artwork, as a list of needed pictures |
| `PictureKeeper` | same | fetches what is missing, removes what nothing needs, keeps the counts; looks at the link again before each few pictures, so a phone that has just left Wi-Fi waits |
| `PictureFailures` | same | which links failed and when to try them again, kept across restarts for refusals |
| `PicturesOnThisPhone` | `:app` `pictures/` | the wiring: network, data settings, when to hold still |
| `SavedPictureFetcher` | same | the saved file, inside the app's one image loader |
| `PictureRetry` | same | a picture that failed on screen is asked for again |
| `savedPictureFirst` | `:core:playback` | the saved file for the media notification and lock screen |
| `SavedPicturesWorker` | `:app` `pictures/` | the `saved-pictures` job, every 2 hours, unmetered |

## Diagnostics

- `download` lines: `dewidebug saved pictures: …`, at most one every 30 minutes and only when something changed.
- State block: `pictures.downloadedItems` (how many have one, how many lack one and why), `pictures.saved` (count and size),
  `pictures.sinceStart` (fetched, copied, removed, failed tries by reason), `pictures.network`, and the pictures drawn and
  failed on screen by cause.
- `FirstUses.SAVED_PICTURE_DRAWN` marks the first time a saved picture was drawn.

## Not covered

- The cause is read from the code. The report that started this has no line about a picture failing.
- Not looked at on Dewi's phone, and the size on disk for 800 items is an estimate.
- A download whose item has no picture link at all, and no show artwork, still shows the placeholder.
- Pictures of things that are not downloaded still come only from the network and the image cache.
