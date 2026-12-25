---
title: What was asked for is kept until it is done or said to have failed
kind: adr
status: accepted
updated: 2026-12-25
---

# 281. What was asked for is kept until it is done or said to have failed

- Status: Accepted
- Date: 2026-12-25
- Extends: [ADR 80](0080-choose-episodes-to-download-and-resume-interrupted-ones.md) (interrupted downloads),
  [ADR 110](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md) (downloads at home),
  [ADR 149](0149-trip-mode-fills-the-phone-through-the-existing-download-paths.md) (trip mode),
  [ADR 212](0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md) (a bad network pauses),
  [ADR 280](0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md) (a failed look)
- Source: faults found by reading the code on 25 December 2026, while Dewi is away. None came from a report. The choices are
  Claude's.

## Context

Dewi changes the queue, restores a backup, asks for a video, deletes a film at home. In each of these the app could drop the
request, or half of it, and look as if it had worked.

## Decision

### The queue

- **A save that failed is tried again** after 1, 5, 15 and then every 60 seconds, always with the queue as it is by then, so an
  older queue never lands over a newer one (`QueueSaver`). One failed write used to end all saving until the next start. The first
  failure in a row is shown: "⚠️ Your queue can't be saved right now (…). Totum keeps trying. If the phone is full, free some
  space". Every failure is logged.
- **A restored queue goes into the running queue, last of all the restore's steps, with Undo** (`QueueRestored`). It used to be
  written to disk behind the running queue, and the next change saved the old one over it. What is playing goes on: its row takes
  the cursor, or stays as the first row when the backup lacks it. The restore itself plays, downloads and sends nothing; automatic
  downloads then follow their ordinary rules for the queue as it is. Undo puts the old rows and cursor back, and is refused once the queue has changed.
- A backup whose queue rows cannot be read at all leaves the queue as it is. The log says how many rows could not be read.
- When the queue never loaded in this run, the rows go to disk for the next start, the message says so, and a late load cannot put
  the old rows over them.

### Subscriptions

- **An OPML export waits for the YouTube channels** as the JSON export does, or is refused: "❌ Not exported: …". It used to hold
  podcasts only and say it had worked.
- **A channel list that was cut short joins the one held**, in the same sign-in only, and stays marked as partly read. A complete
  read still replaces everything, so a channel unfollowed elsewhere goes. A follow YouTube has not answered yet is not kept as if it
  had been accepted.

### Downloads

- **A bad network pauses a video that replaces a sound copy**, as ADR 212 says for every other download. The sound copy's row is
  not written while the video is fetched, so it plays all the time, also after a restart. The upgrade is remembered on disk and goes
  on from its bytes. Only a cancel, a delete or a give-up drops it. After two fresh starts of the app without an end it gives up.
- **A video asked for while its sound is being fetched is fetched when the sound has landed.** The sound is not fetched twice, the
  two never run side by side, and the limit on downloads at once holds. A sound that is waiting for the network gives way to the
  video. A cancel drops both.
- **Retry on an upgrade that failed asks for the video** and keeps the sound copy until it lands. It used to drop the sound copy.
- **What an abandoned upgrade leaves is cleared at start-up**, its folder included. What a running or paused upgrade owns is kept.
- **A better copy has its own date.** The date of a download is kept only for the same file, the same kind (sound or video) and
  the same picture height. A height learned later is not a change.

### Downloads at home

- **Clearing a failed phone copy never touches the Pi's file**, whichever way it is cleared (its ✕, Clear all, the weekly tidy).
  Deleting a finished download still deletes both copies.
- **The banner's offer to fetch a smaller copy**, for a phone that cannot show the picture, replaces the phone's copy only. It used to
  delete the Pi's file too.
- **A delete, a cancel or a retry the Pi never heard is said.** It is a notice only: nothing is kept to be done later, because the
  file may have been fetched again on purpose by then.

| Asked for | Notice when the Pi cannot be reached |
|---|---|
| delete | "⚠️ 🏠 Pi couldn't be reached, so its copy is still there · …" |
| cancel | "⚠️ 🏠 Pi couldn't be reached, so it may still be downloading there · …" |
| retry | "⚠️ 🏠 Pi couldn't be reached, so it was not started again · …" |
| any of them, refused by the Pi | "❌ 🏠 Pi did not do that · … · its reason" |

- When the phone has only the list as last heard, the Pi is asked for the current one first, so a cancel cannot delete a download
  that has finished since.
- **Trip mode passes over a queued film on the Pi that does not fit**, with its reason. It used to ask for it once a minute. Queued
  files take the free space first, in queue order, and a smaller one after it still goes. A copy still arriving keeps the room for the
  bytes it has yet to write.
- **A season of a series that could not be read is not an empty season.** The episode plays on its own, and nothing is offered as
  next, until the whole list can be read.

### Devices the Pi plays to

- **Send to… waits for a device that is still starting**, as photos and the treat button do. The phone plays on, and its queue moves
  when the device is known to play.
- **An item starts from its own place.** After an item that cannot be played, the next one starts at its beginning when a place had
  been asked for, else where the account has it. A device that cannot be reached holds the new item's place, not that of the one before.

### Smaller

- A feed that gives two episodes one id lists the first. Two rows with one key closed the app on the page of a podcast not followed.
- Reading far down New uploads no longer makes the newest uploads new again.
- A pin or a download at home is known to the spoiler shield by its channel's link too, not only by its author.

## What this costs

