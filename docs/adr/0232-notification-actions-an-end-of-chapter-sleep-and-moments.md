---
title: The notification offers Play next, Add and Download; the sleep timer can stop at a chapter's end; a moment is saved from the player or the notification
kind: adr
status: accepted
updated: 2026-12-11
---

# 232. The notification offers Play next, Add and Download; the sleep timer can stop at a chapter's end; a moment is saved from the player or the notification

- Status: Accepted
- Date: 2026-12-11 (wave E, pack I1)
- Extends: [ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) and [ADR 169](0169-play-on-is-a-choice-that-remembers-the-last-device.md) (one destination), [ADR 195](0195-play-next-stacks-in-the-order-you-chose.md) (`placingNext`), [ADR 77](0077-a-download-asks-sound-or-video-and-quality.md) (the download chooser), [ADR 141](0141-a-spoiler-shield-hides-results-in-titles-pictures-and-lengths.md) (the spoiler shield), [ADR 166](0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md) (the sleep fade), [ADR 133](0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md) (every sleep timer fades)

The three items came from the 8 Dec 2026 ideas review (Dewi: "build everything the Fables say"). The shape of each, and every
default below, is the builder's call. Dewi gave none of them, and none is a decision of his.

## Context

- The playback notification offered Previous, Play/Pause, Next and the Listen/Watch switch, and the download notifications
  offered only Cancel. Nothing on either could queue, place or download the item it showed.
- The sleep timer could stop after N minutes, after the item or after a group, but not at the end of the chapter you are in,
  which is what a long audiobook or lecture wants.
- Nothing saved a place in an item. The app keeps no bookmarks or notes: a scout over "bookmark", "moment", "clip", "note"
  found only SponsorBlock segments (`SkipSegment`), the item's own chapters, and `NotForMe` (a rejection list, a store with
  the backup and diagnostics precedent, but a different meaning).

## Decision

### 1. Notification actions (one handler, three ways in)

- **One handler.** `ItemNotificationActions.perform(action, ids, positionMs, from)` (`:app`, `notifications/`) does every
  notification action for every way in. Play next and Add go through the queue's own methods, so the remembered
  destination (ADRs 152, 169) and `placingNext` (ADR 195) apply unchanged: one item uses `playNext` / `enqueue`, several use
  `playNextAll` / `enqueueAll`. Download goes through `DownloadChooser.requestWithoutAsking`, a sibling of `request` that
  never shows a dialog and logs why. Titles in the toast reply go through `ItemShields.titleOf` (ADR 141); the log keeps the
  real id.
