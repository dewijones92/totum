---
title: The Pi keeps the play log of its targets and the phone collects it into History
kind: adr
status: accepted
updated: 2026-12-08
---

# 224. The Pi keeps the play log of its targets and the phone collects it into History

- Status: Accepted (JVM-proved end to end; not yet seen on a real TV)
- Date: 2026-12-08
- Amends: [ADR 220](0220-history-and-every-row-say-which-device-an-item-was-played-on-or-is-in-progress-on.md) (its bullet
  "Pi plays are recorded from what the phone reads": the phone is no longer the observer when the Pi offers a log). ADR 220
  stays the authority for the device column, `PlayedOn`, the marks and the words.

## Context

Dewi, 2026-12-08: History must show plays on every Pi target (LG TV, soundbar, Chromecast, browser, Jellyfin: anything in
`/targets`), even when they began while the Totum app was closed or not looking, each marked with its device exactly as
today. ADR 220 recorded a Pi play only when the phone itself read a `/targets` list or a queue answer that showed an item
playing, so a film started from Home Assistant, a browser or the TV's own Jellyfin app while the phone was in a pocket, or a
queue that moved on to its next item by itself, never reached History: the phone could only record what it happened to be
looking at.

## Decision

- **The Pi is the observer.** `TargetDecks` looks at every held deck every 2 seconds (`PLAY_LOOK_EVERY_MS`, a read of
  in-memory state: `TargetDeck.state()` takes no lock and makes no network call) and notes every answer a `/targets/queue` or
  `/targets/control` request gives. Both go through `PlayJournalKeeper`, which runs the SAME shared rule as the phone,
  `TargetPlayLog.seen` (through `TargetPlayTracker` in `:core:data`, which the phone's `TargetPlayRecorder` now also uses:
  one copy of "what counts as a play", the seeding on the first whole read and the pause-is-not-a-play memory). An item that
  begins playing on a target where it was not already the playing one is a play; the first whole look only seeds.
- **A bounded, persisted journal.** `TargetPlayJournal` (`:core:data`, pure) holds entries `{seq, targetId, label, item,
  atMs}`: `seq` is monotonic, `label` is `Target.markLabel()` (the label ADR 220 stores, so a device renamed later still
  reads as it did), `item` is the item as the phone sent it (`BackupItem`, so it round-trips into a `PlayableItem`). It
  keeps **500 plays or 30 days, whichever is smaller**, pruned on every append and on open; every append and every prune is a
  `dewidebug plays journal:` line. `PlayJournalKeeper` stores it beside the target queues at
  `home/.totum/targets/plays.jsonl`: line 1 is a header `{epoch, highWater}`, then one entry per line. Appends are
  `appendText`; a prune rewrites through `writeTextReplacing` (ADR 213). Numbers never go back: the next `seq` is the larger
  of `highWater + 1` and the highest held `seq + 1`, so a restart after everything aged out still carries on upward. A file
  that cannot be read, or has no readable header, is kept aside (`keepAsideUnreadable`) and a new log with a NEW `epoch`
  starts; a torn or unreadable line is skipped and the file rewritten, so the next append is never glued onto a torn one.
- **`GET /targets/plays?after=<seq>`** on the main listener (behind the device token, which nginx enforces for all of
  `/fetch/targets*`) and, because it is one of `TargetRoutes.PATHS`, on the 8772 loopback listener too. It answers
  `{epoch, latest, plays}`: the entries after `seq` (oldest first, at most 200 a call) and the highest `seq`. With no `after`
  it answers the head only (`latest`, no plays). A non-numeric `after` is a 400; a server built with no journal answers 404.
  While adding it, `POST /targets/<anything but queue>` used to fall through to the control handler; it is now a 404 unless
  the path is `/targets/control`.
