---
title: Notification actions and Moments
kind: feature
area: player
status: built 2026-12-11 (wave E pack I1; ADR 232; tests written; not seen on a device)
updated: 2026-12-11
---

# Notification actions and Moments

From the 8 Dec 2026 ideas review. Decision and every default: [ADR 232](../adr/0232-notification-actions-an-end-of-chapter-sleep-and-moments.md)
(the shape is Claude's call, none of it Dewi's). The end-of-chapter sleep is in [bedtime-sleep-timer](bedtime-sleep-timer.md).

## What it does

| Where | What you get |
|---|---|
| Playback notification (overflow actions) | Save this moment and Download, for the item playing. No queue actions: the playing item is always queued (`PlaybackNotificationButtonsTest`) |
| Running download notification (one item) | Play next, Add to queue, beside Cancel |
| Download progress notification (several items) | Play next, Add to queue for every item still downloading in it, beside Cancel all |
| Player quick strip | a 🔖 Moment tile that saves the playing item at the playing position, with a count when the item has moments |
| Player Details tab, item page details | the item's moments, tap to play from there, ✕ to remove (with an Undo offer) |

Each action ends with an emoji-led toast, so a tap is never silent: "⏭️ Plays next: X" (or "⏭️ 3 items play next"), "➕ Added to the queue: X",
"📭 Not added: already in the queue, or it cannot be queued", "⬇️ Downloading: X", "🔖 Saved: Moment at 12:34" (or "🔖 Already saved: …").

## The seams

- **One handler** `ItemNotificationActions.perform(action, ids, positionMs, from)` (`:app`, `notifications/`), reached by the
  playback buttons (`ItemActionButtons` in `:core:playback` → session custom command → `ItemActionRequest` on
  `PlaybackController.itemActionRequests` → `AppContainer`), by the download notifications (`ItemActionReceiver`) and by the
  player's tile. A new surface is one more caller.
- **Queue:** `PlaybackQueue.playNext` / `enqueue` for one item, `playNextAll` / `enqueueAll` for several. The remembered
  Play on… destination and `placingNext` (ADRs 152, 169, 195) apply unchanged. A queued duplicate is declined by the queue's own
  rule and the toast says so.
- **Download:** `DownloadChooser.requestWithoutAsking`: no dialog, because a notification cannot host one. The remembered
  choice if there is one, otherwise the sound; a song takes its sound; an item with no sound-or-video choice takes its whole
  file; the place is `suggestedPlace()`. The log line says which and why.
- **Titles** in toasts go through `ItemShields.titleOf` (ADR 141); logs keep the real id.
- **Moments:** `Moments` / `FileMomentStore` (`:core:data`, `moments/`), one file `moments.json`, the item id canonicalised
  so a stream, a download and a queue copy share them. Backup `moments.v1` (`MomentsBackup.kt`), diagnostics `moments.count`.
  Pillar-agnostic: nothing branches on podcast or video.
- **Playing a moment:** `MomentActions.play`: seek if that item is playing, otherwise record the position as the resume point
  (`Chosen.BY_SEEKING`) and play the item through the queue.

## Diagnostics

Tags `item-actions` and `moments`, all `dewidebug`:

- `found N of M notified item(s): X from the queue, Y from the downloads`
- `"<title>" asked for from <way in>, where no dialog can be shown: <why> <place>; not asking`
- `<action> tapped in the notification but the session holds no item; nothing to do`
- `moment "<label>" (<way in>): <item> is playing, seeking to <ms>ms` / `... not playing [playing=<id>], resuming point set to <ms>ms`
- the save line names the item, the position, the label and whether it was new or within 3 s of one held.

## Known limits

- **Not seen on a device.** The two playback overflow buttons depend on how many actions Android shows on a media
  notification (about five including Previous, Play/Pause and Next). See the todo
  [notification-action-slots](../todos/notification-action-slots.md).
- Play next / Add were dropped from the playback notification the day they were built (the playing item is always queued, so
  they would nearly always say "already in the queue"). On the download notifications an item that is already queued still
  gets that answer.
- The Home server's cancel notice has no item to resolve, so it has no actions.
- A moment is local: it is backed up with the settings, but does not follow you to the Pi or another phone.
- There is no rename screen yet (`Moments.rename` exists and is tested).
- A Pi target's player has no moments tile (the host is null there, like the trail) and no end-of-chapter sleep.

## Tests

See the three rows in [tests/_index](../tests/_index.md): `ItemNotificationActionsTest`, `DownloadChooserTest`,
`MomentsTest`, `MomentActionsTest`, `PlaybackNotificationButtonsTest` (`:core:playback`: the playback notification offers
Save this moment and Download and no queue actions; seen failing against the four-button shape). Not covered: the Media3 buttons, the receiver, the tile and the list on screen.
