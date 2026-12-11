---
title: Switch the video track off while no picture is on screen
kind: todo
status: open
area: playback
priority: low
requested: 2026-12-11
updated: 2026-12-11
---

# Switch the video track off while no picture is on screen

With the player page closed or the app in the background the service's player still decodes the video (report
`20261210T084050-2a13aa38`: `rendered=0`, about 1,100 frames skipped in 30 s at 25 fps and 1.5x). That is wasted battery and
heat, and it is what made the picture judge see a "stall" (fixed by [ADR 204](../adr/0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md), 11 Dec 2026).

The idea: when `PictureSurface` says there is no surface, disable the video track type (`TrackSelectionParameters`) and
re-enable it when a surface returns, with a short re-sync. Not built: it changes shipped behaviour (a resume glitch when the
picture comes back, a picture that must not be disabled while casting or for the Pi), so it is Dewi's call. Check first how
much a hidden decode costs on the Pixel 7 with a battery trace.
