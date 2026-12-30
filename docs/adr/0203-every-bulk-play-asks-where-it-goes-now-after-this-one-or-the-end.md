---
title: Every bulk play asks where it goes: now, after this one, or the end of the queue
in_short: What asks where a whole list goes: now, after this one, or the end of the queue
kind: adr
status: accepted
updated: 2026-12-12
---

# 203. Every bulk play asks where it goes: now, after this one, or the end of the queue

- Status: Accepted
- Date: 2026-12-02
- Amended 2026-12-12 by [ADR 243](0243-queue-placement-put-the-playing-item-after-a-row-play-next-moves-what-is-queued-a-row-tap-asks-and-a-device-queue-opens-on-what-is-playing.md): the "Row-tap play from here" exemption below is reversed. A row tap that plays the rest of a list asks too (phone media list, Jellyfin list, local playlist, Ask card rows, torrent group at home, torrent search hit, audiobook Play and chapter), through `playFromHere`. Single-item plays and the Shorts reel binding stay direct.

## Context

Dewi, 2026-12-02: pressing Shuffle on an artist replaced whatever was playing. He wanted an option to do that after the
current item, applied across the board and not just for shuffling an artist: *"maybe ask me oh play now or after this"*.
Until now every bulk play (Play, Shuffle, Play all on a list, an album, a playlist, a pin) was hard-wired to "now", and
the only other places a run could go were separate buttons ("Add to end", "Queue all") or menu rows (Play next, Add to
queue) that did not exist on every list.

## Decision

- **One placement type, in `:core:data`: `PlayPlacement`** (`NOW`, `AFTER_CURRENT`, `END`). It maps one to one onto the
  existing `QueueMode` (`PLAY`, `NEXT`, `END`), so a Pi target needs no new vocabulary. `QueueSnapshot.placingRun` is the
  one function that applies a placement to a queue snapshot: `NOW` is `insertingAllAtPlace`, `AFTER_CURRENT` is
  `insertingAllNext`, `END` is `appendingAll`. The Pi's `TargetDeck` calls the same function, so the phone and a target
  cannot disagree about what a placement means.
- **One entry on the phone: `PlaybackQueue.placeAll(placement, items, group, startAt, reason, local)`.** It dispatches to
  the existing `playAll` / `playNextAll` / `enqueueAll`, each of which already hands a person's own request to the remembered
  Play on... target through `redirected(...)` (ADRs 152, 169). That is why a target works with no extra code: the mode is
  sent exactly as Play next and Add to queue already were. `playHere`, the fallback when a target refuses, now goes through
  `placeAll` as well.
- **"After this one" reuses the Play-next stacking rule, `placingNext` (ADR 195).** A run placed after the current item goes
  behind the last item that was put next, not in front of it, and becomes the new end of that chain. Reason: Dewi's morning
  order (A, then B, then C each placed after this one) must play A, B, C, and a bulk run is the same gesture as a single
  Play next, so a second rule would make "after this one" mean something different depending on how many items were
  chosen. The chain, its resets and its persistence are unchanged.
- **One chooser, `PlacementChooser`, mounted once in the shell** (`PlacementChoiceAsk` in `ShellOverlays`), the way
  `DownloadChooser` already is (ADR 77). A view model, screen or pin action calls `chooser.ask(entryPoint, title, count) {
  placement -> ... }`, or `askToShuffle(...)` for a shuffle; nothing builds its own dialog. The dialog shows the three
  choices as buttons ("▶️ Now", "⏭️ After this one", "➕ End of queue"), the last choice highlighted and marked "Last chosen",
  and every choice still offered. Cancel does nothing.
- **The last pick is remembered** in `AppPreferences.Settings.playPlacement`, stored as the enum name under `play_placement`
  (an unknown stored name reads as `NOW`). It survives restarts and is shared by every entry point.
