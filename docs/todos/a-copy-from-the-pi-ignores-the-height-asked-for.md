---
title: A copy from the Pi ignores the height asked for
kind: todo
status: done 2026-12-25 (ADR 281 amended)
area: downloads
priority: medium
updated: 2026-12-25
---

# A copy from the Pi ignores the height asked for

**Done 2026-12-25** ([ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md), amended). Not seen on a device. What follows is how it was found.

Found by reading in the bug hunt of 2026-12-25. Not seen on a device.

`HomeCopyFirst` takes the finished copy at home whenever it is a video, whatever height was asked for (`maxHeight` is dropped).

- **"Fetch a copy up to 1080p"**, offered when the phone cannot show the picture: when the Pi holds the video, the phone gets the Pi's file,
  which can be the same picture it could not show. The offer no longer deletes the Pi's file ([ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md)).
- **A lower height picked in the download sheet** gets the Pi's larger file too.

To do: give `HomeCopy` the height the Pi measured (`HomeJob.height`, not known for every file), and pass over a copy that is
higher than asked for. To decide: what to do when the height is not known. The offer could also use `replace`, so the old copy stays
until the new one has landed. Test: `HomeCopyFirstTest`.
