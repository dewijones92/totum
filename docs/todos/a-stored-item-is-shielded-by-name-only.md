---
title: The shield knows a stored item by its channel name only
kind: todo
status: open
area: ai/video
priority: low
updated: 2026-12-24
---

# The shield knows a stored item by its channel name only

Found in the bug hunt of 2026-12-24, beside the home-screen icon that showed a shielded video's picture.

`ItemShield.titleOf(item: BackupItem)` (`:core:data` `backup/BackupItems.kt`) passes on the id, the title and the author, and
drops the item's `sourceUrl`. `SpoilerShield` matches a channel by its id, taken from that link, or by its name. So a pinned,
starred or backed-up item from a shielded channel is recognised only by the author's name: if the channel has been renamed, or
the item was stored without an author, its real title is shown where a stored item is named (a pin's title, for one). Its picture
goes through `ItemShield.face(item)` with the whole item and is hidden.

To do: pass the whole item (`item.toPlayable()?.item`, falling back to today's three facts when it cannot be rebuilt), check the
other callers of the three-fact `titleOf` (stats, Ask's taste, the play log) for a link they could pass too, and pin it with a
test: a stored item with no author from a shielded channel says the safe title.

## The treat button names a shielded video too

Found later the same day, by reading. `Treat` uses `Pin.title` for its tile, the progress strip and its notification, so a
pinned video the shield hides shows its real title there, although the sheet where it is chosen shows the safe one
(`Pin.titleThrough`). To do: show `titleThrough` in those three places and keep the real title for the log. Left alone here
because the treat button's file is being rewritten on another branch.
