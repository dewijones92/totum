---
title: The same playlists on every device, through the Pi
kind: adr
status: accepted
updated: 2026-12-26
---

# 296. The same playlists on every device, through the Pi

- Status: Accepted
- Date: 2026-12-26
- Source: Dewi, Dec 2026: "I want shared playlists between devices … I don't want to keep creating the same playlist on different
  devices." The way and the words are the coordinator's and Claude's, while Dewi is away.
- Builds on: [ADR 90](0090-a-token-per-device-and-none-in-links.md) (the device's token)

## Decision

**Every device signed in to the Pi has the same playlists.** A playlist made, renamed, filled, emptied or deleted on one is the
same on the others, with no button and no Google account. ⭐ Starred is one of them. "🤖 For you" and the play queue are not.

### Who is right when two devices changed it

- **The Pi puts all changes in one order**, the order in which they reach it. No clock of any device is in the rule, so a wrong one
  loses nothing.
- **Nothing is removed that its device had not seen.** Every make and every add gets a random mark. A remove and a delete name the marks
  their device knew. A song added on the tablet while the phone deletes the playlist is still there, in a playlist with only that song.
- **A first join only adds.** The device says all it has; a playlist joins the one of the same name, and each item is there once. Two
  playlists of one name that one device already had stay two.
- **The last new name to reach the Pi wins.** An item's place is a number the Pi gives, with room between the numbers.
- **A delete is remembered for 30 days**, so a device from a drawer does not bring the playlist back, and "🗑️ Recently deleted" can. A device
  away longer than that gets the list of what is left, and keeps only what it never told anyone.
- **A playlist brought back is itself again.** While it was deleted, a device may have joined its own copy to a newer playlist of that name.
  The two then stay two, on that device too. If that device later switches sharing off and on again, the songs of the two can come together
  in one playlist, because it then says them by name again. Nothing is lost.
- **A restore from a backup is old by definition** (`fromABackup`): it adds playlists and songs, but not what a device removed since.
  It takes turns with the Pi's answers, so that no playlist becomes one with another's while it is half restored.

The rule is pure code in `:core:data` (`data/playlist/shared/`). The Pi runs `SharedPlaylistBook.hear`; the app runs `PlaylistTaker` on the
answer. `SharingPlaylistStore` decorates `LocalPlaylistStore`, so every way in (the picker, a star, undo, a restore) is shared by itself.

### When something in an answer is missing

- **An item only a newer app can read** (a kind of playback this one does not know) is passed over: the number moves on, and everything
  after it arrives. The device remembers its mark without a row, so deleting that playlist here deletes that item too. It counts such items
  for the log and the state report, with the app's version. Once another version of the app runs, it asks once for everything from the
  start, and the item appears in its place.
- **An item the Pi left out because it should be here, but is not**: the device asks from the start the next time. It sends its number
  along, so the Pi also says what is left, and nothing that was removed meanwhile stays behind.
- **An add that was taken back before it was sent** goes without its item. The device then has no row for it, so the Pi leaves nothing out,
  and the device does not take the item for its own. The same item in another playlist does not count as this one either.
- **The answer to a first join was lost**: the batch is sent again, and the Pi answers as it did, also which playlist became which. It says
  what was removed since as well, although that device never got a number.

### What is sent, and when

- One call, `POST /playlists/sync` with the device's token: the changes since the last one, and the number of the last answer. The answer is
  what changed since that number. A change waits in the database, written in the same transaction as the playlist, so neither is lost alone.
- At most 200 changes and 500 items go in one call. A batch has an id, so one whose answer was lost is sent again and counts once.
- **There is no new clock.** The Pi is asked when the app comes to the front, 3 seconds after a change, when the network comes back, on
  signing in, on opening the page, and when the answer about the Pi's jobs carries another number for the playlists.
- **An item goes in the backup's format** (`BackupItem`). A file of the device goes under a digest of its place, without the path; the
  others show it grey with "📱 Only on the phone". Once a copy is on the Pi, it plays from there.
- A log says how many, never which: no title of a file is in one, on the phone or the Pi.

### On the Pi

`playlists/shared.json` in the data directory, replaced whole, with a copy of each of the last seven days beside it. After a start the number
begins with a new word, so a Pi put back to an older file is noticed: the devices then say everything again, and nothing is removed.
Number 0 fits every file: a device that holds it heard of nothing yet, and all it has to say still waits there. (Taken for a strange
number, it made the device say its playlists twice, and the second time brought back what another had deleted. A random test found it.)

The whole file is written for every batch of changes. In daily use that is a few changes at a time. A first join of 6,000 items is 31
batches, so it writes a growing file 31 times. With the short items of the test it ends at 1.6 MB, so about 25 MB are written in all. That
happens once for each device with so much to say, so it stays simple.

## The ways back

1. **The playlists as they were.** Before a device joins for the first time it writes them to `Download/Totum/Totum playlists before
   sharing <date>.json` and keeps the file 30 days. No file, no join, and the page says that this is why. To go back to it: Settings, switch
   **🔄 Same playlists on all your devices** off, then Import and export, **Restore**, and choose the file. It only adds; a playlist that should
   not be there is deleted by hand. With the switch off, neither reaches another device.
2. **The switch.** Off stops every call and leaves every playlist as it is. On again is a first join.
3. **A deleted playlist**: "🗑️ Recently deleted" at the end of the playlists page, 30 days, on every device.
4. **The release.** An app with database version 32 does not open one of version 33. So a revert must keep `MIGRATION_32_33`, the four
   `shared_playlist_*` tables and version 33, and make the switch off by default. It must not take the whole change out.

## What it does not do

- It has no accounts. Whoever signs a device in to this Pi shares its playlists, and a delete there reaches all. That is right for one
  household's Pi, and the switch is per device.
- A file that is at the same place on two phones is taken for the same file.
- Places in a playlist cannot be changed by hand yet; when they can, a move is one more kind of change.
- An older Pi answers that it does not know the call. The page says so, the changes wait, and nothing else is different.

## Considered

- **A Google account** (Drive's app folder): a sign-in every device needs, no order of changes, and the Pi is there already.
- **The last writer wins, by the clock**: a tablet five minutes ahead would win for ever, and an add made offline would be lost.
- **The outbox of [ADR 228](0228-when-the-phone-and-the-pi-cannot-reach-each-other.md)**: it is a file beside the database, so a playlist
  and its change could part. It lends the token, `HomePiCall` and the idea of when to try again.
