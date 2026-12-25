---
title: 🎧 Say on the row why the download of a playing item creeps
kind: todo
status: done 2026-12-25 (ADR 186 amended)
priority: low
area: downloads
updated: 2026-12-25
---

# 🎧 Say on the row why the download of a playing item creeps

> **Built 2026-12-25, [ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md) amended.** One thing is wider than the outline: the row also
> says it while the copy leaves the last part to the player on purpose, which is the same wait. Not seen on a phone.

A YouTube sound that plays is its own download, so it fills only as fast as the player reads
([ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md), amended 25 December 2026). Its percentage is true since that day, but
the row does not say why it moves so slowly.

**What to do.** While the download waits for the player, the row says so after the percentage:

> ⬇️ Web → 📱 Phone · 43% · 🎧 saved as you play it

- One more `DownloadPhase`, beside "Waiting for Wi-Fi", set while `WaitBehindThePlayer` waits. `TransferText.kt` then says it in Downloads, on the row and in
  the notification alike.
- The percentage stays in the line. The other kinds of wait replace it.
- A paused lane must not take it for a wait on the network: `QueueAutoDownloader` asks which kinds are.
