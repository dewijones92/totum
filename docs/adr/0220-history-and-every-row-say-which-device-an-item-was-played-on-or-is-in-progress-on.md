---
title: History and every row say which device an item was played on, or is in progress on
kind: adr
status: accepted
updated: 2026-12-28
---

# 220. History and every row say which device an item was played on, or is in progress on

- Status: Accepted
- Date: 2026-12-08

## Context

Finding 306 (report 20261205T082112-d2a34040), with finding 305 behind it (a play on the LG TV was never marked played).
Dewi: History should say where each item was played (this phone, the other phone, the LG TV, the soundbar, the PC screen,
Jellyfin), in the device's own colour, and an item in progress on a device should say so ("▶️ playing on LG TV", "⏸️ paused
at 41:10 on the soundbar"): "lots of options, lots of information, everywhere".

Before this change a play was recorded in ONE place, `PlayHistoryStore.record`, called from the phone's `onPlay` (podcasts
and videos via `recordPlay`) and from `VideoPlaybackLauncher` (the stable watch URL). A play on a Pi target (TV, speaker,
browser, Jellyfin) was never recorded at all: the phone only ever learnt of it by polling `TargetsRepository`. So the
device could not simply be added to an existing record; Pi plays had to start being recorded too. The live "playing on"
mark (`DeviceMarks`, ADR 170) already existed, but only for an item PLAYING right now, and only as the device's label.

## Decision

- **The device is recorded where the play is recorded.** `PlayHistoryStore.record(item, on: PlayedOn? = null)`;
  `PlayedOn(deviceId, label)` carries the device id (the key `TargetColours.of` paints by, ADR 170) and the label made by
  `Target.markLabel()` ("📺 LG TV"), so a device that is renamed or gone later still reads as it did.
  `observePlayedOn()` is the item id to device map every surface reads.
- **A Room column, not the stats log.** `play_history` gains nullable `playedOnId` and `playedOnLabel` (Room 30 to 31, two
  `ALTER TABLE … ADD COLUMN`, `RollBack.kt` updated, `docs/how-to/room-schema.md` followed). The stats log (ADR 44) was
  rejected: it is append-only listens of the phone's own player, so putting the Pi's plays there would change what Stats
  counts (a behaviour change to something shipped), and the device is an attribute of the history row, which History
  already keys by item. A side file would have been a second store for one row's attribute. The cost is the schema bump,
  which blocks the baseline soak for the batch (Room has no downgrade path).
- **Older rows show nothing.** A row recorded before this change has null columns and no device is shown for it: nothing is
  guessed. Replaying an item overwrites its device with the new one, as it already moves the row to the front. Backup and
  restore (`BackupService.restoreHistory`) carry no device, as before.
- **Phone plays are "This phone".** (A play on a nearby device is amended below, 2026-12-28.) The phone's
  `recordPlay` and `VideoPlaybackLauncher` pass `targets.phonePlayedOn()`, which is null when no home server is set up (`TargetsRepository.available` is false), because with one device there is
  nothing to tell apart. A phone casting to a Chromecast or a nearby device is still recorded as This phone: the phone is
  the player there.
- **Pi plays are recorded from what the phone reads.** (Amended by [ADR 224](0224-the-pi-keeps-the-play-log-and-the-phone-collects-it-into-history.md):
  when the Pi offers its own play log the phone collects that instead, and this recorder is the fallback for an older Pi.)
  `TargetPlayLog.seen` (`:core:data`, pure) compares the previous
  read with the new list: an item that is playing (not starting) on a target where that item was not already the playing
  one is a play on that target. A pause and resume of the same item is not a new play; a different item taking over, or
  the same one after the device emptied, is. `TargetsRepository` runs it on every whole read and on every answer to a
  queue request (`replace`), and the FIRST whole read only learns what is already playing, so opening the app while the TV
  plays a film records nothing new. A play that starts and ends between two 2-second reads is never seen by the phone.
  Another builder is making the Pi report a TV end; this change touches no `TargetDeck` code.
