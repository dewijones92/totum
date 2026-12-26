---
title: Download notifications
kind: feature
status: shipped
area: downloads
updated: 2026-12-26
---

# Download notifications

**Ask:** "in antennapod/newpipe there are notificaitons for downloading/downloaded/etcetc
maybe lets have notificatons for that".

Three notifications, on their own channel: **progress** while downloads run, **completed**
listing what landed, **failed** with the reason.

## One bar per running download, and a tap opens Downloads (2026-10-31)

Dewi: *"I can only see like one at a time … I want to see them all in progress in the progress bars
… click it and go into the app, downloads … if they're finished, go to the finished downloads"*.
The aggregate below is kept for what is QUEUED, and each RUNNING download (at most four, the
download slots) now has its own notification with its own bar and "⬇️ 56% · 90 MB of 158.2 MB",
under the "Downloading N" summary, which lists every running one and "⏳ N waiting for a free slot"
(`RunningDownloadNotifications`, `DownloadNoticeTracker.running/waiting`). Every download
notification opens Library → Downloads at its section (`DownloadsRequests`, extra
`totum.openDownloads`): running ones at ⏳ In progress, "Downloaded" at 📱 On this phone, "failed" at
❌ Failed. A dismissed "Downloaded" or "failed" no longer comes back on the next event: it is
re-posted only when its list changes. ADR 104.

## Where it goes, in one wording (2026-11-06)

Each notification now says what moves and where, with the same words as every row and strip: a running one reads
"⬇️ Web → 📱 Phone · 45% · 90 MB of 158.2 MB", or "📥 🏠 Pi → 📱 Phone · …" when the copy comes from the Pi (decided
by whether the Pi has a finished job for it); the summary titles say "⬇️ Downloading 3 items to this phone" and
"✅ Saved on this phone". See [downloads at home](downloads-at-home.md).

## A paused download says why (2026-12-04)

A download waiting for signal or Wi-Fi, or for its next attempt, stays a running notification with the same wording as its
row ("⏸️ Waiting for signal · 40 MB kept", "📶 Waiting for Wi-Fi", "🔁 Retrying at 14:32") and is never posted as
failed; a network failure is a pause, not a result. ADR 212.

## Cancel from the notification (2026-12-08, findings 308-310, [ADR 219](../adr/0219-downloads-show-what-the-pi-is-doing-fold-one-torrent-into-one-row-and-cancel-from-every-place-a-running-download-is-shown.md))

Each per-download notification has a Cancel action, the summary and the holding notice have Cancel all, and the Pi's "started"
notice has a Cancel for its job. All go through `DownloadCancelReceiver` (a non-exported receiver) to `DownloadCancel`, the same path
the screens use; a Cancel on a notice whose job has since finished is a logged no-op. The summary's and holding notice's Cancel all
list only the phone's downloads, so they stop only those (`CancelScope.PHONE_ONLY`): a Pi job the notice never showed keeps
running. The Pi "started" notice and the per-download notices cancel their one item wherever it runs.

## The one design decision worth defending

AntennaPod and NewPipe both notify **per download**. Totum does not — it aggregates.

That's not a shortcut, it's a consequence of a feature Totum has and they don't: the queue
**auto-downloads the audio of everything in it**. Queue a playlist of thirty and per-item
notifications mean thirty notifications for a single action. The aggregate is the
difference between a signal worth glancing at and something muted within a day.

So: one ongoing "Downloading N items" with combined progress, one "Downloaded N items"
listing them, one "N downloads failed" with reasons.

Related choices, same reasoning:

- **Low-importance channel, progress marked silent.** A download starting is routine when
  it's automatic; it must never buzz. Android's own channel settings then let the channel
  be muted entirely, which is why there's no in-app toggle duplicating that.
- **Failures are not silenced.** A silent failure is how you find out mid-commute that
  nothing was actually fetched.
- **Progress is indeterminate unless every active download reports a size.** Podcast
  enclosures frequently arrive without a content length, and a determinate bar built from
  partial information lies.

- **A notification of a running download says what its row says** (`transferText`), also "🎧 saved as you play it" while it fills from
  the sound that plays ([ADR 186](../adr/0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md)).

## Structure

The interesting part is pure and JVM-tested; the Android part is deliberately dumb.

| Piece | Where | Job |
|---|---|---|
| `DownloadEvent` | `:core:data` | A state change *with its item attached* |
| `DownloadManager.events()` | `:core:data` | Hot stream of transitions |
| `DownloadNoticeTracker` | `:app` | **All the judgement** — batching, aggregation, forgetting. Pure |
| `DownloadNotifier` | `:app` | Renders a `DownloadNotice`. No decisions |

**Why a new event stream:** `observeDownloads()` keys by `MediaItemId`, which is all a row
needs because it already has the item. Anything outside a list — a notification — has an
id and no way to get a title from it. Rather than make every consumer go looking, the
event carries the item. (The download *store* not holding titles is the same root cause as
[the Library showing only podcasts](../todos/library-downloads-podcast-only.md).)

**Batching rule:** a download starting while nothing is active begins a new batch and
clears the previous batch's results. Without that the completed list grows for the whole
session.

## Tests

`app/.../DownloadNoticeTrackerTest.kt` — 11 tests over the tracker: active/completed/failed
transitions, progress averaging, indeterminate when any size is unknown, batch boundaries,
accumulation within a batch, `NotDownloaded` being non-news, retry clearing a failure, and
repeated progress not duplicating a row.

`DownloadCancelReceiverTest` (instrumented) — the colliding ids `"video-190"` / `"video-3205"` get different Cancel
intents, the same id twice returns the same intent, each intent is findable by its own `NoticeKey` identity
(`totum-notice://download-cancel/<encoded id>`, ADR 240), and real-shaped ids (a YouTube video id, an RSS guid URL)
get different intents.

## Verified on-device

Subscribed to a feed, downloaded an episode, and watched the shade through the whole
lifecycle: ongoing progress notification on `channel=downloads` with the episode title →
on completion the progress notification is **cancelled** and replaced by an `AUTO_CANCEL`
"Downloaded" notification.

One lint note worth keeping: the `POST_NOTIFICATIONS` check is written **inline** rather
than extracted into a helper, because lint's dataflow can't see through a helper and
suppressing `MissingPermission` would hide the real thing it guards.

## Play next and Add to queue (2026-12-11, [ADR 236](../adr/0236-notification-actions-an-end-of-chapter-sleep-and-moments.md))

The per-item running notification and the aggregate progress notification carry **Play next** and **Add to queue** beside
Cancel (`addQueueActions`, `ItemActionReceiver`); the aggregate one applies them to every item still active in it. They end
at `ItemNotificationActions` like the playback notification's buttons, see
[notification-actions-and-moments](notification-actions-and-moments.md). No Download button: they are already downloading.
Not seen on a device.