- **A shuffle asks once.** The old shuffle dialog's "random starting points" tick moved into the placement dialog, so a
  shuffle is one question, not two. **A channel is one dialog too (amended 2026-12-02):** the old "Include Shorts?" dialog is
  gone and its answer is a 🎬 Include Shorts tick inside the Where dialog, shown only when the source has a channel
  (`PlacementChooser.askToShuffleWithShorts`, `Ask.offersShorts`); the tick starts unticked on a fresh install and **from 2026-12-03 opens as it was last left**
  (`AppPreferences.Settings.shuffleIncludeShorts`, stored as `shuffle_include_shorts`, in the settings backup beside
  `playPlacement`; an older backup leaves it unticked). Only a dialog that offers the tick writes it, and Cancel writes nothing.
  A shuffle that finds no chooser on screen goes as last chosen with Videos only. **The 🎲 random-starts tick is remembered the same
  way (amended 2026-12-03, Dewi's decision):** `AppPreferences.Settings.shuffleRandomStarts`, stored as
  `shuffle_random_starts`, in the settings backup beside `playPlacement` and `shuffleIncludeShorts` (an older backup, or a value
  that does not read as true or false, leaves it as it is, unticked on a fresh install). It is written by
  `PlacementChooser.choose` only when the dialog offered the tick (`Ask.shuffles`; a plain ask and Cancel write nothing) and by the
  queue-internal `ShuffleAsk` when its dialog's Shuffle is pressed; both open on the stored value. The session-only
  `LastShuffleChoice` is gone, so there is one copy of the tick and one place that holds it. Shuffle plus
  After or End inserts the shuffled run in its shuffled order. The queue-internal shuffles (reshuffling what is already queued)
  keep the old `ShuffleAsk`, because they place nothing, and share the same remembered tick.
- **Async work still shows on the progress strip.** A shuffle that walks pages still reports through `Operations`; the
  placement is applied when the items arrive, and logged then.
- **Spoken labels carry no emoji** (ADR 43): "Play now", "Play after the current item", "Add to the end of the queue"; the
  remembered button also has the state description "Last chosen".
- **Logged** (`dewidebug`): `placement: <entry point> "<title>" xN -> <placement> [remembered= changed= shuffles=
  randomStarts=]` at the pick, `asking` when shown, `was cancelled` on Cancel, and `place-all <placement> xN: first item now at
  #i of M on this phone (playing #p)` (or "not in this phone's queue (sent to a device...)") where it landed. If no chooser is
  on screen the tap goes as last chosen, with a warning, rather than doing nothing.

### Entry points (consistency sweep, ADR 108)

Asks (the chooser appears): artist Play (top songs) and Shuffle all songs; See all songs Play and Shuffle; album Play and
Shuffle; local playlist Play all; the Library "albums on this phone" Play; an Ask card's Play all; Shuffle all on a channel, a
podcast feed, a source group and the Subscriptions bulk "Shuffle all of these"; a pinned row's tap and the tile menu's Play,
Shuffle, Shuffle again and Shuffle songs for pins that play a run (album, playlist, shuffle-all, artist songs).

**Radio, Mix and Discover stations ask too (amended 2026-12-02).** The question is asked once inside `MusicRadio`
(`start`, `startMix`, `startDiscover` take an optional `PlayPlacement`; `null` means ask through `PlacementChooser.pick`, a
suspend ask that returns the pick or `null` on Cancel), so the nine UI call sites that start a station (artist and album
pages, the song menu, Ask cards, pins) did not each need a dialog. It asks before anything is fetched or the live station is
replaced, so Cancel leaves the queue, the current station and the catalogue untouched; Discover asks after its "already being
found" second-tap guard and before its progress operation begins. The station's first batch then goes in through
`placeAll(placement, ...)`. A pin passes its placement explicitly (the pinned-row tap and the tile menu's Start radio, Start
Discover, Artist radio, Restart radio and Restart Discover now ask, through `asksWhereItGoes`; Radio, Discover and Artist
pins count as `playsARun`), so a Cancel there shows no failure toast; a home-screen shortcut passes nothing and stays Now.
**Top-ups keep appending to the run and never ask again:** a station's later batches go in through
`PlaybackQueue.addToGroup(group, ..., byYou = false)`, which places them behind the last song of that station's queue group
wherever the group sits, and neither `placeAll` nor the chooser is involved. A station placed After or End is a live station
that is not yet playing, and the existing rule decides when it tops up: when three or fewer of its songs are left ahead of the
playhead (`TOP_UP_WHEN_LEFT`), and, once the playhead has reached it, not while something else is playing. So a station with a
full first batch placed After or End waits without fetching until it is being played through. Starting a new station still replaces the live one, so an older station's songs left in the
queue stop topping up even if the new one is placed at the end.

Deliberately not asking, and why:

- **Single-item plays** (a row tap, Play on an episode, history, a notification): one item, and Play next / Add to queue
  already exist for it.
- **Row-tap "play from here"** (Jellyfin, phone media, playlist rows, Ask rows, song rows): a tap on a row means "this one,
  now"; asking on every tap would be a tax.
- **The separate "Add to end" (album), "Queue all" (Ask card), multi-select Play next / Add to queue, pin tile Play next / Add
  to queue, the torrent menu**: they already name their placement.
- **Resumes and automatic plays**: the audiobook resume, torrent Play, `playFromHome`, the Shorts reel binding.
- **Kid TV, home-screen shortcuts, the music toggle pin**: they stay "now" (the kid lock never asks).
- **Queue-internal shuffles**: they reorder, not place.

These are raised with Dewi rather than built (see the report that accompanied this change).

## Consequences

- A Play or Shuffle on a list is one extra tap, which is the point; the highlighted last choice keeps repeat use to a single
  confident tap.
- **Nothing playing starts the run, on the phone as on a deck (amended 2026-12-02, Dewi's follow-up).** One rule,
  `PlayPlacement.startsRun(somethingPlaying)` (`NOW`, or nothing playing), is used by `TargetDeck` and by
  `PlaybackQueue.placeAll`. On the phone "nothing playing" means the queue is empty, or the player has no state, or the
  current item has ended; a paused item with a current item counts as playing, so After and End just queue. The run is
  placed where the placement says (behind the remembered place for After, at the end for End) and its first item (or
  `startAt`) is then played. A run sent to a target starts nothing on the phone. Logged as `dewidebug place-all <placement>
  xN: <why> -> the run starts | the run only queues` and `starting "<title>" at #i of M because nothing was playing`.
- **A paused Pi deck is not idle either (amended 2026-12-03, Dewi: "yes").** The deck used to read `!playing` as idle, so After
  and End on a paused deck started the run and jumped away from the paused item. The "is something loaded" answer now lives in
  the same shared place as `startsRun`: `PlayPlacement.somethingLoaded(hasCurrentItem, currentEnded)` (true for an item that is
  loaded and has not ended, playing or paused) and `PlayPlacement.loadedReason(...)`, which the phone's
  `PlaybackQueue.somethingIsPlaying` and `TargetDeck` both call, so they cannot drift. A deck has no "ended" signal of its own
  (a finished deck keeps its last item as `queue.current`), so `TargetDeck` records `ended` when it runs off the end of the
  queue, finishes a treat or stops after the last item with the sleep timer, and clears it when an item plays again; the check
  is made before the run is placed. The deck logs `dewidebug <target>: place-all <placement> xN: <why> [playing= hadCurrentItem=
  startWaiting= currentEnded=] -> the run starts | the run only queues`. `ended` is not persisted: after a Pi restart a
  finished deck reads as loaded and paused, so After and End queue and wait for a press of play rather than starting. The
  phone's log line now reads `something is loaded on this phone (<why>)` instead of `something is playing on this phone`.
  `cli/` changed, so the Pi needs a deploy for this.
- Adding a bulk play entry point means calling `placementChooser.ask` and `placeAll`, never `playAll` directly for a run the
  person chose.
- **The remembered pick is in the backup (amended 2026-12-02).** `AppPreferences.asBackupSettings()` writes
  `playPlacement` (the enum name) and restores it only for a known name; a backup from before it existed, or one holding a name
  a newer build wrote, leaves the current value alone (a fresh install keeps `NOW`). `shuffleIncludeShorts` travels the same way (written as
  `true` or `false`, restored only when it reads as one; an older backup leaves it unticked).

## Tests

- `:core:data` `PlayPlacementTest`: Now, After and End; behind a Play-next chain; two After runs stack; shuffled order
  kept; nothing playing; an empty run; an already-queued item moves; the group travels; the mode mapping; `startsRun` for
  something playing and for nothing playing; `somethingLoaded` and `loadedReason` (a paused item is loaded, an ended one and
  an empty queue are not).
- `:app` `PlaceAllWhereTheListenerChoseTest` (phone and target for each placement; nothing playing starts the run for After
  and End, an ended item and an empty queue count as nothing playing, a paused item only queues, `startAt` honoured, a target
  chosen means the phone starts nothing), `PlacementChooserTest` (remembers the pick, cancel, no chooser on screen, shuffle
  tick, the Shorts offer, `pick` for a waiting station: answer, cancel, replaced, no chooser), `PreferenceBackupTest` (the
  placement round trip, an older backup, an unknown name; the same three for the Shorts tick), `PlacementChooserTest` also
  covers the Shorts tick remembered ticked and unticked, left alone by a dialog without the tick and by Cancel, `MusicRadioPlacementTest` and `MusicDiscoverTest` (a station or mix
  or Discover goes where it was told, Cancel starts nothing and fetches nothing, a named placement is not asked, a top-up
  keeps appending and never asks), `PinsTest` and `PinMenuTest` (a station pin honours its placement, a shortcut stays Now, which
  actions ask).
- `:cli` `TargetDeckPlacementTest` (Now, After and End on a deck; chain; group; idle deck; the deck starts a run exactly when
  `startsRun` says so; from 2026-12-03 a paused deck with After or End only queues and stays paused, a deck whose last item
  ended starts the run, Now still starts, and the deck agrees with `PlayPlacement.somethingLoaded` for every combination).
  Seen red first on the three paused-deck cases.
- Instrumented (compiled, run in CI only): `PlacementChoiceTest` (three choices, last choice marked, picks call through, the
  Shorts tick shown only when offered, Now with Shorts included calls through with both), `PlayPlacementPreferenceTest` (round
  trip on its own prefs file, and the Shorts tick: unticked fresh, kept ticked or unticked across instances),
  `PlacementChoiceTest` (the Shorts tick opens as it was last left, is carried from one dialog to the next, and Cancel leaves it), and `ShuffleAllActionTest` / `GroupChipShuffleTest` updated for the chooser and the merged
  Shorts tick, with After and End shuffles.