- **Where it shows: the one facts seam.** `DeviceMarks` now emits a `DeviceMark` with a state (`STARTING`, `PLAYING`,
  `PAUSED`, `PLAYED`), built by `DeviceMarkRules.marks` from `TargetPlacement.itemsOnDevices` (an item playing, starting,
  or paused part-way, not nearly finished and not live, with the place it stopped), the phone's current item (playing or
  paused) and the history map. `DeviceMark.words()` is the only place the words are made: `▶️ Playing on LG TV`,
  `⏳ Starting on LG TV`, `⏸️ Paused at 41:10 on Soundbar`, `📺 Played on LG TV`. The row badge (`DeviceMarkBadge`, on every
  `MediaItemRow`, so History, the queue, Library, search…) and the item page's About card (`ItemFact.Device`, first in the
  list, through `itemFacts`) both read it, in the device's colour. Priority for one item: playing, then starting, then
  paused (a device first on a tie), then played; a live state is only shown while more than the phone is on offer (as
  before) and only at home, while PLAYED shows wherever the item is listed. Amends ADR 65 (a new fact) and ADR 108 (an
  action's siblings: the badge is on every row kind).
- **Batch-end amendments (2026-12-08).** (1) *One wording.* `deviceStateWords(state, name, positionMs, playedGlyph)` in
  `DeviceMarkBadge.kt` is the only place a device state is put into words, and `DeviceMark.words()` delegates to it. The
  remote queue heading (`RemoteQueue`), the operations strip's "starting" row and the Kid TV tile all call it, so the heading
  now says `⏸️ Paused at 2:05 on LG TV` rather than `Paused on LG TV`, and a starting row says `⏳ Starting on LG TV` with no
  ellipsis. The strings `target_now_playing`, `target_paused`, `ops_starting` and `kidtv_tile_starting` are deleted, and
  `DeviceMarksTest` scans `res/values` so a second wording cannot come back. (2) *Carry on and Up next show the badge.*
  `CarryOnCard` and the Up next rows call `DeviceMarkBadge`, as `MediaItemRow` does; before, an item playing on the TV
  looked untouched on the Library's Carry on shelf. Rows still without it are listed in `docs/features/play-history.md`.
  (3) *The mini player gives the title its width.* The badge sat unweighted in the title's Row, which a Compose Row measures
  first, so a long mark squeezed the title to a sliver (the shape fixed in 3fd845abc for downloads). It now has its own line
  under the title; `DeviceMarkLayoutTest` (androidTest) holds a 320 dp row to one title line wider than tall. (4) *No
  recompute per tick* (ADR 61): the phone's now-playing flow went into the combine without `distinctUntilChanged`, so
  `DeviceMarkRules.marks` ran on every 500 ms position tick. `deviceMarksFlow` (`DeviceMarks.kt`) now de-duplicates the
  phone input and the result, for every caller; `DeviceMarksRecomputeTest` counts the computes.
- **A paused phone has no place in the words.** The phone's position is a playback tick (ADR 61: no UI work per tick), so a
  paused phone item says `⏸️ Paused on This phone`; a paused Pi device carries its place from the Pi's own state.
- **Logged for the field.** `targets` lines: `dewidebug history: <item> began playing on <device> … recorded with that
  device`, the first-read seeding line, and `dewidebug device marks now playing=N paused=N …` on a change (not per tick);
  the diagnostics report carries `deviceMarks.count`, `deviceMarks.byState` and the first 12 items with their device and
  state (`featureDiagnostics`), so a missing or wrong badge can be settled from a report.
- **Deploy order: any.** Nothing crosses the wire: the column is the phone's own and the Pi's state is read as before.

## Consequences

- Pi plays now enter History, so everything that reads History sees them: `MusicHome`, Discover, new uploads, Carry on and
  the Drive backup. That is the intent (a film played on the TV is history), but it is a behaviour change to name.
- A play shorter than the 2-second poll, or one the phone never read (it was away from home), is not recorded.
- Room 31 is the schema every later batch builds on; a baseline soak against the release before this one needs the DB
  rolled back in place.

## 2026-12-08 amendment: the remote queue heading says starting while a deck is starting

The remote queue heading chose between "Playing" and "Paused" only, so a deck that was still starting (a TV waking, a
stream being found) read "⏸️ Paused". `remoteHeadingWords` (beside `deviceStateWords` in `DeviceMarkBadge.kt`) now picks
the state for the heading: starting first, then playing, then paused, and the idle words with nothing queued; the words
themselves still come only from `deviceStateWords`. Test: `DeviceMarksTest` (seen red: "Paused" for a starting deck).

## 2026-12-28 amendment: a play on a nearby device is recorded under that device

While this phone's queue plays on a Chromecast or another nearby device, its plays are recorded under that device
("📺 Played on <its name>") and no longer as This phone: the person saw it there. `phonePlayedOn()` is gone. Both places that
record a play of this phone's queue ask `TargetsRepository.queuePlayedOn(castTo)`, where `castTo` is the nearby device in use or
null. It answers the nearby device, then This phone when a home server is set up, then nothing. A nearby device needs no home
server to be named. Rows recorded earlier keep what they say. Test: `DeviceMarksTest` (what a row then says).
