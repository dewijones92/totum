---
title: The shield knows a stored item by its channel name only
kind: todo
status: done 2026-12-25 (ADR 281)
area: ai/video
priority: low
updated: 2026-12-25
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

**Done on 2026-12-25.** `ItemShield.titleOf(BackupItem)` passes the whole item, with the three facts as the fallback
(`SpoilerShieldTest`, 2 new). The other callers were read: a stats `Listen` and a played item in Ask's taste keep no link, and what Ask
sends to the model was left as it is.

## The treat button names a shielded video too

Found later the same day, by reading, and **done on 2026-12-24**: `Treat` used `Pin.title` for its tile, the progress strip and its
notification. They now show `Pin.titleThrough`, as the sheet does, and the log keeps the real title (`TreatTest`, 2 new).
