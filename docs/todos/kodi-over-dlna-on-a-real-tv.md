---
title: Kodi over DLNA on a real TV, and what the home Kodi may need too
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-26
---

# Kodi over DLNA on a real TV, and what the home Kodi may need too

A real Kodi in CI plays what the phone sends it ([ADR 296](../adr/0296-a-kodi-over-dlna-is-known-by-its-name-and-told-that-a-video-is-a-video.md)). These wait for
January 2027, when somebody can look at a TV:

1. **Kodi for Android on a real TV**: a YouTube video, a video from the phone's camera, a song, a kept place, a seek. Does a weak TV keep up with 4K HEVC, VP9 or AV1?
2. **The home Kodi (`KodiControl`)** may lose a kept place or a seek while paused in the same way. It speaks another protocol, so look before changing it. `RendererWatch`
   can hold a seek already (`seeksOnlyWhilePlaying`).
3. **The address without an ending** (`video`) still goes to the home Kodi, and to any Kodi for which the home server makes the stream. A Kodi with a newer ffmpeg refuses it.
4. **The Pi's "Kodi over DLNA" target** does not say whether it sends a picture (`ChromecastPlayer` calls `load` without it), so it still gets sound only.
5. **Other DLNA renderers** hear that a film is a music track. Try one before changing it.
