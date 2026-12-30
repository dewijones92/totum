---
title: 📡 The Pi plays to any TV, speaker or browser; the phone is a remote
kind: feature
area: casting/pi
status: built 2026-11-07, Batch A (tests written 2026-11-07; volume rule and the YouTube relay fixed after the first run on the LG; the relay not yet seen on a real TV)
updated: 2026-12-30
---

# 📡 The Pi plays to any TV, speaker or browser

The Pi holds one queue per target and plays it; the phone shows and controls those queues. Decisions:
[ADR 152](../adr/0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) (targets, queues, send-to,
colours, who reports to YouTube) and [ADR 153](../adr/0153-the-pi-runs-the-phones-sound-processing.md) (the phone's own
sound processing on the Pi). Brief: [pi-plays-everywhere.md](../todos/pi-plays-everywhere.md).

## One player for every destination (ADR 229, 2026-12-08)

Dewi: *"exactly the same as playing on the phone... just a different colour, like blue"*. This replaces ADR 180's device bar and remote
card. The layout the rest of this page described is gone; the facts below are what is there now.

- **The phone's player is the device's player.** While the device picked in Play on… has something to show (`dockPlayerFor`), the mini
  player on every tab (including Queue) and the full player a tap opens are the phone's own composables, fed the device's deck as a
  `PlaybackState` (`TargetState.toPlaybackState`) and driven through `PlayerActions` (`TargetPlayerActions` over `TargetDeck`, the phone's
  being `PhonePlayerActions`). Layout, sizes, order, chips, seek bar, time labels, `SeekSteps` (back 10, forward 30), Up next and the mini
  player are identical.
- **Only these differ.** The device's colour tints the accent, controls and a background wash (and frames the mini player); a
  "▶️ Playing on LG TV · 🟢 Linked" line in the strip and a "📺 LG TV" badge on the mini player and over a picture; a control the device cannot do stays in its
  place, disabled, with the reason (speed, skip silences under a picture, auto-play next, fast start, Explore, and the phone-only Related
  and Comments tabs); and the target-only actions (captions, volume, Switch off, Colour, "🔌 Stop and switch off when the timer ends", the
  power, keep-awake and trouble lines) sit in one strip in the slot the phone's cast strip uses. The phone's "📶 Ns buffered ahead" line
  under the seek bar is not drawn for a device (2026-12-09): a device's state has no buffer figure, so it always read "0s".
- **The Queue tab** keeps its "Queue" title with Jump to what's playing as its only tool while a device is selected (2026-12-09, ADR
  229; sort, filter, shuffle, collapse, clear and send-to are left out because the device's list cannot do them). It shows a slim
  status (heading with the link state, Stop, Switch off, Colour, status lines) and the Up next list
  ("📋 Up next on LG TV · 54"); it has no transport, seek bar or Controls row of its own. The number is what is still to come after the
  current item, the same count as the player's "N items queued after this" (`TargetState.stillToCome()`, 2026-12-09), not every entry.
- **Volume** shows an icon, the slider, the percentage and an owner word only where the owner is known (`Speaker`, `Totum`); an unknown
  owner shows the percentage alone, with the reason behind the info tap.
- **How to reach it:** pick a device in the Queue tab's chips; the mini player is then the device's on every tab; tap it for the full player.
- **Chips carry a connection dot** (linked, ready, waking, reconnecting, asleep, problem), hint at more chips off the edge, wear a glyph
  per kind (📱 🔈 📺 📽️ 🖥️), and a long-press opens the colour choices (48 dp swatches).

## The lock screen and the notification shade (ADR 188, 2026-11-20)

- **A second media session beside the phone's.** While the dock bar is the device's (`barDecision`: chosen, listed, something current),
  `PlaybackService` also holds a `totum-remote-target` session fronted by `RemoteTargetPlayer`, with its own notification (id 1002). The
  phone's session, notification (1001), Exsurge's Live Update and the foreground rules are not touched, and the app's own controller never
  sees it. It goes when the phone is chosen or the device has nothing left.
- **One card at a time.** The phone's own card shows when no device is shown, or when only the phone is playing; otherwise the device's
  does (a tie goes to the chosen device), and the other's notification is withdrawn, so the shade never holds two sets of controls
  (`NotificationCards`, `ShownCard`, `PlaybackService.onUpdateNotificationAsync`). Each move is logged with its
  reason, and a card that stays up though the other was chosen is a warning.
- **It shows** the title and art (through the spoiler shield), `📺 LG TV · ▶️ Playing · author` as the artist line, the device's name as the
  notification's sub-text and its colour as the notification colour, and the position moving between reads.
- **It controls** play and pause, back 10, forward 30 and next, as the same `TargetAction`s the dock bar sends. No back or forward on a live
  item.
- **It reads the Pi with the screen off** every 10 s while the device plays and every 30 s while it is paused, never when the screen's own
  read is fresh (`RemoteSessionBridge`, `TargetsRepository.refreshIfOlderThan`).
- Tapping the card opens the app, not yet the device's remote page.

## One set of controls, boost under a picture, what each device is doing, and a measured link (ADRs 180 and 191, amended 2026-11-27)

