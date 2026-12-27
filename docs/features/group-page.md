---
title: A group page shows its last list while refreshing
kind: feature
status: built 2026-11-06
area: video
updated: 2026-12-25
---

# A group page shows its last list while refreshing

Report 20261103T193146-627bd592: a group page was blank for about 13 s, because `GroupFeed` kept each group's last
list in memory only, so every launch started empty.

- `GroupFeed` now persists the kept lists to `group-feed.json` in the app's files directory, written with
  `File.writeTextReplacing` and reloaded when it is constructed. Items are stored as `BackupItem`s, the same shape the
  queue and downloads use, so a restored row reads like any other.
- The page shows the kept list at once, filtered by the group's current members (`lastKnown`), under a
  `⏳ Refreshing… showing the last list meanwhile` line while the refresh runs; the live progress strip still reports
  the refresh as before.
- A source that cannot be read keeps its items from the last list rather than being treated as an empty channel, so an
  offline refresh no longer wipes what the page was showing (and what is now on disk). The log says how many sources
  could not be read and how many items stayed.
- `GroupNewsWiring`'s store moved off its private temp-file-and-rename copy onto `writeTextReplacing`.
- Diagnostics: `dewidebug loaded the kept lists …` at start, `dewidebug kept N group list(s) …` after each save, and
  warnings (never silent) when the file cannot be read or written.

Not done: a deleted group's list stays in the file (it is never shown); the file is not in the Drive backup, being a
cache.

## Tests (written 2026-11-14 and 2026-12-24, all but the device check: see [the tests index](../tests/_index.md))

`GroupFeed` with a file: a list survives a new instance; a member removed from the group is not shown from the kept
list; a corrupt file starts empty and is logged; a failed member's items are carried over and a member that returns
nothing is not; two groups finishing together leave both in the file. `FileGroupNewsStore` round trip. The last list stays
under the "Refreshing" line until the new one arrives (`AGroupPageKeepsItsLastListWhileRefreshingTest`). Still owed: a device
check that a cold start shows the list at once.

## Tests owed (2026-11-06 consistency sweep)

Unticking a channel in the edit sheet offers Undo on the sheet's own snackbar and ticks it again: written 2026-12-24,
`GroupEditSheetTest` (instrumented).

## 2026-12-24: Undo puts a channel back where it stood

Undo after unticking a channel in the edit sheet used to add it at the end of the group. The store now hands back the slot
the channel left and puts it back there, whichever of several removals is undone first; if another channel has taken the
slot since, that one moves down. Log (`group`): `"<channel>" removed from slot N of "<group>"`, `put back in slot N of …`.

## 2026-11-13: the page filters, and the edit sheet finds every match

- The group page has the shared sort and fuzzy filter (the funnel toggle next to the sort icon) over the merged list;
  "New since you last looked" and "Earlier" are filtered together.
- The edit sheet's channel search is fuzzy and shows **every** match under a count line. Root cause of "I couldn't find
  Tennis Tub": the search was a substring match over the account's subscriptions in subscription order, cut silently to the
  first 30, and "tennis" matches 62 of Dewi's channels with Tennis Tub the 43rd. Test: `GroupEditMatchesTest`.
- "Add channel to group" (and "Add show to group" for a podcast) is in every item's menu next to Go to channel; it
  resolves the item's channel or show and opens the group picker.
- On the Videos tab, a group with a channel that cannot be read keeps the videos last known for that channel (2026-12-25, [ADR 280](../adr/0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md)).
  Test: `VideosGroupFeedTest`.
