---
title: A running download's Cancel button is built from a 16-bit slice of the item id's hash code
kind: todo
status: open
area: downloads/notifications
updated: 2026-12-08
---

# A running download's Cancel button is built from a 16-bit slice of the item id's hash code

Found while fixing download file names ([ADR 226](../adr/0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md)).

`DownloadCancelReceiver.cancelIntent` uses `REQUEST_BASE + (id.value.hashCode() and 0xFFFF)` as the `PendingIntent` request
code, with `FLAG_UPDATE_CURRENT`. Two downloads running at the same time whose ids fall in the same 16-bit bucket share one
`PendingIntent` (extras are not part of intent equality), so the later one's extras overwrite the earlier one's and tapping
Cancel on one notification cancels the other download. On the 3 Dec 2026 dump 10 of 773 ids share a bucket with another, and
up to four downloads run at once, so the chance in any one batch is small (about 6 in 65,536) but the effect is the wrong
download cancelled.

`RunningDownloadNotifications.childId` has the same 16-bit shape for the notification id (a clash makes one row replace the
other: cosmetic). `LiveNotifier.playIntent` and `GroupNewsWiring` use the full 32-bit `hashCode()`, so a clash needs two ids
sharing a 32-bit hash (about one in four billion per pair): left alone.

The fix that removes the clash instead of widening the slice: set the intent's data to a per-item URI
(`Uri.fromParts("totum-download-cancel", id.value, null)`), which makes each item's intent distinct under `filterEquals`, and
use one fixed request code. Not built: it is a notification-layer change with no JVM test seam, and the brief for this wave
named only file names and `LiveNotifier`.