- **No bar over the page (superseded by ADR 229).** This was `dockBarFor`; the one player now draws on every tab, the Queue tab included.
- **The player's tiles are the phone's, in the device's colour.** Repeat, Sleep, Skip silences, Boost, Captions (when the receiver lists
  tracks) and Colour. Not offered, and why: playback speed (no speed stage in the Pi's sound chain or the Chromecast's stream, now a
  disabled tile with the reason), Listen/Watch (the device's kind decides), Explore and history (phone queue features).
- **Boost under a picture.** A TV showing a picture is offered Boost (the Pi re-encodes the audio for it anyway) but not Skip silences.
- **Chips say the state, the Play on menu says what each device plays.** A device's chip (the Queue's row and the Play on row's chip) reads
  `▶️ Playing`, `⏸️ Paused`, `⏳ Starting` or `⚪ Idle` under its name, so every chip is one height and the Queue's chip row has no blank under a
  shorter chip (2026-11-28, Dewi's option A; it was `▶️ <title>` on a second line that wrapped to 82 dp). The title is on the dock bar, the
  remote card and the Play on menu items (`▶️ Tin Stork`, `⏸️ Tin Stork`, `⏳ Tin Stork`, `⚪ Idle`, a second line that wraps), ADR 180.
- **A soundbar has a seek bar** with Skip silences or Boost on: the Pi reports the source's length (ffprobe).
- **A wake that failed no longer outlives the start that played.** The static ARP entry is a unit (`server/systemd/totum-tv-arp.service`).
- **A speaker's Bluetooth link is logged** (RSSI, link quality, underruns, reconnects, drops) once per 30 s while it plays, from a host
  collector (`server/systemd/totum-bt-link.service`).

## What it does

- **Queue tab, chips on top.** 📱 This phone, then a chip for each target that has a queue (coloured, with its kind's
  emoji: 🔈 speaker, 📺 TV or Chromecast, 🖥️ browser), and ➕ Play on… for targets with nothing queued (a sleeping one is woken when picked, and 🖥️ Add a browser… is in it). The chips show
  once the home server lists at least one target.
- **A target's queue is the same list.** The same `MediaItemRow`, group headings, jump (tap), remove (menu) as the
  phone's own queue; above it a slim status line with Stop (the controls are the one player's, ADR 229). Each row says "➕ Added by …" when the phone that added it is known.
  **The ⌖ jump to what's playing is there too** (2026-12-02, ADR 180): the phone's own button and helper, in a slim row above the
  list that slides away on scrolling down. It scrolls only and sends the target nothing; it is absent when the queue is empty or
  the cursor is off it.
- **Where taps go.** While a remote chip is selected, Play, Add to queue, Play next, Shuffle all and the rest queue on
  that target, not on the phone. 📱 This phone puts everything back, and so does leaving the Queue tab. Kid TV, kid-locked
  shortcuts and the Shorts reel always play on the phone. Every send shows in the progress strip
  ("📡 Sending to …", then "✅ Sent 12 items to …"); if the Pi refuses, cannot be reached or cannot start, the phone
  plays the items itself and the strip says why.
- **📡 Send to… in the Queue header** moves what plays: the playing item and the rest of its group, at the second it was
  at, inserted after what plays on the target (the target's other items stay). The phone pauses and drops them once the
  target says it is playing; if the target does not start, the phone keeps its queue and the strip says why.
- **Speakers are targets.** Any paired Bluetooth device with an Audio Sink is listed, linked only while it plays
  (ADR 116, unchanged), each with its own queue at the same time as the others.
- **DLNA renderers and AirPlay receivers** are the same target with another control ([ADR 174](../adr/0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md)): `TOTUM_DLNA_TARGETS=Kodi=http://192.168.0.211:1285/` and `TOTUM_AIRPLAY_TARGETS=LG TV=192.168.0.219` (pair once: `totum airplay-pair "LG TV"`); they are given the same processed sound as an HLS playlist (`hls.m3u8`), and appear as TVs. A name in two lists is one device that uses the first protocol that answers.
  **Since [ADR 175](../adr/0175-dlna-airplay-and-kodi-carry-the-picture-over-the-one-stream-servers-hls.md) a video has its picture too**: `hls.m3u8` is then a master playlist of the picture (the original, cut by range or remuxed, H.264 or HEVC in MP4, never VP9, WebM or AV1) and the processed sound, from the very same session as the Chromecast's DASH manifest; a device whose DLNA sink lists no video, or that cannot decode the codec, plays the sound and the strip says why.
- **Kodi** (the Fire Stick) is driven by its own JSON-RPC API (`TOTUM_KODI_TARGETS=Kodi=192.168.0.211:8080`, sign-in read from the 600 file named by `TOTUM_KODI_CREDENTIALS`: `user=` and `password=` lines, kept under the Pi's data folder, never in a link, a log or the environment itself): `Player.Open` of the brain's HLS, `Player.PlayPause`, `Player.Seek`, `Player.Stop`, `Player.GetProperties` for time and speed, and `Application.SetVolume` for the volume slider only. The same name in `TOTUM_DLNA_TARGETS` is the same device; Kodi's JSON-RPC is tried before its DLNA renderer.
- **TVs and Chromecasts** listed in `TOTUM_CAST_TARGETS` (name=address, optionally `@mac`, `;`-separated) are driven through `pychromecast`.
  **A TV loads what the phone would load** ([ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)):
  `…/c/<token>/manifest.mpd` (`application/dash+xml`, stream type buffered) served by the same `CastStreamServer` as the
  phone's. A YouTube video is the phone's inputs (the chosen video stream, its own audio, the ladder), so the TV gets the
  best picture it can show, relayed untouched, and the sound as processed AAC segments (the Pi's ffmpeg and `PcmChain`);
  a home copy, a Jellyfin film, a podcast and a file on the Pi are cast as the file or address they are; a TV that cannot
  show the video gets sound only and the target says why. That goes for the whole item: a trouble is shown before it, and
  it stands again when the trouble is over (`PiCastTv`). A live stream gets `live.mpd` with its segments relayed by the
  Pi. Seeking works on a processed item, and with silences cut (sound only) the position is the source's. A stream the
  core declines (a single muxed YouTube stream, a third party's manifest) is given as it is, through `/y/<token>` (2 MB
  ranges, because YouTube stops a plain fetch after about a megabyte); the same relay feeds mpv and ffmpeg over loopback.
- **YouTube progress** is reported from the Pi for items queued from the phone that signed the Pi in only (the Pi records
  which phone handed the sign-in over), on pause, skip, an item ending and every 30 s; items from another phone are not.
  A second phone's sign-in hand-over is refused until the first phone signs the Pi out.
- **Volume is the device's own.** A play never changes a TV's or a speaker's volume; only the phone's volume slider does.
  The slider shows the level the device reports (a Chromecast says it on connect and when it changes), or "🔈 Volume not
  known" when it has not said. A volume saved by an older version is ignored.
- **A speaker's volume is the speaker's own** ([ADR 165](../adr/0165-a-speaker-is-kept-awake-and-has-one-volume-its-own.md)). The slider writes the Bluetooth transport's
  absolute `Volume` (`busctl`, 0 to 127) and shows what the speaker reports, including a change made on its own buttons;
  mpv stays at 100%. With no transport or no `Volume` property it falls back to mpv's volume and the line says "🔉 …
  Totum's, the speaker's own is not available". Reading never writes.
- **A speaker can be kept awake.** `TOTUM_SPEAKERS_KEEP_AWAKE=Soundmic` (or `Soundmic@07:00-22:30`; names or ids) keeps
  that speaker linked when a queue ends, reconnects it if it drops (2, 4, 8, 10 minutes apart) and sends two seconds of
  inaudible sound to its sink about once a minute while nothing plays (`TOTUM_SPEAKERS_KEEP_AWAKE_SIGNAL=silence|noise`).
  The remote panel says "🟢 Kept awake", "⏳ … reconnecting…" or "💤 … outside its hours". Unnamed speakers, the soundbar
  included, are untouched. Built and unit-tested 2026-11-13; **not yet seen on the real Soundmic**.
- **A speaker's sink is checked before it plays and while it plays** ([ADR 214](../adr/0214-a-speaker-play-checks-its-sink-first-and-a-sink-that-goes-is-a-lost-speaker.md),
  2026-12-04, built and unit-tested, **not yet seen on the real LG bar**). A PLAY, skip or jump on a speaker the deck holds
  first asks whether the pulse sink (`bluez_sink.<MAC>.a2dp_sink`) is still there; if the bar slept and dropped it, the deck
  relinks, waits for the sink and starts mpv at the saved place instead of unpausing a player that writes into nothing. A
  playing speaker whose sink is missing on two looks in a row (5 s apart) is shown as lost, never as playing, with the same
  state and words as a speaker that never linked: "📶 Couldn't reach … it's off or out of range" (Dewi chose one sentence
  for both, 2026-12-04; a TV, Chromecast and browser keep theirs). If mpv cannot open the audio output within 15 s of a
  start, the deck relinks and starts the item once more. **Only a sink `pactl` lists as missing counts as gone**: a `pactl`
  that times out or fails is `Unknown`, logged with its reason and never tears down a playing speaker (it was one failed call
  = a relink before), and the watcher's probe runs outside the deck's lock so a hung `pactl` cannot block the target.
  Logs: `[targets] dewidebug … is GONE (no sink)`, `… could not tell whether the link it holds is still there: <why>`,
  `… the link's sink is not there [missing looks …]`, `… could not open its audio output … starting it once more`; mpv's end
  line carries `audioOutputFailed=`.
- **A sleep timer on a target** ([ADR 166](../adr/0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md)).
  On a selected target's page, beside Repeat, the same sleep tile as the player's: after this item, the end of the group,
  or 5 to 60 minutes; tapping it while armed cancels. The timer runs on the Pi (it survives the phone going to sleep): it
  ramps the target's volume down over the fade length (Bedtime page, default 20 s, steady in how loud it sounds, never
  above the level it began at), pauses (or stops, when the last item ends), then puts the volume back after a second.
  A volume you set during the fade is followed down, never up. A target whose volume is not known is not faded and
  still stops. Not saved with the queue: a Pi restart forgets it. "After this item" still stops the deck when that item failed
  (nothing plays after it, as promised), and the failed item stays the place so Play tries it again instead of skipping it
  unheard (2026-12-09, ADR 225 section 11; Claude's call, for Dewi to overturn). Two sound changes a moment apart still reload
  twice (ADR 225 section 12; [todo](../todos/coalesce-quick-sound-changes.md)).
- **TV sound switches** are greyed, with a note, while the TV is showing a picture.
- **A TV that is off is listed and wakes on a play.** `TOTUM_CAST_TARGETS` accepts `name=address@aa:bb:cc:dd:ee:ff`; such a
  TV shows 💤 on its chip and "💤 Off · tap to wake" in its header while it is off. Playing to it (or tapping that) sends
  Wake-on-LAN, shows "⏰ Waking LG TV…" on the progress strip, waits up to 25 s for it to answer, then plays; if it never
  does the strip says "❌ LG TV didn't wake: check 'Turn on via Wi-Fi' in its settings". Untested from the container (see
  ADR 152). A tap on wake that the TV answered (power ON) says it is awake even though no play link is open until something
  is queued, and logs `woken: the power layer answered`; only a wake that got no answer, or a speaker or Jellyfin link that is
  not there, keeps a problem (ADR 177, amended 2026-12-08).
- **Live on a speaker** plays YouTube's HLS manifest for the video (via yt-dlp on the Pi), from the live edge; TVs get
  the DASH manifest as before ([ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)).
- **A slow start is watched, not guessed at** ([ADR 158](../adr/0158-targets-end-of-batch-fixes.md)). A queue request is
  accepted at once; a speaker that takes 15 s to link, a TV that is waking or a slow lookup show as "⏳ Starting on …" on
  the strip (the state says `starting`) and the phone watches until the Pi has played it or said why not. Only then, if it
  did not, does the phone play the items itself, taking them off the Pi by id. A target that cannot be reached is not asked
  for a stream first, and its problem is shown in the phone's own words ("📶 Couldn't reach … it's off or out of range" for a speaker, "… it isn't connected (off or out
  of range)" for a TV, "🔌 Switch … on, then try again", "🔑 Sign in to the home server again", "⏳ YouTube is refusing the Pi for
  now; try again around 14:30").
- **A TV switched off mid-item stops the deck and keeps its place.** The deck shows it asleep with "📺 LG TV was switched
  off"; Play wakes it and resumes at the saved second (a live item at the edge). STOP then Play, and a Pi restart then Play,
  also resume. A playing item whose position has not moved for 20 s is a "stopped moving" problem.
- **The remote panel seeks.** A slider (sent on release) with 10 s back and 30 s forward; tapping the playing row does not
  restart it.
- **A reason stays visible.** When an item fails and the queue moves on, the target's problem stays on screen until the
  next item ends or you act ([ADR 155](../adr/0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md)).
- **A source the Pi cannot reach is a failed item, not a quiet "playing" (11 Dec 2026, wave F pack F1, [ADR 237](../adr/0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md)).**
  Found on 2 Dec by the first Pi format-matrix run ([the todo](../todos/pi-target-silent-when-source-unreachable.md)): a source
  behind a closed port made the target say `playing = true`, no `problem`, position 0, forever. Now a failure to CONNECT (refused,
  no route, unknown host, a connect timeout of 20 s, the one `Upstream` already uses) while the picture and the sound come from
  that address, or an ffmpeg that cannot open its input and made no frame, is `SourceUnreachable`: the TV is told once
  (`CastFailures.unreachable`, no threshold of three), the target's notice reads "❌ LG TV could not play it: its source
  (host:port) could not be reached: the connection was refused", `ChromecastPlayer` stops the TV and ends the item as failed, and
  the deck's `ended(failed)` sets "❌ Couldn't play <title>: <that reason>" and moves on, never repeating it. The reason names
  `host:port` only (an API key in the address is never in the line). A source that ANSWERS is never called unreachable, however
  slow or unhelpful (a read timeout, a 404, a non-206); a picture host that cannot be reached while the sound comes from elsewhere
  keeps playing the sound. Not covered: an audio-only item whose host never answers is still found by the 45 s wait for the first
  segment as an ordinary failure. The brake on a target working down a long queue from a dead host at 20 s an item was built
  on 12 Dec 2026 (ADR 239, "A target whose source keeps failing stops" below).
- **STOP clears the TV.** If Totum opened the receiver app (the TV was idle or on its backdrop), STOP, or a queue that
  runs out, quits it, so the TV is not left on a blank "Default Media Receiver" screen; if another app was running first
  (YouTube, say) the TV is left alone.
- **A live stream has no length.** The strip shows "🔴 LIVE" instead of the bar and the clock (the TV's own "length" of
  a live stream is YouTube's 12-hour window, and `GET /targets` now sends none, with `live: true`).

- **▶️ Play on… is one remembered choice, offered everywhere** ([ADR 169](../adr/0169-play-on-is-a-choice-that-remembers-the-last-device.md)).
  The last used device is where every play, add, play next and shuffle all goes, from any tab, until another is picked; it
  is kept across restarts and no longer ends with the Queue tab. At home (the home server answered, and an unmetered
  connection) every device the Pi lists is offered, switched off ones with 💤; away from home only this phone is. A slim
  "▶️ Play on [device ▾]" row under every tab's header but the Queue's (which has the chips, the same choice: one picker per
  screen) shows and changes it, every item menu has "📡 Play on…" to play
  that item on a pick, and picking a switched-off device wakes it at once (a play to a sleeping one wakes it as before). Since 30 Dec 2026 a phone that is not
  surely at home asks first, see "Asking before a wake" below.
  The device's colour is on the item wherever it is playing (a "📺 LG TV" badge on rows, the queue, the mini player and the
  full player). Peek stays on the phone; the phone's own notification is not recoloured (a device has its own, [ADR 188](../adr/0188-the-selected-device-is-a-second-media-session-for-the-lock-screen-and-notification.md)).

## Files

| Piece | Where |
|---|---|
| Model, colours, send plan, reporting rule | `core/data/…/data/targets/` (`Targets.kt`, `TargetRules.kt`), `data/home/TargetsClient.kt` |
| PCM chain (cut, then boost) | `core/sound/…/PcmChain.kt` |
| Pi decks, routes, reporting | `cli/…/serve/targets/` (`TargetDeck`, `TargetDecks`, `TargetRoutes`, `DeckStore`, `YouTubeProgress`) |
| Pi sound pipelines | `cli/…/serve/sound/ProcessedSound.kt` |
| What a speaker's source promised and sent | `cli/…/serve/relay/` (`RelayedSound`, `HealingRead`, `OrdinarySounds`), offered by `StreamRelay` |
| Speakers | `cli/…/serve/speakers/` (`Bluez.kt`, `MpvPlayer.kt` — now a `TargetPlayer`, `SpeakerSource`) |
| TVs | `cli/…/serve/cast/` (`ChromecastPlayer`, `PiStreams` (owns the `CastStreamServer`), `PiCastTvs`, `FfmpegAudioEngine`, `CastControl`, `CastWire`, `StreamRelay`), `server/totum-cli/chromecast_helper.py`; the brain in `core/cast` (`CastStreamServer`, `ProcessedAudio`, `AudioEngine`, `LiveRelay`, `DashManifest`, `CastRungs`, `ChunkedUpstream`, `LocalRanges`), `HomeDownloads.castOf` for a YouTube ladder |
| Phone | `app/…/targets/` (`TargetsRepository`, `TargetWords`, `SendToTarget`, `TargetColourStore`, `RequesterIdentity`), `ui/queue/` (`QueuePage`, `DeviceQueueSurface`, `TargetChips`, `QueueHeader`: "📡 Send to…" is in the queue's ⋮ More), `queue/QueueDestination.kt` |

- **Repeat, files and problems (2026-11-07, [ADR 155](../adr/0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md)).** A
  target repeats off / this one / the queue (set by a queue request or a `REPEAT` control, saved, shown in `GET /targets`);
  an item can be a sound file on the Pi (`file:///sounds/<name>`, nothing outside that folder); a passed-over item or a
  failed player shows as the target's `problem`; `127.0.0.1:8772` on the Pi serves only `/targets*` and `/health`, for Home Assistant ([ADR 158](../adr/0158-targets-end-of-batch-fixes.md)).

- **End-of-batch fixes (2026-11-13, [ADR 158](../adr/0158-targets-end-of-batch-fixes.md)).** Accept-then-start, reach before
  resolve, resume from the saved place, a lost connection, a stall, edits and removals by item id, a structured problem
  (`TargetState.trouble`), the YouTube back-off wording, the seek slider, audio extensions only in `/sounds`, one kit per
  target, the cut-end race, the hand-back remembered across a restart (`handback-<id>.json`),
  `TOTUM_SPEAKERS_SWITCHED_ON_BY_HAND` for speakers that must be switched on by hand.

- **A failure in a player callback cannot stop the server, and a saved queue that cannot be read is kept (2026-12-04,
  [ADR 213](../adr/0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)).**
  `TargetDecks` runs `onEnded`, `onLost`, the look-ahead and the decks' sleep and early-lookup work in a guarded child scope
  of the server's (its own `SupervisorJob`, a handler that logs `dewidebug … threw and was caught`), so one throw no longer
  cancels downloads, targets and file serving. `TargetDeck.startGuarded` is the one catch-and-warn start: the pending-start
  path and the item-ended path both use it, a throw becomes the target's "couldn't play" problem, and a cancellation is
  rethrown. A sound change restarts from `positionNow()`, the place `state()` reports, instead of from 0 when the player
  cannot say where it is. **While an item loads the place is the asked-for one (amended 2026-12-04):** a receiver that has
  just been sent a load answers 0 until it runs, so a second Boost tap during a TV load restarted the film from 0. `LoadingPlace`
  holds the place the load was asked to start from; `positionNow()`, the 5 s saved place, progress reports to YouTube, the
  sleep timer and a picture step-down all read the player through it, for every kind of target. It lets go when the receiver
  reports within 5 s before that place or later (never on a 0 for a later place), when a playing deck has waited 2 minutes, or
  when playback stops; a paused deck keeps it and a seek during the load replaces it. Look for `dewidebug <id>: loading
  from`, `position while loading: using the asked-for` and `no longer loading from` in a report. **A restart keeps the place
  (ADR 213, second amendment, 2026-12-04):** a receiver that is idle or asleep answers 0, so `playerPlace()` ignores a 0 while
  the deck holds a later place (`the receiver reads 0ms but the held place is ...` in a report, counted: the first and every
  60th), the watch tick refreshes the place every 5 s, and `TargetDecks.saveOnShutdown()` saves every deck when the JVM gets
  SIGTERM (`saving for shutdown`, then `saving N deck(s) before the process ends`). A seek the deck is asked for is logged
  (`seek to <ms>ms asked`). A power cut still loses up to 5 s. `DeckStore.restore` copies a queue file it cannot read to
  `target-<id>.json.unreadable-<UTC time>` before the next save replaces it. The deck's lock is not held across
  stream lookups since 2026-12-08 ([ADR 225](../adr/0225-wave-e-robustness-the-newest-reply-wins-state-files-are-replaced-whole-and-a-start-cannot-take-a-deck-down.md)
  section 3): Pause, Stop and Jump are answered while a look-up runs, and a look-up that returns after one is dropped
  (`the look-up of <id> came back after Nms but was superseded meanwhile` in a report). While a look-up runs the item being
  started is the deck's place (ADR 225 section 13, 11 Dec 2026): a Play next or an Add to the end that arrives then lands after
  it, not after the item still playing, and cannot take over an idle deck's first start (`<mode> arrived while <id> (#n) is being
  looked up, so that item is the place` in a report). Also from
  [ADR 225](../adr/0225-wave-e-robustness-the-newest-reply-wins-state-files-are-replaced-whole-and-a-start-cannot-take-a-deck-down.md)
  sections 7 to 9: a paused current item that is removed is unloaded from the device and Play starts the item that followed
  it (the place is saved as `anchor`, a queue that ran out as `ranOut`, both only when set); a sound change while paused is
  applied by the next Play at the saved place (`play restarts item N ... (the sound changed while it was paused)`); an end
  that arrives while a start waits is ignored (`an end ... arrived while the start of <id> is waiting`).

- **A seek during a TV load lands once the receiver can take it, and a refused seek is not shown as the place (2026-12-17,
  [ADR 247](../adr/0247-a-seek-sent-before-a-receiver-can-take-it-is-held-until-it-can-and-a-refused-seek-is-not-kept-as-the-place.md)).**
  A Chromecast has no media session until it has taken the load, and pychromecast drops a seek sent before then
  (`SEEK command requested but no session is active.`); the deck kept showing that place while the TV played from 0
  (report 20261213T161809). The helper now holds such a seek and sends it once a status shows a new session for the URL it
  loaded, never the stale session id a reload of the same address leaves in pychromecast's status (`seek to <ms>ms held`, `held seek to <ms>ms applied`, `... replaces the held seek`, `... cleared: <why>` as
  notes); a new load or a stop clears it. A seek the receiver still refuses comes back as `seekRefused`, and the deck lets
  go of the loading place and follows the receiver (`the receiver did not take the seek to <ms>ms (...); the place follows
  what the receiver reports again [heldPlace=... receiverSays=... wasLoading=...]`). AirPlay holds a seek it cannot send yet
  (no playback connection, or no video v2 item uuid) until the receiver plays; DLNA, Kodi and a Jellyfin client hold one
  until the renderer has played since the load, and it replaces the load's start place.

- **A seek on a soundbar lands, and a TV's natural end counts even when the deck thought it paused (2026-12-08,
  [ADR 217](../adr/0217-a-seek-on-a-processed-speaker-restarts-it-from-the-new-place-and-a-tvs-natural-end-counts-when-the-deck-thought-it-paused.md)).**
  With Skip silences or Boost on, mpv reads the processed sound from a pipe it cannot seek in, so `MpvPlayer.seek` restarts the
  play from the new place through the same `launch` path a sound change uses (paused stays paused, the reported place follows
  the seek); an unprocessed play seeks in place and no longer double-counts `--start`. mpv's IPC reply is read (`MpvIpc`): a
  refusal is logged with its reason (`mpv did not take seek=...`, `seek to Nms is not something mpv can do in place (...)`).
  `PyCastControl.seek` logs `sent=`. `TargetDeck.endIsIgnored`: a deck that believed itself paused but still holds a loaded item
  counts a player's end as the item finishing only when it is not failed and the player's last place was nearly at the item's
  length (`isNearlyFinished`, the app's own threshold; the deck remembers the last non-zero place the player reported for this
  item on every read, because a receiver reads 0 once it is idle, and says once when a paused deck's player place climbs: `the
  device is playing on its own`); a phone PAUSE then a TV-remote resume that ran the film to its end is
  now marked played (finding 305). A paused player that dies, or ends mid-item, leaves the deck paused with the item held:
  nothing finished, nothing started, a failure says "couldn't play". An end with nothing loaded is still ignored. Look for
  `the player ended ... at its end while the deck believed it paused`, `... so it is not finished and nothing advances` and
  `an end with nothing loaded on the target, ignored as stale` in a report. Not seen on the real LG bar or a TV.

## Which device an item is on, and which it was played on (ADR 220, 2026-12-08)

An item wears the colour and words of the device it is on, on every row and in the item page's About card: `▶️ Playing on
LG TV`, `⏳ Starting on LG TV`, `⏸️ Paused at 41:10 on Soundbar` (a device's place, from the Pi's own state; not while it is
live or nearly finished), and, once it has been played, `📺 Played on LG TV` from the history (a phone play says `📱 Played
on This phone`). `TargetPlacement.itemsOnDevices` (`:core:data`) decides what is on which device, `DeviceMarkRules.marks`
(app) ranks playing, starting, paused, played, and `deviceStateWords` (through `DeviceMark.words()`) is the one place the words are made, the remote queue heading and the starting rows included. The phone
gets a Pi target's plays into History from the Pi's own play log (ADR 224): `PlayJournalKeeper` in `TargetDecks` applies
`TargetPlayLog.seen` to a 2-second look at the held decks and to every `/targets/queue` and `/targets/control` answer, keeps
500 plays or 30 days in `home/.totum/targets/plays.jsonl`, and serves `GET /targets/plays?after=<seq>` (also on the 8772
loopback listener); `PiPlayCollector` in `TargetsRepository` reads it. An older Pi (404) keeps the ADR 220 behaviour, where
the phone records an item it reads playing (the first read after launch only learns what is already playing). See
[play-history.md](play-history.md).

**How far it came goes back to the phone too ([ADR 283](../adr/0283-a-place-reached-on-a-device-comes-back-to-the-phone.md)).** The Pi notes the place of a podcast, an audiobook or
a video it does not report to YouTube (`DevicePlacesKeeper`), and the phone that sent it collects the place with the plays. When only the
device moved, the phone goes on from there. When both moved, the newer place wins. The
other one stands on the item's page, "↩️ Other place", and a tap goes there. An item still in the phone's player is not moved until play
is pressed on it: then it goes on from the device's place when that is further.

The screen says where a place came from. Each start at a device's place shows "▶️ Carried on from 40:12, reached on 🔈 Soundbar" with a button back,
"↩️ 12:00 instead" (`StartsFromDevices`, `BackToThePhonesPlace`). The item's page has "📍 Your place", the paused player says what Play will do
(`PlayGoesOnLine`), and the row's device badge says "🔈 Reached 40:12 on Soundbar" (`DeviceMarkBadge`) until the phone plays on.

**Every half-heard item of a queue starts at the phone's place ([ADR 284](../adr/0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md)), not only the first.** The
request carries the places (`PlacesToSend`), the deck keeps them (`StartPlaces`). An item left at 14:00 on the device goes on there when it is
come back to, and one heard to its end starts over, also when that was on the phone and its sound had broken off here before. The item a send starts with starts at the phone's place, unless its sound broke off. A row says "▶️ Starts at 12:00", and what plays says "▶️ Carried on from 12:00, your place on
this phone" with "⏮️ From the start" beside it (`CarriedOnLine`). The playing row says the same words (`carriedOnWords`), because the page scrolls to that row when it is not on the first screen. Music, live items, loops and photos have no place.

## Browsers (ADR 170)

- **Open the Pi's address in any browser.** `http://<the Pi's LAN address>:8771` (the address is `TOTUM_CAST_BASE` without its
  scheme, and the phone shows it under **🖥️ Add a browser…** in the Play on… row and every item's "📡 Play on…" list, at home, with
  📋 Copy address). The page is the PC screen's receiver page, served by the Pi's own cast server: no key, nothing to
  install, nothing to type but the address, so a Fire Stick's Silk with its remote will do.
- **It is a device like any other** once it has said hello: `🖥️ Silk` (or Edge, Chrome, …) in the picker with a colour of its own, a
  queue of its own, row badges, remote-queue controls (play, pause, seek, skip silences, boost, volume, sleep timer). It drops out of the
  list a minute after the page is closed (its deck says "🖥️ Silk was closed" at once when the page says goodbye, or after 30 s of silence),
  and comes back with its queue when the same browser opens the page again. Two tabs of one browser are one target: the newest tab
  plays and the older says it was replaced. The browser's own volume is what a sleep timer fades from.
- **The Pi does the work, so the phone can be off.** The picture is relayed and the sound processed on the Pi
  ([ADR 156](../adr/0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md)); the page plays the manifest from its own
  origin. The page's seek bar seeks the Pi's queue.
- **A phone from before 2026-11-14 (v0.1.911 and earlier) is answered as it expects**: the Pi waits for the start rather than
  answering "starting" ([ADR 158](../adr/0158-targets-end-of-batch-fixes.md)).
  When the Pi stops answering the phone says "🏠 Home devices unreachable" in the picker row and the item menu instead of quietly
  falling back to itself ([ADR 169](../adr/0169-play-on-is-a-choice-that-remembers-the-last-device.md)).
- **Same network as the Pi, for now.** A friend's network cannot reach the Pi's LAN address; what the remote case would need (a public
  name in nginx, pairing so that only a browser the phone approved is a target, an uplink decision) is in the ADR. Not built.
- **A device switched on by hand says so**: "🔌 Off · switch it on by hand" in the picker, no wake sent when it is picked,
  `TOTUM_SPEAKERS_SWITCHED_ON_BY_HAND` on the Pi; and one colour per device on every surface (`TargetColours.of`).
- **A device's colour comes from its name (2026-12-11, wave E pack K1, [ADR 170](../adr/0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md)).**
  `TargetColours.forName(label)` hashes the lower-cased, space-collapsed name into a 14-swatch palette, so "LG TV" is the same colour on
  every phone and nothing about a colour is saved unless Dewi chose it (long-press a chip, or Colour in the device strip; "↩️ Use the
  colour <name>'s name gives it" clears the choice). The phone stays tangerine. Choices are in the Drive backup (`target-colours.v1`).
  Two names can still share a swatch (the birthday problem); a diagnostics line `colour clash: …` says when two listed devices do.
  Colours the phone saved before this change are not read.

## Power: how a device comes on and goes off (ADR 177)

- **A cast helper that dies is a lost connection.** Chromecast and AirPlay go through a helper program. When it ends by itself
  while something is loaded, the target stops and keeps its place, as after a lost connection, and the next Play starts a new
  helper. Before 25 Dec 2026 the target said "playing" for ever. The TV itself may play on: nobody is left to ask it to stop.
- **One seam.** A target's way to come on lives in one place on the Pi (`DevicePower`, `cli/.../serve/power/`): wake-on-LAN,
  an Android stick woken and an app started over adb, a display switched on and put on an input, or by hand. The picker's
  "💤 Off · picking it switches it on" and the deck's wake-then-play both ask it. A device that starts an app says "💤 Not
  running · picking it starts it"; what a wake is doing reads in the header ("🔌 Starting Kodi on the Fire Stick…").
- **LG webOS.** `TOTUM_WEBOS_TARGETS=LG TV=192.168.0.219`, paired once with `totum webos-pair "LG TV"` (the TV shows a
  PIN). A paired LG is on only while its panel says `Active` (port 3001 stays open in standby), can be put on an input and
  can be switched off. **⏻ Switch off** is on the remote panel and next to the selected chip when the Pi says it can. A TV that
  is already in standby is sent nothing, because a second `turnOff` might switch it on. Since 30 Dec 2026 it also stands in every list
  of devices, waits longer for the TV, tries twice, and then asks the TV through a stick shown on it (HDMI-CEC). When nothing says
  whether the TV is off, it says so. When a stick plays on that TV, it asks first.
- **Asking before a wake** ([ADR 359](../adr/0359-a-phone-that-is-not-at-home-asks-before-it-wakes-a-device.md), 30 Dec 2026). When the
  phone is not surely at home, everything that would bring a sleeping device on asks "😴 *TV* is asleep. Wake it up?" first: 💡 Wake it,
  📋 Only open its queue, or Cancel. With the kid lock on nothing wakes from away. After a wake, a row on every tab offers 🔌 Switch it off
  again for 10 minutes, also when another device is chosen by then and also while the TV is still coming on. Woken from away with nothing
  playing 10 minutes later, one silent notification has the same button, which counts for 5 minutes after the tap. What somebody set up to happen by itself, such as a treat, asks
  nothing.
- **Sleep timer.** A checkbox under the timer, off by default, switches the device off after the fade, the pause and the
  volume being put back. Since [ADR 246](../adr/0246-switch-off-when-the-timer-ends-is-kept-per-target-and-a-tick-changes-the-armed-timer.md)
  (17 Dec 2026, Dewi: it "doesn't persist when I restart app"): while a timer is armed the box shows what the Pi's timer will
  do, and ticking it changes that timer (its time left, items, fade and title are kept; an older Pi re-arms the same timer
  from what the phone sends); with no timer armed it is a choice saved on the phone per device, kept across a restart and in
  a backup, and sent with the next timer. Every tick is logged with what was sent. A tick during a timer shows at once
  and is held until the Pi reports it (the phone reads the Pi about every 2 s), for at most 6 s; then the box shows what
  the Pi reports and a report says `the Pi did not confirm the switch off within 6 s; showing what it reports`. During an
  after-items timer whose items this phone cannot name from its copy of the queue, a tick changes nothing and is not
  saved; the strip says `⚠️ The switch off wasn't changed: … The timer stands as it was` under the box, which shows the
  Pi's timer again.
- **Kodi on the Fire Stick.** `TOTUM_ADB_TARGETS=Kodi=192.168.0.211:5555|the Fire Stick`, `TOTUM_START_APPS=Kodi=org.xbmc.kodi/.Splash`
  and optionally `TOTUM_SHOWN_ON=Kodi=LG TV@HDMI_1`. A Kodi that does not answer has its stick woken (only if asleep) and Kodi
  started, again every 20 s for up to a minute; otherwise "❌ Kodi didn't start".
- **Seen on the real devices, 28 Nov 2026** ([ADR 177](../adr/0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md)):
  the webOS switch-off worked; wake-on-LAN did not wake the LG from deep standby, but the Fire Stick's sleep-then-wake did (it
  tells the TV over HDMI-CEC). So a paired TV is **on only while webOS says `Active`** (the cast port never makes it on; when webOS cannot be
  asked and the port answers, the state is held as it was, "unknown, maybe on", and asleep only once the port is silent too; every
  change logs what webOS and the port said), a TV with a stick shown on it (`TOTUM_SHOWN_ON`) is woken
  by wake-on-LAN first and then, after 5 s of silence, by cycling the stick's sleep and wake (45 s allowed), a Kodi on an awake
  stick whose TV is off gets the same cycle (never while webOS says Active or the cast port answers: "maybe on" sends nothing and
  leaves the wake to wake-on-LAN), and a volume with nowhere to go is refused in words
  (`⚠️ Couldn't set LG TV's volume to 2: …`) instead of logged as set. Kodi's refused sign-in reads
  `🔑 Kodi refused the sign-in: check its web server password`, not "isn't connected". Built the same day against the fakes, **not
  yet run on the real TV**; see [webos-and-kodi-power](../todos/webos-and-kodi-power.md).

## A deck has a revision, and a target whose source keeps failing stops (ADR 239, 12 Dec 2026, wave F pack F4)

- **Revision per deck.** The queue screen reads every target with `GET /targets` every 2 s while it is open, and the answer carried
  every deck's whole entry list (the largest deck at Dewi's scale is about 1,548 entries; a 1,548-entry read is about 978 KB of
  JSON, and the whole read is repeated every 2 s). `TargetDeck.state()` now carries a `revision` of its entries: a number that
  moves only when the list of entries changes (an add, a remove, a reorder, an edit of an entry or of what is stamped on it), and
  that starts at the clock's time so a restarted Pi can never repeat a revision a phone still holds. The phone sends
  `GET /targets?have=<revision>@<target id>` once per deck it holds; a deck whose revision matches is answered with its place,
  playing flag, position, volume and problem, `entriesUnchanged: true` and no entries, and the phone refills the entries from
  what it holds (`TargetRevisions.restore`). A mismatch, or a phone that holds nothing for that deck, gets the whole deck.
  Compatible both ways: an older phone sends no `have` and is answered in full; a newer phone against an older Pi gets a deck
  with `revision` 0, never sends a revision for it and reads it in full every time, as before. Reused: `TargetsClient`,
  `RequestOrder` (`newestOnly` still decides which read wins), `TargetState`.
- **Logged.** Pi: `dewidebug <id>: its entries changed, revision now N (M entries)` on a change, and every 30 reads
  `dewidebug GET /targets: N read(s) so far, ... decks answered without entries: .. (.. entries not sent again), in full: ..
  bytes of answer sent in all`. Phone: the first, and every 30th, read that came back with a deck unchanged, with the entries
  not downloaded, and a line when the Pi named a revision the phone does not hold.
- **A target whose source keeps failing stops.** After 3 items in a row end as source-unreachable (ADR 237's
  `SourceUnreachable`, carried as the typed `TargetPlayer.sourceUnreachable`), the deck stops, keeps its place on the third item
  (a Play tries it again), hands the target back, and serves "⚠️ Stopped after 3 items in a row could not be reached" in the
  `problem` field the strip and toast already read (ADR 120), with no `trouble` set, so an older phone shows it too. Playing
  anything (Play, Next, Previous, Jump, Stop, a new queue) starts the count again and clears the notice; an item that finishes, or
  fails for another reason, breaks the run. The last item of a short queue ending unreachable is still the ordinary
  "Couldn't play" and the end. Logged on every unreachable item (`N in a row; the deck stops at 3`) and on the stop.
- **Tests:** `TargetDeckRevisionTest`, `TargetDeckSourceDownBrakeTest`, `TargetRoutesTest` (`have`, both ways) (`:cli`);
  `TargetRevisionsTest`, `TargetsClientTest` (`:core:data`); `TargetsRepositoryRevisionTest` (`:app`); each seen red first.
  Not run against the real Pi or a real TV.
- **A device that will not play is waited at** (26 Dec 2026, the same rule as on the phone). One item that fails after something played
  is passed over and named. The first item after the device was taken, or a second in a row, stops the deck at its place, because then
  it is the device and not the item. Play tries it again. Not seen on a real speaker or TV.

## A device's queue takes every edit, and answers stay small (ADR 260, 24 Dec 2026)

- `TargetAction.EDIT` carries a `QueueEdit`; `TargetAction.UNDO` names the revision to go back from. The answer's `queueEdits`
  tells the phone what this Pi takes. The older actions stay, for older phones.
- `POST /targets/<id>/queue` and `/control` take `have=<revision>@<id>` like `GET /targets`: unchanged entries are not sent back.
- When the list changed, only the change is sent (26 Dec 2026): stretches the phone keeps and rows it does not have, with a check of the
  result. The phone names the Pi's mark beside the revision (`mark=<mark>@<id>`); without it, with another run's mark, or for a list the Pi
  no longer remembers, the answer is in full. Code: `QueueChange`, `TargetRevisions`, `WholeQueues`, `AnsweredLists`.
- Logged. Pi: every 30 answers, how many decks went without entries, with only what changed and in full, and the bytes; a line when a
  revision goes back. Phone: the first and every 30th short answer with the entries not downloaded, and each change that did not add up.
- An answer of 8 KB or more is gzipped when the client accepts it.
- A deck holds an item once.
- Not run against the real Pi or a real device. The Pi must be deployed for the new edits.

## Not built (see the todo)

A name typed into the browser page (a stored name is read, none is written); the browser page away from home; Home Assistant's brown noise and jazz through Totum (the Totum side is built; the dot-files adapter is in `tools/handoff/hermes-audio/`, not deployed); the mini-player pill; "Play on…" as a long press on every play button; skip silences on a picture (the phone does
not either); playback speed on a target; the phone's silence mode on a target; TV volume in the strip.
Not seen on a real TV or speaker yet: the manifest, the relayed picture, the Pi's segments, live on a TV and on mpv.

## Tests

ADR 214 (2026-12-04): `TargetDeckSpeakerLinkTest` (a link double that says connected while its sink is missing: a play after a
pause relinks and restarts at the place, leaves a present sink alone, says not connected when the speaker will not return; a
sink missing twice while playing is lost, once is not; the audio-output retry happens once, not for another failure, not long
after the start), `MpvPlayerTest` (`audioOutputFailed` only for the audio-driver error), `BluezTest` (`present` is the sink);
the deck tests and the audio-output flag were seen failing against the old code.

ADR 214 amendment (2026-12-04): `TargetDeckSinkProbeTest` (a real `BluezLink` over a `pactl` double: a `pactl` that fails does not
relink before a play and is not a missing sink however often it fails on the watch; a sink `pactl` lists as missing still is gone; a
hung `pactl` does not hold the deck's lock; a look taken before a restart is not counted against the new start), `BluezTest`
(`presence` is Present / Gone / Unknown(why)), `TroubleWordsParityTest` (the Pi's words equal the phone's `strings.xml` for every
kind, and a TV's, Chromecast's and browser's are unchanged), instrumented `TargetWordsTest` (not run here).

ADR 214 amendment, consistency sweep (2026-12-04): `BluezTest` ("a pactl that does not answer leaves a speaker switched on by hand
looking as it did, never asleep"; seen failing first: "nothing is claimed expected null, but was ASLEEP"). `TargetDeckStartTest`
was flaky under CPU load: "an unreachable target plays nothing" asserted the look-up beside the link had already run, but the link
failed instantly and the deck cancels an early look-up that has not started, so the test now holds the link until the look-up has
begun (seen failing 5 of 30 runs under load before, 0 of 30 after).

ADR 213 amendment (2026-12-04): `TargetDeckLoadingPlaceTest` (a player double that answers 0 until it starts: a second sound change
before it starts restarts from the first one's place, the state and the 5 s saved place and the progress report during a load hold
that place, a seek replaces it, a start at a place keeps it, a stalled picture steps down from it, a receiver that never starts is
believed again after 2 minutes) and `LoadingPlaceTest` (the 5 s slack, a 0 never reaching a later place, a paused deck, the hold's
end); eight of the nine deck cases seen failing first (the ninth, "a receiver that cannot say where it is", already held). Not covered:
`ChromecastPlayer.stepPictureDown(fromMs)` preferring the deck's place (the double stands in for it), a real Chromecast.

ADR 247 (2026-12-17): `chromecast_helper_test.py` `HeldSeekTest` (held then sent once, replaced, cleared by a load and a stop,
the previous item's session ignored, straight through with a session, a refusal is `seekRefused`, the status listener applies
it, a seek held 15 s against a session for another address or the stale one is sent anyway with a note, a reload of the same
address waits for a new session id, the stale session is trusted for the rest of its load once the backstop has fired, a
direct seek drops a held one and an older one already taken is not sent after it), `airplay_helper_test.py` `SeekBeforeReadyTest` (held until the receiver plays, replaced, cleared by a load),
`DlnaControlTest` (+2: held until playing and it beats the start place, a newer one replaces it), `TargetDeckLoadingPlaceTest`
(+4, each against a control run: a refused seek during a load is not the place, a refusal of an older seek is ignored, a
late refusal after a reload leaves the reload's place, an Add or Play next during the load leaves the refusal free to move
the place), `CastWireTest` (+1). Not run by
the builder; not covered: a real Chromecast, a real LG, a real DLNA renderer.

ADR 213 second amendment (2026-12-04): `TargetDeckRestartPlaceTest` (a paused film whose TV then reads 0 keeps its place, a lost
link with the receiver at 0 keeps the last 5 s place, a restart resumes from the saved place, a seek back to the start is
honoured, and a shutdown saves through `TargetDecks.saveAll` so a deck made after it resumes from the place); the first three
seen failing first (`expected:<2150000> but was:<0>`), the last needs `saveAll`, which did not exist. Not covered: a real
SIGTERM to a real JVM (the hook is registered, not fired), a real Chromecast's 0.

ADR 213 (2026-12-04): `TargetDeckResilienceTest` (an item ending when the next start throws, a throwing `onEnded`, `onLost` or look-ahead
leaving the server scope alive, a sound change from the saved place, a cancelled start staying a cancellation) and the kept-aside
case in `DeckStoreTest`; each seen failing before the fix except the cancellation guard.

ADR 158 (2026-11-13): `TargetDeckStartTest`, `TargetRoutesSlowStartTest`, `TargetDecksTest`, `SoundFilesTest`,
`TargetStreamsTest`, `BluezTest`, `CastBrainTest`, `CastControlTest`, `CastWireTest`, `WakeThenPlayTest` (cli),
`TargetsRepositoryTest` (app), `chromecast_helper_test.py`, `test_audio_ctl.py`; `TargetWordsTest` (instrumented, not run).

ADR 170 (amended 2026-11-14: `ScreenLinkTest`, `ChromecastPlayerTest`, and the additions to `BrowserControlTest`, `TargetDeckStartTest`,
`TargetDecksTest`, `TargetRoutesSlowStartTest`, `PlayOnTest`, `TargetsRepositoryTest`, instrumented `PlayOnPickerTest`):
`ScreenOnThePiTest` (core/cast: the Pi serves the page at the bare address with its host, no key on the Pi's page and the key
still needed on the phone's, rename and arrival tell the list, a cap on listed screens, only the page served here is answered), `BrowserControlTest` (load, reports, stale
loads, one end, seek and volume, reachability, lost), `BrowserSourceTest`, `BrowserServingTest` (the real page over a real socket, a
browser listed at once and renamed in place, streams readable from any origin and the page's calls not), `BluezTest` and `TargetDeckSpeakerTest` (by hand), `PlayOnTest`,
`TargetStateWireTest`, `TargetRulesTest`, `TargetColoursTest` (core/data), `TargetsRepositoryTest`, `DeviceMarksTest`,
`DeviceColourRuleTest`, `DeviceColourPaletteTest`, `TargetColoursBackupTest` (app),
instrumented `PlayOnPickerTest` and `DeviceColourSurfacesTest`.

ADR 220: `TargetPlacementTest`, `TargetPlayLogTest` (core/data), `DeviceMarksTest`, `TargetsRepositoryTest`, `ItemFactsTest`,
`FeatureDiagnosticsTest` (app), instrumented `RoomUndoTest` (the device column).

ADR 224: `TargetPlayTrackerTest`, `TargetPlayJournalTest`, `PiPlayCollectorTest`, `TargetsClientTest` (core/data),
`PlayJournalKeeperTest`, `TargetPlaysRouteTest`, `TargetRoutesTest` (cli), `PiPlaysInHistoryTest` (app).

ADR 283: `DevicePlaceRuleTest` (core/data), `DevicePlacesKeeperTest`, `TargetDeckPlacesForThePhoneTest`, `TargetPlacesRouteTest` (cli),
`PlacesFromDevicesTest`, `PlacesWhenPlayIsPressedTest`, `PlacesThroughTheRepositoryTest`, `SendToTargetTest`, `CarriedOnNoticeTest`,
`ItemFactsTest` (app), instrumented `OtherPlaceOnTheItemPageTest`, `ATapStartsWhereTheDeviceWasTest`,
`BatchAWordsTest`.

ADR 284: `TargetDeckLaterItemsTest`, `StartPlacesTest`, `DeckStoreTest`, `LoadingPlaceTest` (cli), `DevicePlaceRuleTest`, `TargetQueueRequestWireTest`,
`TargetStateWireTest` (core/data), `LaterItemsComeBackTest`, `PlacesToSendTest`, `PlacesThroughTheRepositoryTest`, `SendToTargetTest` (app),
instrumented `ALaterItemSaysWhereItStartsTest`.

ADR 246: `SwitchOffWhenTimerEndsTest` (core/data), `SwitchOffChoiceTest`, `TargetsRepositoryTest`, `PreferenceBackupTest` (app),
`TargetDeckPowerOffTest` (cli), instrumented `SwitchOffWhenTimerEndsPreferenceTest`.

ADR 177: `SteppedPowerWolTest`, `KodiStartTest`, `KodiStartThenPlayTest`, `DevicePowersTest`, `WebOsTvTest`, `PinnedTrustTest`, `WebOsPairingTest`, `TargetDeckPowerOffTest`, `CommandParsingTest`, `PlayOnTest`, `TargetsRepositoryTest`; stand-ins `FakeSsapServer` and `FakeAdb`. Added 2026-11-28 after the real-device run: `SteppedPowerDeferredStepTest`, `ShownOnStepTest`, `CecNudgeTest`, `KodiUnreachableWordsTest`, `TargetDeckVolumeRefusalTest`, and the flapping-check, evidence and CEC tests in `DevicePowersTest`.

Unit (wake, hand back, live, ADR 152 amendments of 2026-11-07): `WakeOnLanTest`, `SteppedPowerWolTest` (was `TvWakeTest`), `WakeThenPlayTest`, `YtDlpLiveHlsTest`, `LiveForSpeakersTest`, `CastWireTest`, `CastControlTest`, `ChromecastPlayerTest`, `TargetDeckTest`, `TargetDeckStartTest`, `TargetDeckVolumeSafetyTest`, `SpeakerVolumeTest`, `MpvPlayerTest` (cli), `TargetRulesTest` (core), `TargetsRepositoryTest`, `TargetChipLabelTest` (app), `server/totum-cli/chromecast_helper_test.py`.

Unit: `PcmChainTest`, `TargetRulesTest`, `TargetEntriesTest` (core), `TargetDeckTest`, `YouTubeProgressTest`,
`PcmPumpTest`, `CastWireTest`, `CastControlTest`, `YouTubeOwnershipTest` (cli); `TargetsRepositoryTest`, `PlayLocallyTest`,
`SignInHandoverTest`, `RequesterIdentityTest` (app); and from the 2026-11-07 testing stretch `TargetRoutesTest`,
`TargetDecksTest`, `DeckStoreTest`, `MpvPlayerTest`, `ChromecastPlayerTest`,
`ProcessedSoundEndToEndTest` (cli), `RedirectEntryPointsTest`, `SendToTargetTest` (app); and from the two fixes after the
first run on the LG `StreamRelayTest` (cli), `ChunkedUpstreamTest`, `LocalRangesTest` (core/cast) for the relay, and the
volume tests in `TargetDeckTest`, `ChromecastPlayerTest`, `MpvPlayerTest`, `CastControlTest`, `CastWireTest`; and from ADR 155 `TargetRepeatTest` (core), `SoundFilesTest` and the repeat, problem and requester cases of `TargetDeckTest`, `TargetRoutesTest`, `TargetStreamsTest`, `MpvPlayerTest` (cli). Owed: see the todo.

From ADR 237 (a source the Pi cannot reach): `CastSourceUnreachableTest` (`:core:cast`: a refusing source is told once and answered 502, a source that answers is not unreachable, a picture host down with the sound elsewhere keeps the sound, an engine's `SourceUnreachable` is told at once, the classification of what counts as a connect failure and that the reason names `host:port` only), `CastFailuresTest` (2), `PiCastTvsTest` (2), `ChromecastPlayerTest` (the item ends as failed with the reason), `FfmpegAudioEngineTest` (a closed port is `SourceUnreachable` carrying ffmpeg's words and no key; a seek past the end stays a quiet end; real ffmpeg).

From ADR 156: `CastBrainTest` (a normal video loads exactly the manifest the phone builds, picture relayed by range, sound-only, live on a TV and on a speaker, cut position and end, the wire), `FfmpegAudioEngineTest` (segments, seeks, cuts, stale stop, length, silent frame, ADTS), `PiCastTvsTest`, and the `streamFor` cases of `TargetStreamsTest` (cli); `EmbeddedSubtitlesTest` moved to `:core:cast`. The phone's `CastStreams` is covered by the same core tests and by its instrumented tests, not run in this change.

## A running Jellyfin app is a target (ADR 187, built 2026-11-20)

`TOTUM_JELLYFIN_CLIENTS=<label>=<device name contains or device id>[;...]` makes each named Jellyfin client (the Fire Stick's
app, the LG's, a web client) a TV-kind target, listed whether or not the app is open: `ON` while Jellyfin lists a
controllable session for it, `ASLEEP` with "🔌 Jellyfin is closed · open it by hand" otherwise. The Pi hands the app the item id
(`PlayNow` with the start position) through Jellyfin's Sessions API and watches the session through the shared `RendererWatch`;
pause, resume, seek, volume and stop are the app's own commands. It plays only Jellyfin items: `TargetState.plays` says
`JELLYFIN_ONLY`, the picker says "🎞️ Jellyfin films and episodes only", the Pi refuses anything else with a reason, and a
batch with anything else in it plays on the phone. Not run against a real client yet; the backlog item
[jellyfin-remote-control](../todos/jellyfin-remote-control.md) has the Pi runbook.

## Home Assistant's sounds (ADRs 155, 158)

The adapter that answers HA's `:8099` URLs by asking these targets has been live since 2026-11-07; its contract with `GET
/targets` and `POST /targets/queue` is two golden fixtures checked from both sides
([backlog item](../todos/home-assistant-sounds-through-totum.md)).

**2026-12-09 (Wave E, builder F):**
- A send whose answer was lost no longer takes off what the target already held before the send (`Redirected.heldBefore`):
  the add is accepted when the Pi holds what this send added, and only those items are removed on a fall back
  (`TargetsRepositoryTest`). A read that failed no longer counts as a fresh read (`lastReadAtMs` is stamped on success only;
  `RemoteSessionBridgeTest`).
- **2026-12-11 (pack H):** for a Play or a Replace the read-back accepts the Pi when its CURRENT entry is one of the items
  asked for and it is starting or playing, whether or not it held them before (every asked item already held used to leave
  "added by this send" empty, so a Pi that had taken the Play was never accepted and the phone played it too); a Pi that
  plays some other item is not accepted. An add keeps the narrow rule (an item this send added is queued). Logged as
  `read-back of a lost answer to <mode> [asked heldBefore addedByThisSend current starting playing]: taken | not taken`.
- **2026-12-11 (pack H), diagnostics wording:** the report's `targets.<id>` line reads `entries=` (all it holds) and
  `stillToCome=` where it said `queued=`, and the "answered" line reads `askedHeld=` (of the items just sent, how many it
  holds) with `entries=` and `stillToCome=`; the old `queued=` meant two different counts
  (`FeatureDiagnosticsTest`, `TargetsRepositoryTest`).
- `SteppedPower.ensureAwake` does not take "still answering" as awake during the 10 s after a switch-off, and a lost
  connection no longer overrides a wake in progress (`SteppedPowerSwitchOffTest`, `SteppedPowerLostDuringWakeTest`).
- **2026-12-25:** a TV's power is checked every 60 s, not every 5 s, once no phone has asked about the targets for 10 minutes and
  nothing plays or is paused on that TV. The first question from a phone starts a check at once and brings 5 s back
  ([ADR 177](../adr/0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md), amended;
  `WatchPaceTest`).
- `TargetPlayLog` forgets an item a device played to its end, so playing it again is journaled (`TargetPlayTrackerTest`).
- **2026-12-25 ([ADR 281](../adr/0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md)):** Send to… waits for a device that is still starting, so the phone's queue moves only when the device is known
  to play (`SendToTargetTest`, 2 new). An item starts from its own place, also after one that could not be played and when the device
  could not be reached (`TargetDeckStartTest`, 3 new). Playing an episode from Jellyfin queues the rest of its series only when every
  season could be read, and "what comes next" is not guessed past a season that could not (`JellyfinSeriesRunTest`,
  `JellyfinNextTest`).
- **2026-12-25 ([ADR 282](../adr/0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md)):** a speaker's sound that breaks off half way is asked for the rest, and when that does not help
  it has failed: the row says why, it is not marked as watched, and the next one starts. It used to count as finished. Podcasts for a
  speaker now come through the Pi's relay, as YouTube already did (`RelayedSoundTest`, `SpeakerRelayTest`, `BrokenOffSoundTest`). A cast
  is unchanged ([todo](../todos/a-cast-sound-that-breaks-off-counts-as-finished.md)).
  An item that fails part-way starts from that place the next time it is played on that device, whoever starts it, and never by itself.
  To hear it from the beginning, seek back. Music, live items and videos under ten minutes start from their beginning
  (`TargetDeckBrokenOffPlaceTest`, `BrokenOffPlacesTest`, `DeckStoreTest`).
