---
title: Two "try again" buttons on one page follow different network rules
kind: todo
status: open
area: downloads
priority: low
updated: 2026-12-25
---

# Two "try again" buttons on one page follow different network rules

In Downloads, under Failed:

| Button | Network |
|---|---|
| "🔁 Try all N failed files again" on a group (2026-12-25) | each file keeps its rule: one meant for Wi-Fi waits for Wi-Fi |
| "🔁 Try all again (N)" above the list, and Try again on one row | any network, also mobile data |

A tap on one row is a deliberate choice of that file. "Try all again" can start many files at once on mobile data, also those that were
only meant for Wi-Fi. It was shipped so, and it changes only if Dewi wants it.

If so: `LibraryViewModel.retryAll` calls `DownloadManager.retryMany`, as the group does. See
[ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md), amended.
