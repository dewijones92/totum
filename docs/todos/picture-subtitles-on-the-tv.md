---
title: Picture subtitles (PGS, VobSub) on the TV
kind: todo
area: playback/casting
priority: low
status: open
updated: 2026-12-24
---

# Picture subtitles (PGS, VobSub) on the TV

Many Blu-ray films carry only picture subtitles. A Chromecast takes WebVTT text, so the Pi drops them and, since 24 Dec 2026,
the player says why there is no Subtitles button (ADR 191). Two ways to show them, neither built:

- **Burn them in**: the Pi draws the pictures onto the film while transcoding it. That is a full video transcode, the same plan as
  [format-gaps](format-gaps.md) #2b and #3, and too slow live on this Pi for 4K. Changing or switching off the language means
  starting the stream again.
- **Read them into text** (OCR) once, when the film is filed at home, and serve the result as WebVTT. Slow once rather than every
  time, works with the normal button, and makes spelling mistakes.

First check in a phone report (`why none=PICTURE_ONLY`) how often this happens.
