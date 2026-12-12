---
title: One seam for notification and intent identity, one for feed dates, validated podcast refreshes, one state for a Pi too old, an honest morning job and a Pi banner that is not always on
kind: adr
status: accepted
updated: 2026-12-12
---

# 240. One seam for notification and intent identity, one for feed dates, validated podcast refreshes, one state for a Pi too old, an honest morning job and a Pi banner that is not always on

- Status: Accepted
- Date: 2026-12-12 (wave F, pack F5; the number is the pack's working number and the orchestrator renumbers if it clashes)
- Extends: [ADR 235](0235-the-pi-and-the-phone-say-when-they-drift-share-jellyfin-resume-points-pre-summarise-overnight-and-pass-items-between-phones.md)
  (the version banner and the phone inbox), [ADR 237](0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md)
  (`FeedDates`), [ADR 238](0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md)
  (`LogOnChange`), [ADR 226](0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md)
  (the Cancel button's intent)
- Source: the Fable ideas pass of 11 Dec 2026 (`~/claude-tasks/wave-f-ideas.md`, items 14 and 15) and four findings from waves E and F
  checked on the emulator. Every shape below is the builder's call, recorded so it can be changed; none is a decision of Dewi's.

## 1. One seam for notification and PendingIntent identity (`NoticeKey`)

### Context

Seven places made a notification id or a `PendingIntent` request code from a hash, each with its own mask: the running download's
Cancel button and its notification (`& 0xFFFF`), the Pi-side notices (a hash of the title), group news and the live notice (the
whole 32-bit hash), the notification buttons that queue an item (`FLAG_UPDATE_CURRENT`, a hash of the ids) and the daily alarms
(`(hash & 0xFFFF) * 16 + slot`, which also made the question, set and reminder notification ids). Two items whose ids hash alike
share one `PendingIntent` (extras are not part of intent equality), so a button fires with another item's extras, or one
notification replaces another. On the 3 Dec 2026 dump 10 of 773 download ids shared a 16-bit bucket. No clash had been seen.

### Decision

- **`NoticeKey(kind, key)`** (`app/.../notifications/NoticeKey.kt`) is the one identity. `NoticeKind` names each kind with its own
  slug and its own number (`7_900_001` upwards; explicit, not the enum's ordinal, because the alarm's `PendingIntent`s outlive a
  process and must not renumber if the enum is reordered).
- **A notification is posted under a tag.** `NotificationManager.notify(tag, id, n)` takes the tag `<slug>:<key>` and the kind's
  number, so the system tells two items apart by the whole item id and no hash is involved. `NoticeKey.post` and `clear` are the
  two extension functions every site uses (on `NotificationManagerCompat` and on `NotificationManager`).
- **A `PendingIntent` is made unique by the intent's identifier** (`Intent.setIdentifier`, API 29, part of
  `Intent.filterEquals`, which is what `PendingIntent` matches on): `totum-notice://<slug>/<the key, URL-encoded>`, with the
  kind's number as the request code. `NoticeKey.identify(intent)` is the one call. **The identifier, not the data URI** the
  Fable idea and the old todo named, because group news and the live notice already carry the video's URL as the intent's data and
  the deep link must not change; the identifier does the same job for every site, so one mechanism serves all seven. A list of
  ids (the queue buttons on the progress notification) is one key (`NoticeKey.of`), each id encoded and joined by `|`, so a list
  of `a,b` is never the list `a` and `b`.
- **Moved:** `DownloadCancelReceiver.cancelIntent`, `RunningDownloadNotifications`, `HomeNotifications`, `GroupNewsWiring`,
  `LiveNotifier`, `ItemActionReceiver.intent`, and the daily alarms (`DailyAlarmReceiver.pending`, `RingActivity.pending`,
  `QuestionActivity.pending` and the question, set and reminder notices; `DailyAlarmReceiver.requestCode` is gone). Fixed numbers
  for one-off notices (the progress notice, the board, the ring service) are not hashes and are left.
- **Ids of notices already showing change once, on update.** Two consequences, handled:
  - an **ongoing** notice posted under the old numbering (a running download's row, a Pi upload) would never be cancelled, because
    nothing knows its old number any more and an ongoing notice cannot be swiped. `LegacyNotices.sweepOnce` runs once per process
    from the first running-download or upload post and cancels a notice only when it has no tag, is ongoing, is on the downloads
    channel and its number is in one of the two old ranges (the old ranges overlapped a few fixed numbers, so the channel and
    ongoing tests are what keep it from touching anything else). It logs how many it cleared.
  - a **daily alarm** scheduled with the old `PendingIntent` stays in the `AlarmManager` until it fires. `ACTION_MY_PACKAGE_REPLACED`
    re-ticks every alarm, which schedules the new one; the old one fires once at the same time and is a second `Tick` for a
    state machine that already moved on, so it does nothing. Not seen on a phone.

### At the scale of the newest state dump

A key is a string and a URL-encode, made when a notification is built. Nothing runs per playback tick or per queue row.

## Consequences (section 1)

- Seams reused: `DownloadNotifications.CHANNEL_ID` (the clean-up's channel test), the existing `PendingIntent` flags. Seam made:
  `NoticeKey` / `NoticeKind` / `LegacyNotices`.
- Test: `NoticeKeyTest` (9): two ids whose old 16-bit slice collides get distinct tags and identities; a list is one key in order;
  an id with slashes, queries and percents stays distinct; every kind has its own slug and number; the clean-up recognises an old
  ongoing downloads notice and nothing else. `DailyAlarmDeviceTest` (instrumented) finds the question notice by tag and number.
  The `PendingIntent` identity itself (`filterEquals`) needs a device and is not unit tested.