- **The phone collects.** `PiPlayCollector` (`:core:data`) keeps a cursor `{epoch, seq}` per home server
  (`PlayCursorStore`; `PrefsPlayCursor` in the app, keyed by the home server base, so it survives a restart and a changed
  server starts clean). `TargetsRepository` collects after each whole `/targets` read, after each command answer
  (`replace`), and once 3 seconds after the app opens (`TotumApplication.collectThePiPlaysSoon`), so a play the phone did
  not see appears when the app opens even if nobody opens a screen. Collections closer than 1.5 s are skipped. Each play
  is recorded through `PlayHistoryStore.record(item, PlayedOn(targetId, label))`, the one place a play and its device are
  recorded, oldest first; the cursor is saved after each success, so a record that throws is retried and nothing is lost
  or doubled.
- **Resync, always logged.** A different `epoch` means the Pi lost its file or started again: the phone reads the new log
  from 0 and records all of it. A `latest` below the cursor on the same epoch (should not happen) adopts the new head and
  records nothing, with a warning. An answer with no plays but a `latest` ahead (the plays were pruned before the phone
  came) moves the cursor up. A play whose item cannot be read as a `PlayableItem` is skipped, logged, and passed.
- **First-contact backfill: adopt the head, record nothing.** The first time a phone meets a home server's log (no cursor
  saved) it saves the log's current `latest` as its cursor and records none of the plays already in it. This is the one
  rule that cannot double-record, whatever the old phone-side recorder already put in History, and it needs no timestamps to
  compare. The cost is named: plays the Pi logged between its deploy and the phone's first contact are not back-filled, and
  neither is a play in that very read. A different rule (record everything, dedupe against History by item and time) was
  rejected because `PlayHistoryStore.record` is a per-item upsert stamped "now": a back-filled old play would jump a newer
  play off the front of History.
- **One source, no doubles.** While the Pi offers its log, the phone's own `TargetPlayRecorder` records nothing
  (`recordsHere = collector.piHoldsLog != true`; it logs "not recorded from this read, the Pi's own play log records it").
  `PiPlayLog` is `UNKNOWN` until the first answer; `OFFERED` once the Pi answers `plays`; `NOT_OFFERED` on a 404 (an older
  server). The recorder stays as the fallback in `UNKNOWN` and `NOT_OFFERED`, so an older Pi, or a Pi the phone cannot reach
  yet, behave as ADR 220 did. A play recorded by the fallback and later also in the log is a per-item upsert with the same
  device, a harmless re-record at worst.
- **What counts is unchanged, by construction.** The rule is `TargetPlayLog.seen`, so nothing new is excluded or included:
  a play is an item that is playing (not starting) where it was not already the playing item, whatever its source, so a
  Home Assistant `file:///sounds/...` sound, a live stream and a Jellyfin item count exactly as they did when the phone saw
  them. A play shorter than the Pi's 2 s look can still be missed. Plays that began on the PHONE itself are still recorded by
  the phone's player (ADR 220), not here.
- **Stamped when collected, not when it began.** `record` stamps History "now" (when the phone collects), so a play that
  began 2 hours ago appears at the front of History when the app opens, ahead of anything played on the phone in between.
  The journal carries `atMs` (when the Pi saw it begin) so a later change can pass it to `record`; this change does not,
  because `record` has no time parameter and adding one changes History's ordering and Room.

## Deploy order: any

| Pi | Phone | What happens |
|---|---|---|
| old | old | ADR 220: the phone records what it reads |
| new | old | The Pi keeps its log, nobody reads it; the old phone records what it reads |
| old | new | `GET /targets/plays` is a 404, `NOT_OFFERED`: the phone's recorder runs as before |
| new | new | The Pi's log is the one source |

## Consequences

- A play on any target that begins while the app is closed now reaches History the next time the app opens or reads, with
  the device's name; everything that reads History sees it (ADR 220's consequence, now without a gap).
- The Pi does one in-memory pass every 2 seconds and appends a line per play; the file is at most 500 lines.
- `TargetPlayRecorder` is now the fallback only, and a second reader of one log is the phone: the shared tracker is the
  only copy of the rule.
- Not done: a timestamp on the History row for a play collected late (see the last Decision bullet).
