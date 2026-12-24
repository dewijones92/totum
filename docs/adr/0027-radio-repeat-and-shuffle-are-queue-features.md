---
title: Radio tops itself up; repeat and shuffle are queue features, for both pillars
kind: adr
status: accepted
updated: 2026-12-24
---

# 27. Radio tops itself up; repeat and shuffle are queue features, for both pillars

- Status: Accepted
- Date: 2026-10-09

## Context

Dewi chose an **endless** radio that tops itself up, and while the Music tab was being built asked for
*"repeat songs, shuffle album, shuffle artist etc ... usual stuff like that"*. Album and artist shuffle
belong to their pages; repeat and shuffling what is queued are not music-specific, and the twin laws
(unified, DRY) say they must not be built twice.

## Decision

- **Radio** (`MusicRadio`): started from a song (long-press "Start radio"), an album or an artist; the
  first batch is inserted after the current item as a "Radio · <seed>" group. When three or fewer of its
  songs are left ahead of the playhead it fetches the continuation and appends to the group
  (`PlaybackQueue.appendToGroup`); songs it already offered are not offered again; up to three empty
  batches are tried; it stops topping up once something outside the group plays. Every decision is logged
  under `[radio]`. Not persisted: after the process dies the queued songs remain and the top-up stops.
- **Repeat** (`RepeatMode` OFF / QUEUE / ONE, a setting, a Repeat tile in the player) is decided in
  `AutoAdvancer`, the one place that decides what happens when an item ends, so it works with the screen
  off. ONE replays the ended item even with auto-play next off, and gapless stands aside; the next button
  still skips. QUEUE starts again from the top (`playFromTheTop`) when nothing after is playable, before
  the related-video fallback.
- **Shuffle up next**: a Queue-header button shuffles everything after the current item; what is playing
  and what came before stay put, and items keep their group.

## Consequences

- A podcast queue can repeat and shuffle exactly as music does.
- Repeat QUEUE wraps without gapless: the first item is not armed from the last.

### Amendment (2026-11-07): `RepeatMode` lives in `:core:domain`

The Pi's targets repeat with the same type ([ADR 155](0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md)),
so `RepeatMode` moved from `:app` (`settings`) to `:core:domain`; nothing about the phone's behaviour changed.

## Amended 2026-10-14: the radio is endless, and says so

Dewi, 2026-10-14: *"make the radio, the music radio, continuous … label it … really obvious"*; report
`20261014T193916`, *"the radio doesn't seem to be infinite"*. The station was held only in memory, so an app
restart (every update) ended it; playing anything outside it stopped it for good; and when YouTube offered no
continuation it simply ran out. Now `MusicRadio` saves its station (`files/radio.txt`) and restores it after a
restart while its songs are queued; playing something else pauses the top-ups until the radio is playing again;
with no continuation left it carries on from its last song (`RadioSeed.forSong`). A radio group's header says
**♾️ Endless radio**, and each radio song is handed to the player marked `playedAs = ♾️ Endless radio` (`labelledForPlay`, at the
queue's hand-off); only the session's artist line shows it (*♾️ Endless radio · artist*), so the mini player, the
player, the notification and the lock screen say it while history, downloads and stats keep the real artist.
The first version wrote the mark into the item's author, which a stream's resolved author then replaced and
history then saved (found by the review); the station starts with the app, so a restart cannot leave a radio
labelled endless with nothing topping it up. Tests: `MusicRadioTest`, `EndlessLabelTest`, `GroupHeaderShufflePlayTest`.

## Revision 2026-10-15: radio from several songs

Dewi chose "radio from several selected songs" from the product review. YouTube Music offers no several-seed radio
that this app knows of, so the multi-select bar's "📻 Radio from these" (two or more items with a YouTube id) fetches
each song's radio, takes them in turns with no song twice (`interleaveRadios`: each seed leads, then each radio's
second song, …), and plays the blend as one radio group (`radio:mix:<first seed>`, "Radio · A, B + 2 more") that tops
itself up from the first seed's continuation. A seed whose radio fails is logged and left out. `RadioMixTest`.

### Amendment (2026-10-22): reshuffled repeats, and shuffling several things together

Dewi: *"shuffle and repeat current playlist or current group of playlists … a bit more options"*. Repeat gains two modes
beside Queue and This group: **Queue, reshuffled each round** (when the queue runs out, the order of its groups and the
items in each are shuffled, groups kept whole, then it plays from the top) and **This group, reshuffled each round**
(the group's run is reshuffled before it starts again). Neither round starts on the item that just ended.
`RepeatMode.repeatsQueue` / `repeatsGroup` / `reshuffles` keep every rule in one place (the advancer, gapless arming);
`reshufflingRun` / `reshufflingEverything`, `ReshuffleRoundTest` (seen red against no-op stubs).

Two ways to mix several sources: the queue's selection bar has **🔀 Shuffle together** (ticked groups or rows become
one shuffled group, "🔀 ArtistA + ArtistB"), and the Subscriptions list's selection bar has **🔀 Shuffle all of these**
(every page of every ticked channel or show, one `ShuffleAll` target, `shuffleTargetOf`). With This group, reshuffled,
a mixed group becomes "a group of playlists on shuffle and repeat".

Review corrections (2026-10-22): "Queue, reshuffled each round" reshuffles only when nothing in kind is left to play
(an advance can also fail because items were refused offline, and that must not scramble the order), and a round's first
playable item in kind is never the one that just ended, even behind an item of the other kind (`ReshuffleRoundTest`,
`SkipFinishedTest`, seen red).

### Amendment (2026-11-06): starting a run switches Repeat one off, and says so

