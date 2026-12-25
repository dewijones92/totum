---
title: 🎬 Asking the Pi again for a film whose file has gone does nothing
kind: todo
status: done
priority: low
area: downloads/home
updated: 2026-12-25
---

# 🎬 Asking the Pi again for a film whose file has gone does nothing

Found by reading the code on 25 December 2026. Not reproduced.

When a filed film is removed outside Totum, in Jellyfin for example, its record on the Pi stays "done". Asking for the **same** release
again is then answered from the record: `DefaultDownloadManager.start` sees a finished copy, logs "already on the phone" and fetches
nothing. It never looks whether the file is there. Only Jellyfin items are forgotten when their file goes (`JellyfinHolds.forgetGone`).

**The way out today:** delete the row in the Library's Pi section and ask again. Such a row offers no Retry, because it is not a failed one.

**What to do:** treat a finished record whose file is missing as not held. The care needed is ADR 208's: a disk that is only unmounted must
not look like a film that has gone, or the Pi would fetch everything it is asked for twice.

**Done on 25 December 2026** for an ask by a person: [ADR 208](../adr/0208-a-jellyfin-item-already-on-the-pis-disk-is-never-downloaded-again.md),
second amendment, which also lists the limits. Test: `AskingAgainForAFilmWhoseFileWentTest`. Not run on the real Pi.
