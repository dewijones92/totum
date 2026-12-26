---
title: A karaoke song cannot be saved on the phone
kind: todo
status: open
area: karaoke/downloads
priority: medium
updated: 2026-12-26
---

# A karaoke song cannot be saved on the phone

A song has no address to fetch ([ADR 305](../adr/0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md)), so ⬇️ is not offered
(`MediaItem.canBeDownloaded`) and nothing plays without a connection.

To do: `RoutedDownloadStrategy` looks the song up first, as a video is resolved. To decide: which files (with the singer, without, or both, about 80 MB
each), and what the 🎤 Singer switch does with only one of them on the phone.
