---
title: 🎶 Playlists from phone files and Totum items, played as a group, with copy or move of phone audio to the Pi
kind: todo
area: library/pi
priority: medium
status: partly built 2026-12-12 (wave F pack F10, ADR 244: phone files in playlists, Add files, a playlist plays as a group, Copy to the Pi as a copy; JVM tests only). Still open: the Jellyfin library, a move, duplicates by content, the Pi playing a mixed playlist (see "Built" below)
updated: 2026-12-24
---

## Built 2026-12-12 ([ADR 244](../adr/0244-a-search-says-where-it-searches-from-a-picked-file-is-a-phone-file-and-a-phone-file-can-be-copied-to-the-pi.md), [local playlists](../features/local-playlists.md))

Dewi, 2026-12-12: *"I'd love to be able to create playlists from any file on my phone or anything in Totum ... which act like a group
within the current queue ... maybe if I add audio files to Totum I have an option to move them to the Raspberry Pi"*.

- Question 5 (what a playlist holds): any `PlayableItem`, a phone file included; **Add files** puts picked files into a playlist.
- Question 9 (one item or two): built as both, the playlist plays on the phone, and **Copy to the Pi** is a separate action.
- Questions 3, 4 (move, away or asleep), as built: **copy, never move** (the phone keeps its file); a copy is one upload on the progress
  strip with Cancel and a ✅ or ❌, refused with the reason when it is over the Pi's room limit; away from home it fails like any upload and
  is not queued or resumed after the app is killed.
- Question 2 (duplicates): the Pi id is a hash of the phone path, so the same path twice is one item and "already there" is reported
  without sending; the same bytes at two paths are two items (no content hash).
- **Still open**: 1 and 8 and Dewi's Jellyfin decision (the copy lands in the Pi's downloads, not the Jellyfin music library, and no scan
  is asked for), 3 as a real move, 6 (a playlist holding a phone file still plays on the phone only; the phone row does not know the Pi has a copy), 7 (no tags or transcoding), 10 (the menu action is only on a row, not on a selection).
- **Since 2026-12-24** ([ADR 257](../adr/0257-a-collection-is-downloaded-whole-through-one-seam-and-adding-to-a-playlist-says-what-it-did.md)): a playlist page downloads everything missing in one go and counts a phone file as on the phone.


# 🎶 Playlists from phone files and Totum items, played as a group, with copy or move of phone audio to the Pi

Dewi's request (3 Dec 2026): make a playlist out of audio files on the phone **and** items Totum already knows (a podcast
episode, a video's sound, a downloaded song), play it as one group, and be able to **copy or move the phone's audio files to the
Pi**, so that every Pi device (a speaker, a TV, a browser, a Jellyfin app) can play the playlist, which today they cannot for a
phone file. This extends [ADR 176](../adr/0176-on-this-phone-is-a-source-behind-the-one-player.md) (a phone file is a source behind the one
player) and the "Phone files to the Pi's speakers, TVs and browsers" section of
[phone-media-follow-ups](phone-media-follow-ups.md), which proposed serving the file from the phone at home only; this item asks for the
other way, putting the file on the Pi.

## Dewi's decision

**Files copied to the Pi also go into the Pi's Jellyfin music library**, so Jellyfin (the app on a TV, a browser, the Jellyfin target of
[ADR 187](../adr/0187-a-running-jellyfin-app-is-a-target-the-pi-drives-by-item-id.md)) sees them as music like any other.

## What exists today, and the seams to reuse (named by the scout rule, not yet verified by a builder)

- A phone file is a `PlayHandle` file handle, always played on the phone; ADR 108's 2026-11-14 exception says the Pi's targets cannot reach a
  file only the phone holds, and `TargetsRepository.take` keeps any batch containing one on the phone
  (`app/src/main/java/com/dewijones92/totum/targets/TargetsRepository.kt`).
- A playlist is a stored list (`PlaylistItemColumns` rows; "⭐ Starred" and the pinned playlists of Kid TV and the treat button are the
  existing kinds); "played as a group" is the queue's `QueueGroup` (`TargetEntry.groupId`/`groupTitle`, `core/data/.../targets/Targets.kt:66`),
  which the Pi's deck already carries per entry.
- The Pi side of a stored file is the Pi's own downloads (`HomeDownloads`, ADR 110) and the Jellyfin route (ADR 154); the phone talks to
  the Pi only through `HomeServerAuth` (a per-device token, ADR 90) and never puts the token in a link.
- Anything that leaves the phone with a title goes through `ItemShield`/`ItemFace` and the one redactor (hard stop 5 and ADRs 140, 141, 159).

## Open questions for refining (none of these is decided)

1. **Where on the Pi do the copies live?** In the Pi's Jellyfin music library folder directly, or in a Totum folder that Jellyfin's library
   also points at? Jellyfin identifies tracks from the file's tags and path (artist/album/track), so what folder shape does Totum write, and
   what does it do for a file with no tags?
2. **Duplicate names.** Two phone files called `voice memo.m4a`, or a file already on the Pi: overwrite, keep both with a suffix, skip when the
   bytes match (a hash), or ask? Which rule answers "is this already there"?
3. **"Move": deleting from the phone.** After a move, the phone's file is gone: when exactly (after the Pi confirms the bytes, after Jellyfin has
   scanned them), what if the upload was interrupted, and is it Undo-able? Deleting a user's file is irreversible, so this needs Dewi's explicit
   word on the confirm and on whether move exists at all or copy is enough. (Android scoped storage may also refuse a delete of a file another
   app owns.)
4. **Copy when the Pi is away or asleep.** At home only, like ADR 176's proposal, or through the same path "At home" downloads use when away?
   A queue of copies is a long async operation: it needs the progress strip, Cancel and a result (the repo's "every async operation shows itself"
   rule), and resume after the app is killed.
5. **What a playlist holds.** A list of item ids that can mix a phone file (only playable where the phone is) and a Totum item (playable
   anywhere)? Does the playlist remember each member's current location, so that a copied file becomes playable on the Pi and the playlist
   then plays on any device without edits?
6. **Playing a mixed playlist on a Pi target before the copies are done.** Refuse, play only what the Pi can reach (with a message saying how
   many were left), or copy first? ADR 108 says a batch containing a phone file stays on the phone today.
7. **Format.** Do phone files go as they are, or does the Pi transcode (the existing Pi sound chain re-encodes for TVs anyway)? Which container
   and tags does Jellyfin need to treat a `.m4a` or a voice recording as music rather than a video or nothing?
8. **Which Jellyfin library, and who scans it.** Does Totum ask Jellyfin to scan after a copy (an API key is not held today; the Pi has a way to
   force a scan, see the Jellyfin library notes), and what does the phone show while the scan runs?
9. **Is this one item or two?** "Playlists from phone files and Totum items, played as a group" can ship without any copying (the playlist plays
   on the phone); the copy or move is the part that needs the Pi. Does Dewi want them as two batches?
10. **Where it lives in the UI.** The On this phone Audio tab (a Send to the Pi action on a selection, like the queue's bulk actions) or the
    playlist page, or both, and does it join the existing Play on… chooser?

## Tests the build would need

Unit tests for the copy rule (duplicates, interrupted upload, tag-less files) red first; a `TargetsRepository.take` test showing a copied file
now leaves the phone-only set; a Pi-side test that a received file lands under the Jellyfin library path; an end-to-end test against a stand-in
Pi, plus a log line for each decision (copied, skipped as a duplicate, refused and why, deleted from the phone) so a report settles whether it
worked on a real phone.