- A phone that stays full writes one log line a minute for the queue.
- A paused upgrade shows its pause in its notification only: the item's row says "downloaded" throughout, because it is. The progress
  strip of a batch does not count it among the paused ones either.
- On the Pi, which always counts as online, an upgrade that keeps failing for the network is tried again for ever, like any other
  download there. Until it ends, the Pi refuses a file sent to it for the same item as busy.
- A refused OPML export leaves the empty file the file picker had already made.

## Not changed, and why

- A sound the Pi changes itself (skip silence, boost) can take a broken connection for the end:
  [todo](../todos/a-sound-the-pi-changes-itself-can-end-early.md). It rests on what ffmpeg does with half an input, which has to be
  measured first.
- An old mark on YouTube can win over a newer place: [todo](../todos/an-account-mark-without-a-time-beats-a-newer-place.md), held for
  Dewi.
- Downloads from dead hosts may hold up the others: [todo](../todos/dead-hosts-may-hold-up-automatic-downloads.md). A test measures
  it; nothing is changed.
- A whole group cannot be removed in one tap: [todo](../todos/download-group-remove.md). On the Pi that cannot be undone, so it waits
  for Dewi.

## Amended 2026-12-25 (bug hunt 9)

Three points this ADR had left open, and one more.

**A copy from the Pi is no larger than what was asked for** (`HomeCopyFirst`, `AskedHeight`). The Pi's finished file was taken whatever
its height.

| Asked for | The Pi's file | What the phone gets |
|---|---|---|
| a height from the download sheet | fits, or its height is not known | the Pi's file |
| the same | taller | the other source, at the height asked for |
| the same | taller, and there is no other source, or it refuses or no longer has the video | the Pi's file, and a notice with both heights |
| "a smaller copy" (the phone cannot show the picture) | fits | the Pi's file |
| the same | taller, or its height is not known | the other source; if there is none, "There is no smaller copy of it", and it is not offered again for that file |

- An automatic download names no height, so it still takes the Pi's file and asks YouTube nothing.
- When the other source has only the sound of a video, that counts as not having it: the Pi's file comes instead. On the phone too, sound
  that comes when a video was asked for never replaces a video already there, whatever height was asked for. It is not tried again by
  itself, because each try would fetch the sound once more.
- A Pi file taken for want of another goes on from the bytes already copied after a break, and the other source is not asked again
  for the same height (a small mark beside the unfinished file says so).
- A download that was waiting or paused when the app was updated keeps its height, as a height from the download sheet. The older
  version did not note "a smaller copy" as such, so one of those goes on in the same way.
- A smaller copy that turns out taller than asked for is not kept. The copy on the phone stays until a smaller one has landed.

**A replacement that failed is remembered** (`FailedUpgrades`, in the notes beside the downloads, so it holds across a restart). A video
from the Pi that fails for good over a sound copy is not started again at each read of the Pi's list. A tap still starts it, and so does
a file the Pi finished after the failure. The sound copy is not touched. Cancelling a replacement counts as "cancelled by you", as it
does for any other download.

**A backup keeps the queue's groups** as a section of its own (`Backup.queueGroups`: id, name, the ids of its items). They are not
fields on `BackupItem`, because that is also what the phone sends to the Pi. The version stays 1: the released app ignores a section it
does not know, and an old file has none. A group none of whose items is left is not made. The Drive copy leaves the queue out, and so
its groups.

**A group with failed files can be tried again in one tap**, on the phone and on the Pi. Only its failed files are asked for.

- On the phone each file keeps the network rule it had, so one meant for Wi-Fi waits for Wi-Fi (`DownloadManager.retryMany`). One row's
  own Try again uses any network, as before, and so does "Try all again" above the list
  ([todo](../todos/two-try-again-buttons-two-network-rules.md)).
- On the Pi the files are asked for one after the other and the list is read once at the end. When the Pi does not answer, the rest are
  not sent, and one notice names them all.

What this costs: a Pi whose clock is behind can make a new file look older than the failure, and then only a tap copies it.

## How to see it in a report

| Tag | Line |
|---|---|
| `queue` | `the queue could not be saved (failure N in a row, …)` and `the queue was saved after N failed save(s)` |
| `queue` | `restore: the queue went from A to B row(s) …`, `restore: the saved queue was never loaded in this run …` |
| `subs` | `OPML export built: …`, `OPML export refused`, `the channel list was cut short at N; K channel(s) already held are kept …` |
| `download` | `… the video is asked for while its sound is being fetched …`, `… its new copy was interrupted by the app stopping …`, `… belongs to an upgrade still to be finished; kept`, `… the new download failed (…); the sound copy is kept …` |
| `backup` | `N of the backup's M queue row(s) cannot be read …`, `the backup's queue: N row(s), M of them in K group(s) …` |
| `download` | `… [asked=… atHome=… oneSize=…]` for what `HomeCopyFirst` picked, `no copy at … to be had (…)`, `retry of N at once, each by the network rule it had: …` |
| `home` | `… the Pi has finished it again since its copy to the phone failed (…), so the new file is copied` |
| `downloads` | `group …: try again asked for N failed file(s) of M` |
| `home` | `… a failed phone copy was cleared; its copy at home is kept`, `told that N delete(s) at home did not happen: …` |
| `targets` | `send to …: it is still starting; the phone plays on until it is known to play there` |
| `jellyfin` | `next after S…E… …: not known, …`, `… could not be read whole …, so it plays on its own` |
| `podcast` | `"<show>" (…) names N episode(s) twice under one id …` |

## Tests

Listed in [docs/tests](../tests/_index.md), "Bug hunt 8".
