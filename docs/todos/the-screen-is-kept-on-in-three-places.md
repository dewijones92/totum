---
title: The screen is kept on in three places
kind: todo
status: open
priority: low
area: ui
updated: 2026-12-30
---

# The screen is kept on in three places

`KeepScreenAwake.kt`, `PhotoViewer.kt` and the TV app's `TvPlayingScreen.kt` each do it. The photo viewer puts back what was there before;
`KeepScreenAwake` always switches it off when it leaves. Whether anybody can meet that is not known.

**What it needs:** one helper in `:core:android` that puts back what was there. On 30 December 2026 an open branch was changing
`TvPlayingScreen.kt`, so it waits for that.
