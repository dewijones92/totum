---
title: A hand tap can take the Wi-Fi-only or automatic mark an automatic download left for itself
kind: todo
status: done
area: downloads
updated: 2026-12-09
---

# A hand tap can take the Wi-Fi-only or automatic mark an automatic download left for itself

Found while verifying a bug-hunt claim for [ADR 226](../adr/0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md).

**Done 2026-12-09 (Dewi's go, wave E, [ADR 226](../adr/0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md) section 6):** the design below was built as written. `DownloadOriginMark` is the
coroutine-context element, `withDownloadOrigin` wraps the four callers, `markAutomatic`/`markWifiOnly` and `marked` are gone,
and `AHandTapKeepsItsOwnOriginTest` is un-ignored and green. What follows is the original finding.

**Verified real, seen red.** `DownloadManager.markAutomatic(id)` and `markWifiOnly(id)` leave a
mark in `DefaultDownloadManager.marked`, and the next `start` for that id removes it, whoever that caller is. The four
automatic callers (`QueueAutoDownloader`, `HomeFollower`, `HomeDownloads.copyNow`, `EpisodeDownloads.fetchBatch`) mark and then
call `download` as two separate steps, and `start` first awaits `store.get` (Room). A hand tap on the same item that reaches the
lock inside that window takes the mark: its job is recorded as `WIFI_ONLY` or `AUTOMATIC`, so on mobile data it waits for Wi-Fi
(or is throttled like a background fetch), and an `AUTOMATIC` origin also stops the tap clearing the item's remembered cancel
(`forgetCancelOnTap` only fires for `HAND`). The automatic caller's own `download` is then answered "already fetching".

`AHandTapKeepsItsOwnOriginTest` (`:core:data`, currently `@Ignore`d so CI stays green) reproduces it with a store that holds
`get` until released: `expected:<HAND> but was:<WIFI_ONLY>`. Remove the `@Ignore` when this is fixed.

How likely: both calls must be for the same item inside a few milliseconds, so rare; the cost when it happens is one tap
treated as Wi-Fi only.

**The fix needs a decision, which is why it was not built.** The origin has to travel with the call, not sit in a map by id.
The cleanest shape is a coroutine-context element (`OriginMark`) that the four callers wrap their `download` in, read by
`start` before the map, with `markAutomatic`/`markWifiOnly` and `marked` then removed (two ways to say it is a DRY defect).
That touches the four callers, `resumeOrFail` (which sets `marked` itself), `FakeDownloadManager` and about ten tests that call
`markX` directly. Adding a `download(item, audioOnly, origin)` method to the interface instead would be bypassed by
`LockingDownloadManager` and `PendingDownloadDeletes`, which override `download` and would each need the new method.
