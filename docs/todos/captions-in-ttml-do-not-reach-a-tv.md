---
title: Captions in TTML do not reach a TV
kind: todo
status: open
area: casting
priority: medium
updated: 2026-12-30
---

# Captions in TTML do not reach a TV

A TV gets captions as WebVTT or SubRip. When yt-dlp lists several kinds for a language, Totum keeps the first that the phone can read
(`SubtitleJson.toTracks`), and for a YouTube film that can be TTML. The phone shows those, and a TV gets none (`TvSubtitles.carries`). The
captions button says that they are not sent ([ADR 361](../adr/0361-the-captions-go-with-the-item.md)). Read in the code, not measured.

**Not simply "take WebVTT":** the phone would then show another file than it does now, and the machine captions of YouTube in WebVTT repeat
their lines.

**To do:** make WebVTT from TTML for a TV, or keep the address of the WebVTT beside it for a TV only.
