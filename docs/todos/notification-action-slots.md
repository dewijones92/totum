---
title: Which notification actions Android shows, and in what order
kind: todo
status: open 2026-12-11 (wave E pack I1; ADR 232; nothing seen on a device)
priority: low
updated: 2026-12-11
---

# Which notification actions Android shows, and in what order

The playback notification now offers Save this moment, Add to queue, Play next and Download as overflow buttons after
Previous, Play/Pause, Next and the Listen/Watch switch ([notification-actions-and-moments](../features/notification-actions-and-moments.md)).
Android shows about five actions on a media notification, and it differs by version and by the notification's collapsed or
expanded state, so on a device some of the four may be hidden.

To do, on the Pixel 7 and Pixel 4a:

- Look at the collapsed and expanded notification and the lock screen. Note which of the four appear and in what order.
- If only some appear, reorder so the most used come first (the author's guess is Add, then Save this moment), or drop
  Download from the playback notification (it is also on the item sheet and the row).
- Check Play next and Add during ordinary queue playback: the playing item is already queued, so they say so. If that
  turns out to be noise, offer them only for an item that is not in the queue.
- The report trail answers this too: `dewidebug <action> tapped in the notification ...` lines under `item-actions`.
