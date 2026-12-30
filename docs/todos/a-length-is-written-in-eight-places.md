---
title: A length such as 12:34 is written in eight places
kind: todo
status: open
priority: low
area: ui
updated: 2026-12-30
---

# A length such as 12:34 is written in eight places

`MediaItemSubtitle.kt`, `FullPlayer.kt`, `ItemDetails.kt`, `AppStateBuilder.kt`, `TranscriptDigest.kt`, `ExsurgeRing.kt`, `Digits.kt` and the
TV app's `TvPlayingScreen.kt` each write it. The TV app says `03:45` where the phone says `3:45`.

**What it needs:** one function beside `ClockText` in `:lib:common`, which already reads lengths. On 30 December 2026 other open branches
were changing two of these files, so it waits for them.