Report 20261106T084701 (Pixel 4a): an album shuffle played its first track four times, because "🔂 This one" was still
on from before. Repeat one is right for the song you are on and wrong the moment you ask for a whole album, channel,
playlist or group. So `PlaybackQueue.playAll` (the one entry every run goes through: album, artist and channel
shuffles, `ShuffleAll`, pins, playlists, search torrents, radio) switches "This one" to Off when it starts a run **of a
group**, in a run **you** asked for (`byYou`; the Shorts reel, which re-binds itself, joined it on 2026-11-06 through its own flag, below), through
`RepeatOneRule` (`queue/RepeatOneRule.kt`), and the queue emits a `QueueNotice.RepeatOneOff` that
`QueueNoticeToasts` shows as "🔁 Repeat one is off for “<group>”, so it can play on". Repeat queue and repeat group
stay as they were. Under the kid lock the rule leaves the chosen mode alone, because the lock sets repeat itself
(`KidRules.repeat`) and saying "off" there would be false. A single tapped item (`playNow`) and a run with no group
(history replay) are not runs and keep Repeat one. The Shorts reel is a run too (2026-11-06, Dewi): it passes its own
`endsRepeatOne` flag while staying "not by you" for the listen offers, once per opening. Every decision is logged under `[queue]`.

## Amended 2026-12-11 (a radio batch keeps at most three songs of any one artist)

Dewi, 9 December 2026, on report `20261209T182953-9ae4114a`: a radio or mix is "very predictable, it's just playing songs of
it a million times". YouTube Music's radio endpoint takes no temperature, so the only control Totum has is what it keeps of
each batch it is handed. Measured on the 9 December state dump, one credited artist filled 21% to 60% of a radio block (a
guitar radio was 60% one composer). Dewi approved option (a) of
[the todo](../todos/radio-variety-and-discover-nothing.md) on 11 December 2026 ("Yeah, they sound good. Crack on."):

- **The cap.** `capPerArtist` (`music/RadioMix.kt`, beside `interleaveRadios`) keeps the first `MAX_SONGS_PER_ARTIST` = 3
  songs of each credited artist in a fetched batch, in the order they came, and reports who was cut and how many. One call
  site, `MusicRadio.wanted`, serves all three paths: start, mix and every top-up. Discover has its own walk and is not
  touched.
- **Same artist** means the credited `artist` text, trimmed and lower-cased. A song with no credited artist is never capped.
  Only the first credited artist is used (`MusicSong.artist`), so a feature credit does not count towards the other
  artist's three. Claude's call.
- **The seed's own artist is exempt**, so a Pepe Romero radio can stay mostly Pepe Romero. `seedArtists` takes the artist of
  the song whose id is the seed if the batch holds it, and otherwise the artist of the batch's first song (an artist, album
  or playlist radio has no seed song; its first song is the best available guess). A mix exempts each seed's artist. Claude's
  call; the todo left "the seed artist exempt" to be settled and Dewi chose it.
- **The exemption travels with the station.** `Station.seedArtists` is saved as an extra last line of the radio file, so a
  top-up after a restart still exempts them. A file saved before this change has no such line: restore falls back to the
  artist of the group's first queued song.
- **Cut songs count as offered.** The station already marks the whole fetched batch offered, so a cut song does not come
  back in a later top-up. The cap runs after the not-for-me filter, so a suppressed song does not use up one of the three.
- **Per batch, not per station**, as in the todo: a station's earlier songs are not counted (a station-wide cap needs the
  artist counts saved too; option (c), not done). Two top-ups can therefore each add three of one artist.
- **Logs.** Every batch writes `dewidebug radio <start|mix|top-up>: capped N song(s) from <artist> [batch before=B after=A
  cap=3 exempt=...]` for each artist cut, or `no artist over the cap of 3` with the same inputs, so a report says whether the
  cap acted and what it was judged from.
- **Not proven in the wild.** Batch sizes were not measured, so how much variety three buys depends on them; the next report
  with a `capped` line will show it. Discover "couldn't find anything" stays uninvestigated: there is no evidence in the
  report (see the todo).

Tested by `RadioMixTest` (the helper) and `MusicRadioTest` (start, top-up and mix), see `docs/tests/_index.md`.

## Amended 2026-11-27 (only the live station is called endless)

- `MusicRadio` has one live station and its top-ups pause whenever something else plays, yet every radio block was
  labelled "♾️ Endless radio" (report 20261124T202834: a leftover Christmas block, played by queue order after Discover
  ended). The label ("♾️ Endless radio: more songs arrive as you listen" on the group header, "♾️ Endless radio · artist"
  on the player and notification) now shows only for the live station (`MusicRadio.liveGroupId`,
  `labelledForPlay(snapshot, liveRadioGroup)`); any other radio block reads "📻 Radio · not topping up" (a Discover
  block "🔭 Discover · not topping up"). The diagnostics state block carries
  `radio.live = <group> topping up=… ahead=N`.
- What happens to an old radio block's remainder (it still plays by queue order) is unchanged: Dewi's decision, noted in
  [the todo](../todos/batch-c-playback-and-queue-fixes.md).

## Amended 2026-12-24 (a radio has a variety dial)

[ADR 256](0256-a-radio-has-a-variety-dial-and-moods-and-rests-what-was-just-heard.md) adds a dial (🏠 Familiar, 🎚️ Balanced, 🎲 Adventurous) and moods. What this ADR says about a batch, the order
YouTube gave it in, three songs per artist and the seed's artist without a limit, is now the **Familiar** stop. The default,
Balanced, keeps two per artist and five of the seed's own. "YouTube Music's radio endpoint takes no temperature" is still true of
the request, but not the whole story: its reply carries filter chips that are stations of their own. `RadioMix.kt` moved to
`:core:data` (`data/radio/`), and `MusicRadio.wanted` became `RadioBatches.pick`.