- **Three ways in, one path.**
  - The **playback notification** (Media3 `MediaNotification`) gets two overflow buttons (`ItemActionButtons`,
    `:core:playback`): Save this moment and Download. It offers **no queue actions**: they would act on the item playing,
    which is always in the queue, so they would nearly always answer "already in the queue" (a builder's finding, and the
    coordinator's call to drop them, 2026-12-11; `PlaybackNotificationButtonsTest`). A button is a session custom command, and the
    service forwards it to the app's own controller as `ACTION_ITEM_ACTION_REQUEST` carrying the playing item's id and
    position, as the queue-skip buttons already do. `Media3PlaybackController` exposes it as `itemActionRequests`, and
    `AppContainer` collects it into `perform`.
  - The **download notifications** (the per-item running one, and the aggregate progress one) get Play next and Add to
    queue beside their existing Cancel, through `ItemActionReceiver`. The aggregate notification applies to every item that
    is active in it (the multi-item case). Neither gets Download: they are already downloading.
  - The player's **Save this moment** button reaches the same `perform`.
- **No dialog where none can be hosted.** The notification is not an Activity, so the download uses the remembered choice
  (`downloadChoice`) where there is one, and otherwise the cheap default: the sound for an item with a sound-or-video
  choice (what the queue's own auto-download uses), a song's sound, or the whole file where there is no choice. The place is
  `suggestedPlace()`. The line says which of those applied and why.
- **The answer is shown.** Each action ends with a toast (`ItemActionToasts`, emoji-led, plural-aware): "⏭️ Plays next: X",
  "➕ 3 items added to the queue", "⬇️ Downloading: X", and the refusal ("📭 Not added: already in the queue, or it cannot be
  queued").
- **Slots.** The playback buttons are `SLOT_OVERFLOW`, after the Listen/Watch switch and the queue-skip buttons.
- Not changed: the Home server's cancel notice has no item to resolve, so it gets no actions (listed below).

### 2. Sleep timer "end of chapter"

- `SleepTimer.stopAtEndOfChapter(owner)` is one more arm on the existing seam. It stops at the end of the chapter playing now
  through the same fade as every sleep timer (ADR 166): a new state `SleepTimerState.AtEndOfChapter(title)`.
- **The pure rule is in `:core:domain`** (`ChapterBoundaries`): `endOfChapterAt(chapters, positionMs, durationMs)` and
  `judge(...)` returning `Wait`, `Fire` or `Retarget`. The chapter's end is the next chapter's start, and the last chapter
  ends at the item's end. The last chapter is already "after this item", so it re-uses `stopAfterLastOf` and nothing new.
- **Fire early, as the ticker allows.** The position ticker moves every 500 ms, so the timer fires when the position is within
  `max(2000, speed * 1500)` ms of the boundary rather than waiting to cross it (the existing group-end slack idea). If the
  position jumps past the boundary (a seek forward) the verdict is `Retarget` to the chapter now playing, logged, with the
  fade reset; a seek back simply waits for the new, later boundary.
- **Offered only when the playing item has chapters** (`PlayerLinks.endOfChapter` is null otherwise, so the menu entry is
  absent, not disabled). If the timer is asked anyway with no chapters it refuses and logs the reason.
- **Logged:** the chapter chosen with its title and start, the boundary in ms, each retarget, and the firing with the
  position and the slack.
- A target's own sleep timer (the Pi) is unchanged and offers no end-of-chapter (see todos).

### 3. Moments

- A **moment** is `Moment(id, itemId, title, positionMs, label, savedAtMs)` (`:core:data`, `moments/`), the item id
  canonicalised (`canonicalItemId`) so a download, a stream and a queue copy of one item share their moments. `Moments` is
  the one store (a file, `moments.json`, in the `NotForMe` mould), with the backup (`withMoments`, `moments.v1`) and the
  diagnostics count (`moments.count`).
- **One path, both pillars.** A podcast episode and a video are the same `MediaItem` here; nothing branches on the pillar.
- **Saved** from the player (a tile on the quick strip) and from the playback notification, through `perform(SAVE_MOMENT)`.
  The default label is "Moment at mm:ss" (the player's own `formatClock`).
- **Listed** on the item page (the details section, `ItemDetails`) and on the player's Details tab, with tap to play from
  there, and remove with an undo offer. Tap uses `MomentActions.play`: if the item is already playing it seeks, otherwise it
  records the position as the resume point (`Chosen.BY_SEEKING`) and plays the item through the queue's usual route.
- Not built: renaming (the label is the default). The store supports it (`Moments.rename`); no screen offers it yet.

## Defaults that are the builder's call

- **Two overflow buttons on the playback notification, in this order** (moment, download). Android shows only about five
  actions on a media notification, after Previous, Play/Pause and Next and the switch, so two is a smaller ask than the
  first four-button shape. Not seen on a device.
- **Play next and Add to queue are on the download notifications only**, where the items are often not queued yet. Where
  an item is already queued, the queue's own no-duplicates rule still declines it and the toast says so. The playback
  notification's first shape had them too (built, then dropped the same day); the enum entries stay because the download
  notifications use them.
- **The sound as the unasked download choice** when none is remembered.
- **A moment within 3 s of an existing one on the same item is not saved again** (`AlreadyHeld`, said so), so a double tap
  does not make two.
- **End of chapter is a phone feature for now.**
- **No headset gesture** for Save this moment (the brief said so).

## Consequences

- Every notification action, the player button and any later way in share `ItemNotificationActions`, so a future surface
  (a widget, a tile) is one more caller.
- `PlaybackController` gains `itemActionRequests`, so every implementation and fake carries it (defaulted to empty).
- A moment is local to the phone and its backup. It does not sync to the Pi or another phone.
- The new log tags are `item-actions`, `moments`, and the existing sleep tag: `dewidebug found N of M notified item(s)`,
  `dewidebug ... asked for from <way in>, where no dialog can be shown: <reason>`, `dewidebug moment "<label>" (<way in>) ...`,
  and the chapter lines above. Each names its inputs and reason.

## Not verified

No device or emulator was used (the pack's rules). Unproven: that both overflow buttons appear on the Pixel 7 and
Pixel 4a notification shade; the look of the quick-strip tile and the moments list; the toast on a locked screen.
