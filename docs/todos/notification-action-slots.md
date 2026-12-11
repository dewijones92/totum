---
title: Which notification actions Android shows, and in what order
kind: todo
status: open 2026-12-11 (wave E pack I1; ADR 232; two playback buttons, none seen on a device)
priority: low
updated: 2026-12-11
---

# Which notification actions Android shows, and in what order

The playback notification offers Save this moment and Download as overflow buttons after Previous, Play/Pause, Next and the
Listen/Watch switch ([notification-actions-and-moments](../features/notification-actions-and-moments.md)). It first had
Add to queue and Play next too; they were dropped because the playing item is always queued, so they would nearly always
answer "already in the queue". Play next and Add to queue stay on the running-download and download-progress notifications,
where the items are often not queued yet.

Android shows about five actions on a media notification, and it differs by version and by the notification's collapsed or
expanded state, so on a device one of the two may still be hidden.

To do, on the Pixel 7 and Pixel 4a:

- Look at the collapsed and expanded notification and the lock screen. Note which of the two appear and in what order.
- If only one appears, keep Save this moment first, or drop Download from the playback notification (it is also on the item
  sheet and the row).
- Check the download notifications: Play next and Add next to Cancel, and that an item already queued gets the "already in
  the queue" toast rather than silence.
- The report trail answers this too: `dewidebug <action> tapped in the notification ...` lines under `item-actions`.
