---
title: A running download's Cancel button is built from a 16-bit slice of the item id's hash code
kind: todo
status: done 2026-12-12 (wave F pack F5, ADR 240: one NoticeKey seam, a notice is tagged and an intent is identified by the item id; the JVM tests are green, nothing was run on a phone)
area: downloads/notifications
updated: 2026-12-12
---

# A running download's Cancel button is built from a 16-bit slice of the item id's hash code

Found while fixing download file names ([ADR 226](../adr/0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md)).
**Done in wave F, pack F5 ([ADR 240](../adr/0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)).**

## What was wrong

`DownloadCancelReceiver.cancelIntent` used `REQUEST_BASE + (id.value.hashCode() and 0xFFFF)` as the `PendingIntent` request
code, with `FLAG_UPDATE_CURRENT`. Two downloads running at the same time whose ids fall in the same 16-bit bucket share one
`PendingIntent` (extras are not part of intent equality), so the later one's extras overwrite the earlier one's and tapping
Cancel on one notification cancels the other download. On the 3 Dec 2026 dump 10 of 773 ids share a bucket with another, and
up to four downloads run at once, so the chance in any one batch is small (about 6 in 65,536) but the effect is the wrong
download cancelled.

The same shape was in six more places (found by the Fable ideas pass, item 14): `RunningDownloadNotifications` (a clash makes
one row replace the other), `HomeNotifications` (a hash of a title), `GroupNewsWiring`, `LiveNotifier`, `ItemActionReceiver`
(a `FLAG_UPDATE_CURRENT` intent whose request code was a hash of the ids, so a clash fired one action with another item's ids)
and `DailyAlarmReceiver.requestCode` (which also made three notification ids).

## What was built

`NoticeKey(kind, key)` (`app/.../notifications/NoticeKey.kt`): the notification is posted under the tag `<kind>:<key>` and a
number per kind, so the system tells two items apart by the whole id; a `PendingIntent` is made unique by the intent's
**identifier** (`totum-notice://<kind>/<encoded key>`, part of `Intent.filterEquals`) and a request code per kind, never by a
hash. The identifier rather than the data URI the todo first suggested, because two of the sites (group news, live) already
carry the video's URL as the intent's data. See the ADR for the decision and the one-off clean-up of ongoing notices posted under
the old numbers.

`DownloadCancelReceiverTest` (instrumented, from PR #58) pins the device half ADR 240 left untested: the colliding pair
`"video-190"` / `"video-3205"` (both `hashCode() and 0xFFFF == 0x92b6`) get different Cancel `PendingIntent`s, the same id
twice returns the same intent, and each intent is findable by its own `NoticeKey` identity.
