---
title: Backlog
kind: index
updated: 2026-12-30
---

# Backlog

Requested items not yet built (or in flight). One file per item. Move a `status`
to `shipped` and migrate it to `../features/` once it's a real feature on `main`.

> **Status corrections (2026-12-12).** This index had been wrong, and `tools/ci/preflight.py` now fails when a row and its
> file disagree about tests. Sixteen Batch A rows said "tests owed", "tests to follow" or "tests pending" while their files
> already said "tests written" (every test class those files name exists in the tree; checked against the code, not only the
> files). Seven of those files claimed "tests written" while their own "Tests written 2026-11-14" section still listed owed
> cases, and `queued-tracks-keep-their-artist` said "(lookup only)"; all eight now say "tests written in part". The radio row appeared twice with opposite statuses (an older "per-batch artist
> cap proposed and not built" beside the current one); the cap is built (`MAX_SONGS_PER_ARTIST` in `RadioMix.kt`, ADR 27
> amended 2026-12-11), so one row is left.

| Item | Area | Priority | Status |
|---|---|---|---|
| [Skip silences does not say that it leaves the sound of a film alone](skip-silences-does-not-say-that-it-leaves-a-films-sound-alone.md) | casting | low | open 2026-12-29 |
| [Kodi for Android loses a film in pieces at its start place](kodi-for-android-loses-a-film-in-pieces-at-its-start-place.md) | casting | high | open 2026-12-30 (red the only night it was tried, so the nightly run stays red) |
| [Kodi for Android loses the picture after a jump now and then](kodi-for-android-loses-the-picture-after-a-jump-now-and-then.md) | casting | low | open 2026-12-30 (seen once, on the emulator) |
| [Captions in TTML do not reach a TV](captions-in-ttml-do-not-reach-a-tv.md) | casting | medium | open 2026-12-30 |
| [The sound in pieces is always made anew](the-sound-in-pieces-is-always-made-anew.md) | casting | high | open 2026-12-30 |
| [Captions chosen for a stream that is only passed on are not shown on a TV](captions-chosen-for-a-stream-that-is-passed-on-are-not-shown.md) | casting | low | done 2026-12-30 (ADR 361) |
| [A jump back in an item that is over on a TV lands too early once silences were cut](a-jump-back-in-an-item-that-is-over-on-a-tv-lands-too-early.md) | casting | medium | open 2026-12-29 |
| [A jump while a Chromecast opens an item is kept in the time of the TV](a-jump-while-a-tv-opens-an-item-is-kept-in-the-tvs-time.md) | casting | medium | open 2026-12-30 |
| [When sending an item again for a new choice fails, it waits and is not tried once more](a-tv-that-lost-the-item-over-a-new-choice-is-not-tried-again.md) | casting | low | open 2026-12-29 |
| [The Totum app on a TV shows no captions](the-tv-app-shows-no-captions.md) | casting | medium | open 2026-12-29 |
| [An AirPlay device gets the next film before the last one is gone](an-airplay-device-gets-the-next-film-before-the-last-one-is-gone.md) | casting | medium | open 2026-12-30 (seen once, on the emulator) |
| [Over AirPlay everything plays at normal speed](airplay-always-plays-at-normal-speed.md) | casting | low | open 2026-12-29 |
| [The Pi does not skip the intro or outro that is set for a show](the-pi-does-not-skip-the-intro-set-for-a-show.md) | pi | medium | open 2026-12-29 |
| [The PC page does not fade with the sleep timer](the-pc-page-does-not-fade-with-the-sleep-timer.md) | casting | low | open 2026-12-29 |
| [🎥 The recorder's window is now and then lost as it opens](the-recorders-window-is-lost-as-it-opens.md) | recorder | high | done 2026-12-30 (ADR 135 amended; not seen on a real phone) |
| [Actions at the top of a long list scroll away](actions-at-the-top-of-a-long-list-scroll-away.md) | ui | medium | done 2026-12-28 (ADR 326; the queue was ADR 325) |
| [A film carried over to a DLNA TV shows its beginning first](a-film-shows-its-beginning-first-on-a-dlna-tv.md) | casting | low | open 2026-12-26 (measured in the real-app test; a trade-off) |
| [A file that is gone and a plain song are told wrongly on a TV](a-gone-file-and-a-plain-song-are-told-wrongly-on-a-tv.md) | casting | low | done 2026-12-28 (ADRs 201 and 303 amended; not seen on a real TV) |
| [A DLNA TV that says goodbye stays in the list for a while](a-tv-that-says-goodbye-stays-in-the-list-for-a-while.md) | casting | low | open 2026-12-28 (needs a socket that listens) |
| [Ask can look at some of several equal rows](ask-looks-at-some-of-several-equal-rows.md) | ask | low | open 2026-12-29 |
| [The labels of items long gone stay in the database](labels-of-items-long-gone-stay-in-the-database.md) | labels | low | open 2026-12-29 |
| [A karaoke song cannot be saved on the phone](a-karaoke-song-cannot-be-saved-on-the-phone.md) | karaoke/downloads | medium | open 2026-12-26 |
| [A short karaoke title stays readable in a report](a-short-karaoke-title-stays-readable-in-a-report.md) | karaoke/reports | medium | ✅ done 2026-12-28 (ADR 305) |
| [Karaoke on the Pi's devices](karaoke-on-the-pis-devices.md) | karaoke/pi | medium | done 2026-12-29 (ADR 330; not tried on the real Pi) |
| [About half a second is heard twice when another file takes over](half-a-second-is-heard-twice-when-another-file-takes-over.md) | playback | low | open 2026-12-29: measured, 502 ms |
| [📱 means "on this phone" and also "a Short"](the-phone-sign-also-means-a-short.md) | ui | low | open 2026-12-26 (a sign to choose; waits for Dewi) |
| [Two small things at large letters](two-small-things-at-large-letters.md) | ui | low | open 2026-12-28 (a filter breaks mid-word; a limit written twice) |
| [A list row is squeezed at the largest letters](a-list-row-is-squeezed-at-the-largest-letters.md) | ui | low | open 2026-12-26 (seen in the pictures the tests take; a layout to choose) |
| [An unknown kind of playback is read as a podcast](an-unknown-kind-of-playback-is-read-as-a-podcast.md) | data | low | open 2026-12-26 (seen while sharing playlists; the queue and backups still do it) |
| [A second tap on what is already chosen is not offered to a screen reader](a-second-tap-is-not-offered-to-a-screen-reader.md) | ui | low | open 2026-12-26 (read in the code; each has another way) |
| [An item finished on a TV may end a second time on the phone](an-item-finished-on-a-tv-may-end-again-on-the-phone.md) | casting | low | open 2026-12-26 (read in the code) |
| [One answer to "has the item moved on this device?"](one-answer-to-has-it-moved-on-a-device.md) | casting | low | open 2026-12-26 |
| [A very wide film's quality name needs its width](a-wide-films-quality-name-needs-its-width.md) | downloads | low | open 2026-12-26 (a schema change) |
| [The home server knows which device sends a letter](the-home-server-knows-which-device-sends-a-letter.md) | home-server | low | open 2026-12-29 (ADR 344; needs a line in nginx on the Pi) |
| [📡 A new home-server address reaches everything only after a restart](a-new-home-server-address-reaches-everything-only-after-a-restart.md) | home-server | medium | open 2026-12-25 (read in the code; waits for January) |
| [📺 A long MP4 with many runs of chunks is slow to get ready for a TV](a-long-mp4-with-many-runs-is-slow-to-get-ready-for-a-tv.md) | casting | low | open 2026-12-25 (read in the code, not measured; waits for January) |
| [📺 A start delay written in an MP4 may not be kept on a TV](a-start-delay-in-an-mp4-is-not-kept-on-a-tv.md) | casting | low | open 2026-12-25 (not certain: try a file first; waits for January) |
| [Noise taken out of quiet talk](noise-taken-out-of-quiet-talk.md) | playback | low | open 2026-12-29 (left out of ADR 335 on purpose) |
| [💬 Feedback on the speech boost from a phone that is not signed in](feedback-on-the-speech-boost-from-a-signed-out-phone.md) | diagnostics | low | closed 2026-12-29: the settings are gone (ADR 335) |
| [🎧 Listening to a long torrent film breaks when the room for its sound is full](listening-to-a-long-torrent-film-breaks-when-its-room-is-full.md) | torrents/playback | medium | half done 2026-12-25 (ADR 287: it stops in time, and the phone goes on from the film; the whole film as sound only waits for January) |
| [⏩ Going on with a long torrent film, past the sound that the Pi has made](going-on-with-a-long-torrent-film-past-what-the-pi-has-made.md) | torrents/playback | medium | open 2026-12-25 (read in the code, not tried; touches the rescue of a stuck play, waits for Dewi) |
| [🗑️ Before a torrent's film plays as sound only, a piece of the whole film is fetched and never used](a-preload-of-a-torrent-film-in-listen-mode-is-thrown-away.md) | playback/performance | low | open 2026-12-25 (seen on the emulator; on Wi-Fi only) |
| [🔈 A half-heard item that comes second in a queue starts over on a speaker or TV](a-half-heard-later-item-starts-over-on-a-device.md) | casting/pi | medium | done 2026-12-25 (ADR 284; not seen on a device) |
| [🎲 In a shuffle with random starts, only the first item starts at random on a speaker or TV](random-starts-of-later-items-do-not-reach-a-device.md) | casting/pi | low | open 2026-12-25, waits for Dewi (it changes what a speaker plays) |
| [🏁 An item finished on the phone can still start where it broke off on a speaker or TV](a-finished-item-can-start-where-it-broke-off-on-a-device.md) | casting/pi | low | done 2026-12-25 (ADRs 282 and 284 amended; not seen on a device) |
| [🔈 Another app goes on playing under the kids' games](the-kids-games-leave-other-apps-playing.md) | kids | low | done 2026-12-25 (ADR 285; not tried on a real phone) |
| [🎙️ Save the recorded words to a file](save-the-recorded-words-to-a-file.md) | kids | low | open |
| [🔓 A hold on the padlock in the kids' games is not shown to leave the game as it is](a-hold-on-the-games-padlock-changes-nothing-else.md) | kids | medium | done 2026-12-26 |
| [🔍 Find and count in the landscape, not on cards](the-kids-games-in-the-landscape.md) | kids | low | open |
| [👆 The hand shows 🚂 when a cake is only looked at](the-hand-shows-the-way-on-at-a-free-step.md) | kids | low | open |
| [🗺️ The flags on the kids' map beside a camera cut-out](the-flags-on-the-map-beside-a-camera.md) | kids | low | open |
| [🦕 Feed the dinosaur](feed-the-dinosaur.md) | kids | low | done 2026-12-28 (ADR 317) |
| [📌 An alarm that rings while another app is pinned cannot be stopped on the screen](an-alarm-under-another-pinned-app-cannot-be-stopped-on-screen.md) | side-quest | medium | open 2026-12-25, waits for Dewi (it changes how an alarm ends) |
| [📖 A book with many chapters can start late since Media3 1.11.1](a-book-with-many-chapters-can-start-late.md) | playback | medium | open 2026-12-25 (measured on the emulator; waits for January) |
| [🎧 Say on the row why the download of a playing item creeps](say-why-a-playing-items-download-creeps.md) | downloads | low | done 2026-12-25 (ADR 186 amended; not seen on a phone) |
| [🐢 The download of a playing item is only whole when the item is nearly over](a-playing-items-download-waits-for-its-end.md) | downloads/playback | medium | open 2026-12-25, waits for Dewi (it changes how the player reads; first a phone report that shows this path runs) |
| [⏱️ The stall watchdog looks every 5 seconds with nothing playing](the-stall-watchdog-looks-while-nothing-plays.md) | playback | low | open 2026-12-25 (tiny gain, touches the rescue of a stuck play) |
| [🔊 The Pi asks for the list of speakers once for each device](the-pi-asks-for-the-speakers-once-for-each-device.md) | performance | low | open 2026-12-25 (small gain; the Bluetooth signal script comes first) |
| [🔕 A foreground start that Android refuses late is not logged](a-refused-late-foreground-start-is-silent.md) | playback | low | done 2026-12-25 (ADR 14; not seen on a phone) |
| [🎬 Asking the Pi again for a film whose file has gone does nothing](asking-again-for-a-film-whose-file-went-does-nothing.md) | downloads/home | low | done 2026-12-25 (ADR 208 amended; not run on the real Pi) |
| [👯 Two Pi records that already name one library file are not repaired](two-records-on-one-library-file-are-not-repaired.md) | downloads/home | low | open 2026-12-25 (new pairs are no longer made; how to look is written down) |
| [🔌 The Exsurge emulator job does not name a lost emulator](the-exsurge-job-does-not-name-a-lost-emulator.md) | ci | low | done 2026-12-25 (ADR 273; not yet seen in a run of that workflow) |
| [🌅 The morning digest marks titles as told that Haiku never saw](the-morning-digest-drops-titles.md) | ai | medium | done 2026-12-25 (ADR 143 amended, with the dry runs; not seen in a real morning) |
| [📲 Send more than 100 items to another phone](send-more-than-100-items-to-another-phone.md) | downloads/home | low | open 2026-12-25 (batches would work; the drop at 500 on the other phone has to be said first) |
| [✂️ A question about a long transcript can lose the parts chosen for it](a-long-transcript-loses-the-parts-chosen-for-a-question.md) | ai | medium | done 2026-12-25 (ADR 142 amended, with the dry runs; not seen on a phone) |
| [📶 The Pi reads the Bluetooth signal far more often than it uses it](the-pi-reads-bluetooth-signal-more-than-it-uses-it.md) | performance | low | open 2026-12-25 (needs someone at the Pi; the steps are written down) |
| [🔁 The Pi rebuilds every device's whole queue every two seconds](the-pi-rebuilds-every-queue-every-two-seconds.md) | performance | medium | done 2026-12-25 |
| [💾 A playing device writes its whole queue to the Pi's disk every 30 seconds](a-playing-deck-writes-its-whole-queue-every-thirty-seconds.md) | performance | low | parked 2026-12-25 (only while playing; losing a place would be worse) |
| [⏳ The wait YouTube asks for is not named everywhere](the-wait-youtube-asks-for-is-not-named-everywhere.md) | downloads | low | open 2026-12-25 (the 🤖 banner and the row of a download on the Pi still use the older words) |
| [💾 The half of an unfinished download is not in the storage line](the-half-of-an-unfinished-download-is-not-in-the-storage-line.md) | downloads | low | open 2026-12-25 (up to 8 GiB while a long film waits; cancel frees it) |
| [👀 Two places count whether a Totum screen is shown](two-counts-of-the-screens-shown.md) | platform | low | done 2026-12-25 (ADR 279) |
| [🏠 The phone asks the Pi for every job every 2 seconds](the-phone-asks-the-pi-for-every-job-every-2-seconds.md) | downloads/home | medium | done 2026-12-25 (ADR 279; what it saves is still to be read from a report) |
| [Open a shared channel or playlist link on its page](open-a-shared-channel-or-playlist.md) | app | low | done 2026-12-25 (ADR 274 amended; offering the list beside a video waits for Dewi) |
| [Listening time is counted on the day a play began, not the day it was heard](listening-time-counted-on-the-day-it-was-heard.md) | stats | low | open 2026-12-24, waits for Dewi (it changes numbers already shown) |
| [👯 Two feeds that share an episode id take it from each other](two-feeds-that-share-an-episode-id.md) | podcasts | low | open 2026-12-24 (logged since ADR 262, no schema change; wait for the log line in a report) |
| [😴 A sleep countdown that ends between two items does not stop the next one](a-countdown-that-ends-between-two-items.md) | player | low | done 2026-12-25 (ADR 133 amended; not heard on a phone) |
| [🆕 The Podcasts badge knows an audiobook only by its missing dates](the-podcasts-badge-reads-every-episode.md) | podcasts | low | open 2026-12-24 (reading less is built, ADR 271; the audiobook rule and the timing are left) |
| [📉 Diagnostics and gate follow-ups (the freshen's cadence, the group page lane, two slots for the sweep)](diagnostics-and-gate-follow-ups.md) | diagnostics/network | low | open 2026-12-11 (wave F pack F2; ADR 238 built and unit-tested, not seen on a phone; the freshen cannot finish 1,634 feeds in 8 minutes at 2 a second, Dewi's call) |
| [The morning job runs an hour off on the two nights the clocks change](morning-job-an-hour-off-when-the-clocks-change.md) | platform | low | done 2026-12-12 (wave F pack F5, ADR 240: the aim is worked out in the device's zone; the 08:30 and 06:30 cases were seen red in `MorningWorkerTest` first; not seen on a phone) |
| [🔢 Put in order follow-ups](put-in-order-follow-ups.md) | queue | low | open 2026-12-11 (wave E pack N; ADR 233 built and unit-tested, not seen on a device; the Pi must be on this build, a device's Undo restores by ids, the player's Up next has no entry, header width unchecked) |
| [🎲 Radio and mix are predictable; Discover says "couldn't find anything"](radio-variety-and-discover-nothing.md) | music | medium | radio variety built 2026-12-11 (ADR 27) and again 2026-12-24 with a dial, rests and moods (ADR 256; numbers to check against real reports); Discover "nothing" open, not reproducible from the report |
| [🔔 Which notification actions Android shows, and in what order](notification-action-slots.md) | player | low | open 2026-12-11 (wave E pack I1; ADR 236; two playback overflow buttons, none seen on a device) |
| [😴 End-of-chapter sleep, and a Moments tile, on a Pi target](chapter-sleep-on-targets.md) | player/targets | low | open 2026-12-11 (wave E pack I1; ADR 236; a protocol change, Dewi's call) |
| [🐌 A throttled client could start the next item on another route](throttled-client-penalty-across-items.md) | playback | medium | open 2026-12-11 (wave E pack L; ADR 231 remembers a throttle per item only; the per-client counts decide whether to widen it) |
| [Hand-off and outbox follow-ups (ADR 228)](hand-off-follow-ups.md) | downloads/home | low | open 2026-12-08 (offer vs automatic hand-off, a pausing retry, members-only on the Pi, a pass on a phone and the real Pi) |
| [A hand tap can take the Wi-Fi-only or automatic mark an automatic download left for itself](a-hand-tap-can-take-an-automatic-mark.md) | downloads | low | done 2026-12-09 (ADR 226: the origin is a coroutine-context element, `markX` removed; seen red in `AHandTapKeepsItsOwnOriginTest` first) |
| [A mid-queue insert or removal still rewrites every later row's position](sparse-queue-positions.md) | queue/persistence | low | built 2026-12-12 (wave F pack F4, ADR 239; positions are gapped, a Play next near the cursor of a 6,000-row queue writes 1 row, was 3,000; JVM tests seen red first, not timed on a device) |
| [A running download's Cancel button is built from a 16-bit slice of the item id's hash code](notification-request-codes-from-hashcode.md) | downloads/notifications | low | done 2026-12-12 (wave F pack F5, ADR 240: one `NoticeKey` seam, a notice is tagged and an intent identified by the item id, so no hash can collide; JVM-tested, not seen on a phone) |
| [A backed-up, pinned or Pi-held item carries no description](backup-item-carries-no-description.md) | downloads/data | low | open 2026-12-08 (found fixing finding 299; BackupItem has no description field, so a Jellyfin overview is lost on every backup, pin and Pi round trip; not built, it changes the wire format) |
| [🔒 A Pi target deck holds its lock while it looks up streams](deck-lock-held-across-lookups.md) | casting/pi | medium | built 2026-12-08 (ADR 225 section 3; the deck's lock is released while a stream is looked up, so Pause, Stop and Jump answer at once; JVM tests, not seen on a real TV) |
| [📐 Format gaps found by the format matrix, ranked by how common the format is](format-gaps.md) | playback/casting | high | open 2026-12-02 (measured on the emulator, 28 Nov, the JVM and the real LG, Ultra and LG AirPlay through the Pi, 2 Dec; rows 1a, 5a and the S half of 5b fixed 24 Dec; the phone tables are from before ADR 200 and not re-run; Pixel 7, Kodi, kodi-dlna and the soundbar not measured; Google Photos blocked on setup) |
| [🐢 A picture lowered for the link does not climb back while it plays on the phone](the-phones-picture-does-not-climb-back-mid-play.md) | playback | medium | open 2026-12-28 (needs a new start of the stream; the next start does go back up) |
| [🏠 The PC screen page fetches straight from the phone over the home Wi-Fi](the-pc-screen-page-straight-over-the-home-wi-fi.md) | casting | low | open 2026-12-28 (blocked as mixed content; Chrome and Edge may allow it after a prompt, not tried) |
| [📜 Edit the queue from the PC screen page (remove, reorder, Play next)](screen-page-queue-editing.md) | casting/queue | low | open 2026-12-22 (scope B of Dewi's request; scope A, seeing the queue and the play controls, built by ADR 254) |
| [📋 Other devices' queues match the phone's](other-devices-queues-match-the-phones.md) | queue/casting | medium | built 2026-12-24 (ADR 260: one page and one set of edits; the Pi must be deployed; not seen on a real device) |
| [🎶 Playlists from phone files and Totum items, played as a group, with copy or move of phone audio to the Pi](playlists-from-phone-files-and-totum-items.md) | library/pi | medium | partly built 2026-12-12 (ADR 244: phone files in playlists, Add files, Copy to the Pi as a copy; still open: the Jellyfin library, a move, the Pi playing a mixed playlist) |
| [🔁 Two quick sound changes on a device make two reloads](coalesce-quick-sound-changes.md) | casting/pi | low | not built 2026-12-09 (wave E pack G: a settle delay is not clean, 18 test calls in 7 real-clock classes pin an immediate reload; the phone-side debounce is the cheaper option; ADR 225 section 12) |
| [📡 A Pi target says playing, with no problem, when it cannot reach the source](pi-target-silent-when-source-unreachable.md) | casting/pi | high | built 2026-12-11 (wave F pack F1, ADR 237; JVM tests, seen red first, not seen on a real TV; an audio-only dead host is still found at 45 s; the brake that stops a long queue from a dead host is built, wave F pack F4, ADR 239) |
| [🔴 An infrared blaster so Totum can act as a remote, and more Bluetooth around the house](ir-blaster-and-home-bluetooth.md) | casting/pi | high | idea 2026-11-27 (Dewi: top of the next backlog, refine later; the LG in deep standby answered neither wake-on-LAN nor CEC) |
| [🏠 The Pi cannot play or download SABR-only YouTube videos](pi-sabr-only-videos.md) | pi/video | medium | open 2026-11-28 (the Pi has no SABR route and falls back to yt-dlp's HLS through the relay; the log line saying why the signed-in answer had no URLs is in since 2026-12-25; read it in a report from the Pi first) |
| [🧸 The treat button: a film on the TV for a while, then off](treat-button.md) | casting/pi | medium | built 2026-11-27, Batch C task V (ADR 196; unit tests; not run on a real TV) |
| [Play next stacks in the order you chose it](play-next-stacks.md) | queue | medium | built 2026-11-27, Batch C task V (ADR 195; unit tests on the phone queue and a Pi target) |
| [Playback and queue fixes from the reports of 21-24 Nov](batch-c-playback-and-queue-fixes.md) | playback/queue | high | built 2026-11-27, Batch C task U (ADR 194; unit tests; emulator screenshots; Fire tablet and Pixel 4a checks owed) |
| [One fetch per item, the stream is the download](one-fetch-per-item.md) | downloads/playback | high | built 2026-11-20, matched to the right item 2026-12-24 (ADR 186 amended; not yet seen on the phone) |
| [📺 BBC programmes follow-ups](bbc-programmes-follow-ups.md) | search | low | open 2026-11-20 (iPlayer app route unseen, BBC Sounds, more than 50 episodes) |
| [📱 On this phone follow-ups](phone-media-follow-ups.md) | library | medium | open 2026-11-14 (Show on the TV, phone files to the Pi, search hits) |
| [Batch A, November 2026: the plan and its order](batch-a-2026-11.md) | batch | high | decided 2026-11-06 |
| [📡 Cast from a friend's house, home items fetched from the home server](cast-from-friends-house.md) | casting | medium | built 2026-11-27, Batch C task G (ADR 182; unit and end-to-end tests, real nginx and Shaka run; the Pi's nginx and a real Chromecast not done) |
| [📺 Video casts to the generic Chromecasts go silent](generic-chromecast-goes-silent.md) | casting | high | built 2026-11-20, Batch C (ADR 179; unit tests; not run on a real generic Chromecast) |
| [Consistency leftovers (ADR 108)](consistency-leftovers.md) | ui | medium | swept 2026-11-13; six more rows closed 2026-12-24; open: D3, audits 11 and 34, search marks, latest-upload views, day-only sentinel |
| [🎥 Totum recorder](totum-recorder.md) | app | medium | built 2026-11-06, Batch A (tests written 2026-11-07: the pure rules and the stores; not run on a device) |
| [🔴 LIVE everywhere, kept up to date](live-tag-everywhere.md) | video | medium | built 2026-11-06, Batch A (tests written 2026-11-07; not seen on a device) |
| [Stored links no longer carry the old shared token](scrub-old-token-from-links.md) | pi/security | medium | built 2026-11-06, Batch A (the old token retired on the Pi the same day; not yet on a phone) |
| [Queued tracks keep their artist](queued-tracks-keep-their-artist.md) | music/queue | medium | built 2026-11-06, Batch A; tests written 2026-12-24 |
| [A live stream that hasn't started says so](live-starts-soon.md) | playback | medium | built 2026-11-06, Batch A; tests written 2026-11-14 (parser, wait schedule, watcher, registry, refused-tap toast; a device check with a real upcoming stream still owed) |
| [📡 The Pi plays to any TV, browser or speaker](pi-plays-everywhere.md) | casting/pi | high | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [▶️ Play on… on every play and queue action](play-on-device-picker.md) | casting/pi | high | built 2026-11-13, Batch B P4 (unit tests green; instrumented tests written and compiled; nothing run on a real TV, soundbar or the Soundmic) |
| [🎛️ Control the selected Pi device from every tab](target-bar-everywhere.md) | casting/pi | high | built 2026-11-20, Batch C tasks D and M (screenshots at two sizes; lock-screen and notification controls built, ADR 188, emulator only) |
| [🖥️ A browser is a Play on… target (open the Pi's address in any browser)](browser-target.md) | casting/pi | high | built 2026-11-13, Batch B P9 (home network only; away from home decided, not built; real-device checks owed) |
| [📺 Cast to Apple TV (AirPlay) and DLNA players too](cast-to-airplay-and-dlna.md) | casting/pi | medium | built (ADRs 174, 175, 201); real LG AirPlay v2 proven live (Pi + pure-Kotlin `AirPlayControl`); phone nearby discovery on Pixel 7 owed |
| [⏻ Switch the LG off, put it on an input, start Kodi when Android has killed it](webos-and-kodi-power.md) | casting/pi | medium | built 2026-11-20 (ADR 177, fakes only); real LG and Fire Stick checks owed |
| [🔊 Home Assistant's sounds play through Totum](home-assistant-sounds-through-totum.md) | casting/pi | high | adapter live since 2026-11-07; jazz is SomaFM, redeployed 2026-11-27 and played on the soundbar through the adapter; HA's own switches and the Soundmic still unseen |
| [🎞️ Drive a running Jellyfin app from Totum](jellyfin-remote-control.md) | casting/pi | medium | built 2026-11-20, Batch C (ADR 187; unit tests against a fake Jellyfin; not run against a real client) |
| [A daily 🤖 For you feed](for-you-feed.md) | ai | medium | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [TL;DR and chapters for long items](tldr-and-chapters.md) | ai | medium | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [Ask about this video](ask-about-this-video.md) | ai | medium | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [A morning digest of what's new](morning-digest.md) | ai | low | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [A sound the Pi changes itself can end early and count as finished](a-sound-the-pi-changes-itself-can-end-early.md) | casting/pi | medium | done 2026-12-25 for the Pi's speakers (ADR 282; not seen on a device) |
| [📺 A cast sound that breaks off counts as finished](a-cast-sound-that-breaks-off-counts-as-finished.md) | casting/pi | medium | open 2026-12-25; waits for a real TV |
| [🔁 A sound that broke off starts again from its place](a-sound-that-broke-off-starts-again-from-its-place.md) | casting/pi | low | done 2026-12-25 (ADR 282 amended; not seen on a device) |
| [🎧 A podcast's place on a device does not reach the phone](a-place-reached-on-a-device-does-not-reach-the-phone.md) | casting/pi | medium | done 2026-12-25 (ADR 283; not seen on a device) |
| [A place on YouTube without a time beats a newer one](an-account-mark-without-a-time-beats-a-newer-place.md) | playback | medium | open 2026-12-25; held for Dewi |
| [A copy from the Pi ignores the height asked for](a-copy-from-the-pi-ignores-the-height-asked-for.md) | downloads | medium | done 2026-12-25 (ADR 281 amended; not seen on a device) |
| [A better copy from the Pi that fails for good is asked for again](a-better-copy-from-the-pi-that-fails-is-asked-for-again.md) | downloads/home | low | done 2026-12-25 (ADR 281 amended; not seen on a device) |
| [Downloads from dead hosts may hold up the automatic ones](dead-hosts-may-hold-up-automatic-downloads.md) | downloads | low | open 2026-12-25; measured: seven cost little, eight that refuse at once hold 60 items up for over 8 hours; no cure now, it is in none of the 12 newest reports |
| [A video asked for while a newer sound copy is being fetched is dropped](a-video-asked-for-while-a-newer-sound-is-fetched-is-dropped.md) | downloads | low | open 2026-12-25; rare, left alone for now |
| [DefaultDownloadManager is two lines under its size limit](default-download-manager-is-at-its-size-limit.md) | downloads | low | done 2026-12-25 (`DownloadFiles` moved out; about 40 lines free) |
| [An attempt that moved bytes should start the retry ladder again](an-attempt-that-moved-bytes-should-start-the-ladder-again.md) | downloads | low | done 2026-12-25 (ADR 212 amended; not seen on a phone) |
| [A stop on the Pi waits for the child's next line](a-stop-on-the-pi-waits-for-the-childs-next-line.md) | downloads/home | low | done 2026-12-25 (ADR 189 amended; not seen on the Pi) |
| [The player's own subtitles go beside the YouTube gate](the-players-own-subtitles-go-beside-the-gate.md) | playback | medium | open 2026-12-25; playback, held for Dewi |
| [Two "try again" buttons on one page follow different network rules](two-try-again-buttons-two-network-rules.md) | downloads | low | open 2026-12-25, waits for Dewi |
| [A backup keeps the queue without its groups](a-backup-keeps-no-queue-groups.md) | backup | low | done 2026-12-25 (ADR 281 amended) |
| [The shield knows a stored item by its channel name only](a-stored-item-is-shielded-by-name-only.md) | ai/video | low | ✅ done 2026-12-25 (ADR 281) |
| [A spoiler shield for sport](tennis-spoiler-shield.md) | ai/video | medium | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [Jellyfin's films and series inside Totum](jellyfin-in-totum.md) | home | medium | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [Trip mode](trip-mode.md) | downloads | low | built 2026-11-07, Batch A (ADR 149; tests written; not run on a device) |
| [🧘 Long ones follow-ups](long-ones-follow-ups.md) | library | medium | open 2026-11-20 (keeping the channel table fresh, the vetoable calls on podcasts and the dopamine gate, phone check) |
| [One tap puts the kid playlist on the TV](kid-tv-button.md) | casting/kids | low | built 2026-11-07, Batch A (ADR 148; tests written; not run on a TV) |
| [A bedtime sleep timer](bedtime-sleep-timer.md) | player | low | built 2026-11-06, Batch A (ADR 133; tests written 2026-11-07) |
| [Ready for other people: licence and reports](publish-licence-and-reports.md) | publishing | medium | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [A ❤️ Sponsor button](sponsor-button.md) | publishing | low | live 2026-11-13, Batch B (ADR 147; the link is https://ko-fi.com/totum; device checks owed) |
| [A post and video script for an AI subreddit](subreddit-video-draft.md) | publishing | low | built 2026-11-07, Batch A (drafts only; Dewi edits and posts) |
| [Live streams play at 1x with no silence skipping](live-plays-at-1x.md) | playback | high | built 2026-11-06, Batch A; tests written 2026-12-24; not seen on a device |
| [✨ Ask: the restore crash, and a chat list that hides the input](ask-restore-race-and-chat-list.md) | ai | high | built 2026-11-06, Batch A; tests written 2026-12-24 |
| [Playing or queueing a Pi item never copies it to the phone](pi-files-never-copied-by-playing.md) | downloads/home | high | built 2026-11-06, Batch A; tests written 2026-11-14 |
| [A Pi copy casts with its picture](cast-home-copy-picture.md) | casting | high | built 2026-11-06, Batch A (ADR 122); tests written 2026-11-14 (a googlevideo address needs a network and is not covered) |
| [Cast the best quality only; Totum steps down itself](cast-best-quality-only.md) | casting | high | built 2026-11-06, Batch A (ADR 122); tests written; a real LG check owed |
| [A cast through the Pi starts fast and carries your place](cast-start-speed.md) | casting | high | built 2026-11-27, Batch C (ADR 189); not yet on the Pi |
| [Casting keeps your place and notices the end](cast-progress-and-end.md) | casting | high | built 2026-11-06, Batch A; tests written 2026-12-24 (one fault found and fixed: a cut item played twice was not moved on at its end); a real TV owed |
| [A channel's Videos reload when reopened](channel-videos-reload.md) | video | medium | built 2026-11-06, Batch A; tests written 2026-11-14 |
| [Starting an album or group switches Repeat one off](repeat-one-off-on-group-play.md) | queue | high | built 2026-11-06, Batch A; tests written 2026-12-24 |
| [Resuming a paused item takes YouTube's newer place](resume-from-account-position.md) | sync | high | built 2026-11-06, Batch A; tests written in part 2026-12-24 (the controller seek and a device check still owed) |
| [Every pause and cast drop says why; a flight recorder](pause-and-cast-drop-reasons.md) | diagnostics | high | built 2026-11-06, Batch A (ADR 120); tests written 2026-12-24; device checks and the names of codes 2055, 2154 and 2155 owed |
| [The PC screen knows both phones](pc-screen-two-phones.md) | casting/pi | high | built 2026-11-06, Batch A; tests written 2026-11-14 (opening the bookmark from a PC with a real phone on the tunnel still owed) |
| [The AI service decides which tools a caller may use](ai-service-tool-allowlist.md) | pi/security | high | built 2026-11-06, Batch A (in the service and its unit tests; Pi deployment unconfirmed from this repo) |
| [Slack, Outlook and Teams stay quiet outside work hours](work-apps-quiet-hours.md) | side-quest | high | built 2026-11-06 with groups and change notifications (ADR 124 amended), Batch A (tests written 2026-11-07; device checks owed) |
| [Every download says what, from where, to where; Move to Pi moves the file](download-wording-and-moves.md) | downloads | high | built 2026-11-06, Batch A (ADR 126); tests written 2026-12-24 (three faults found and fixed: a move could delete the phone's video when the Pi had only its sound; one interrupted by closing the app would have waited for ever; a broken upload left half a file); one real move owed |
| [The codec beside every quality; AV1 first when the hardware decodes it](codec-everywhere.md) | video | high | built 2026-11-06, Batch A (ADR 127); tests written in part 2026-11-14 (`videoChoiceText` and a download on a phone without hardware AV1 still owed); not seen on a device |
| [TV volume from the phone; the strip says what is cast](tv-volume-and-cast-strip.md) | casting | medium | built 2026-11-06, Batch A; tests written 2026-11-14 and 2026-12-24; the check on the LG still owed |
| [Search results as tabs](search-results-tabs.md) | search | medium | built 2026-11-06, Batch A; tests written 2026-12-24 |
| [Yours in search](search-yours.md) | search | medium | built 2026-11-20 (ADR 183), Batch C task H |
| [Subtitles off stays off until turned on](subtitles-off-stays-off.md) | player | medium | built 2026-11-06, Batch A (ADR 123); tests written 2026-12-24; a device check owed |
| [A group page shows its last list while refreshing](group-page-last-list.md) | video | medium | built 2026-11-06, Batch A; tests written in part 2026-11-14 and 2026-12-24 (a cold start on a device still owed) |
| [The queue tidies itself](queue-tidy-up.md) | queue | medium | built 2026-11-06, Batch A |
| [The mini player shows every mode that is on](sticky-modes-row.md) | player | high | built 2026-11-06, Batch A (ADR 125); tests written in part 2026-11-14 (`activeModesFor`, the quiet-hours chip tap, the `PlaybackContext` bundle round trip and the notification on a device still owed) |
| [Why is this playing?](why-is-this-playing.md) | player | medium | built 2026-11-06, Batch A (tests written 2026-11-07; emulator look owed) |
| [What's new after an update](whats-new-card.md) | app | medium | done: built 2026-11-06, Batch A (ADR 130); in plain words, with a page and tests of the card, 2026-12-30 (ADR 356) |
| [Hold the top-right corner to send a report](corner-hold-report.md) | diagnostics | high | built 2026-11-27, Batch C; a phone run over live video to follow |
| [A Quick Settings tile sends a Totum report](send-report-tile.md) | diagnostics | medium | built 2026-11-06, Batch A; no test on purpose (see the file); one tap on a phone owed |
| [Search in Settings](settings-search.md) | settings | low | built 2026-11-06, Batch A; tests written 2026-11-14 and 2026-12-24 (`SettingsRegistryTest`, `ASettingsSearchPickLandsOnItsRowTest`) |
| [Update straight from the banner](in-app-updater.md) | app | high | built 2026-11-06, Batch A (ADR 130); tests written in part (the instrumented install of a re-signed APK and a device run still owed) |
| [Undo after every remove](undo-everywhere.md) | app | medium | built 2026-11-06, Batch A (tests written 2026-11-07; the playlist page Delete then Undo and the snackbar are not covered) |
| [Offline at a glance](offline-playable-chip.md) | queue | medium | built 2026-11-06, Batch A (tests written 2026-11-07) |
| [A daily mobile-data budget](mobile-data-budget.md) | playback | medium | built 2026-11-06, Batch A |
| [Backups are test-read weekly](backup-checked.md) | backup | medium | built 2026-11-06, Batch A; tests written 2026-12-24; a real Drive check owed |
| [Share and copy link on every item](share-link-everywhere.md) | app | medium | built 2026-11-06, Batch A (tests written 2026-11-07) |
| [A Carry on row in Library](carry-on-row.md) | library | medium | built 2026-11-06, Batch A (tests written 2026-11-07) |
| [Already queued? Say so](no-duplicate-queueing.md) | queue | medium | built 2026-11-06, Batch A (tests written 2026-11-07; the toast collector is not covered) |
| [Time left per queue group](group-time-left.md) | queue | low | built 2026-11-06, Batch A (tests written 2026-11-07) |
| [What's next, in the notification](next-in-notification.md) | player | low | built 2026-11-06, Batch A (tests written 2026-11-07; device check owed) |
| [Not for me](not-for-me.md) | queue | medium | built 2026-11-06, Batch A (tests written 2026-11-07; the menu action on screen is not covered) |
| [✨ Ask can answer about your own app](ask-sees-the-app.md) | ai | high | built 2026-11-07, Batch A (tests written 2026-11-07; device checks owed) |
| [Torrent results say whether they look trustworthy](torrent-trust-badges.md) | torrents | high | ✅ shipped 2026-10-30 (ADR 101) |
| [Work still done on the main thread](main-thread-work.md) | performance | medium | ⏳ partly fixed 2026-10-30 (parsing, Room maps, diagnostics send); 2026-11-14 pass blocked, emulator died; 2026-12-12 the home-server request build moved off Main (ADR 240) |
| [Shuffle all across several sources at once](multi-source-shuffle.md) | queue/shuffle | high | ⏳ partly done 2026-10-22 (Subscriptions, queue groups) |
| [Exsurge off never summons; one nudge a day](exsurge-off-never-summons.md) | side-quest | high | done 2026-10-22 (ADR 71) |
| [Rewind without buffering, for everything](instant-rewind-cache.md) | playback | high | built 2026-10-22 (ADR 72: 1 GB playback cache) |
| [End talk early when the rest has no speech](end-early-no-speech.md) | playback | high | done 2026-10-23: files, and audio-only streams on Wi-Fi (ADR 58) |
| [Shuffle all on an artist duplicates the song playing](artist-shuffle-duplicate.md) | music/queue | high | done 2026-10-22 (93ac61c6: the playing song moves into the new group) |
| [Show the buffer on the seek bar](seek-bar-buffer.md) | player/ui | medium | built 2026-10-22 (strip under the slider) |
| [Repeat the current queue group](repeat-group.md) | queue | medium | done 2026-10-22 (🔁 This group in the repeat picker) |
| [Every download string says audio or video](downloads-say-audio-or-video.md) | downloads/ui | high | ⏳ partly done 2026-10-22 (every download action says what it fetches) |
| [Choose audio, video (and quality) or both when downloading](download-choice-and-quality.md) | downloads | high | done 2026-10-23 (ADR 77) |
| [Lock a video for a child; a locked Peppa Pig shortcut](kid-lock-and-shortcut.md) | player/kids | high | ✅ done 2026-10-22 (ADR 76) |
| [Skip finished items when the queue moves on](skip-finished-on-advance.md) | queue | high | ✅ done 2026-10-22 (ADR 74) |
| [Download a whole torrent series or a queue group](download-series-and-groups.md) | downloads/torrents | high | done 2026-10-23 (ADR 80) |
| [Remove a whole finished or failed torrent group in one tap](download-group-remove.md) | downloads | low | open, waits for Dewi (Try again is built, ADR 281 amended) |
| [Torrent items have no Watch / Listen](torrent-watch-listen.md) | torrents/player | high | done 2026-10-22 (c7b1967a, ADR 70: Listen/Watch for anything with a picture) |
| [What the Pi stores for Totum, and what it should](pi-storage-review.md) | pi/infra | medium | 🔍 investigated 2026-10-22: Totum uses ~100 MB; the disk is the media library |
| [A ⭐ for any item](star-anything.md) | library | medium | done 2026-10-23 (ADR 79) |
| [Recent searches in every search box](recent-searches-everywhere.md) | search/ui | medium | done 2026-10-23 (ADR 83) |
| [One-off alarms, set in two taps](one-off-alarms.md) | side-quest | high | built 2026-10-28 (ADR 91) |
| [Nightly reminders (close the fridge) and a one-tap alarm page](reminders-and-one-tap-alarm-page.md) | side-quest | high | built 2026-10-29 (ADR 92) |
| [Watch the phone's current item on the PC from a private-area tile](pc-screen-from-the-private-area.md) | casting | high | built 2026-10-29 (ADR 93) |
| [Group feeds done properly: date order, new marker, notifications, a Library tile](group-feeds-done-properly.md) | video | high | built 2026-10-29 (ADRs 94, 95, 96), awaiting Dewi on the phone |
| [Torrent search answers fast and never gives up early](torrent-search-speed.md) | search/torrents/pi | high | decided 2026-10-24, in progress |
| [A token per device for the home server, none in links](home-server-per-device-tokens.md) | torrents/pi/security | high | built — layers 1 and 2 shipped, the old shared token retired 2026-11-06; only an optional device list in Settings is open |
| [Confirm big destructive actions](confirm-big-actions.md) | queue/ui | high | done 2026-10-22 (clear queue/history, delete downloads, remove group: hold to confirm); history clear moved to Undo 2026-11-06 |
| [Lock a download so it is not easily deleted](locked-downloads.md) | downloads | high | ✅ done 2026-10-22 (ADR 75) |
| [Reset a whole group or list to the start](reset-group-progress.md) | queue/library | medium | built 2026-10-22 for queue groups (⋮ → ↩️ Start again; ☑️ Select these → Mark as unplayed for any subset) |
| [Speed through long pauses in videos while casting](video-skip-silences-speed.md) | cast | low | requested 2026-10-22 (Dewi's 24 h batch) |
| [Totum's boost on live sound while casting](live-cast-boost.md) | cast | low | requested 2026-10-22 (Dewi's 24 h batch) |
| [Triage the 16 unconsidered phone reports (15-22 Oct)](phone-reports-oct-15-22.md) | diagnostics | high | requested 2026-10-22 (Dewi's 24 h batch) |
| [The first visit to Music and Queue costs one long frame](first-tab-visit-cost.md) | performance | medium | found 2026-10-15 (ADR 61 sweep); 2026-11-14 measuring blocked, emulator died; not started |
| [A radio seeded from several songs](radio-from-several-songs.md) | music | high | built 2026-10-15 (select songs → "Radio from these", ADR 27 revision); the file said "requested, to refine" until 2026-11-14 |
| [Make Totum run on a Pixel 4a](run-on-pixel-4a.md) | platform | high | built 2026-10-14 → ADR 39; minSdk 33, verified on totum-api33 |
| [A bold Roman redesign of the Exsurge and Daily alarms screens](side-quest-ui-redesign.md) | side-quest/ui | high | built 2026-10-14 → ADR 34; ring and question screens not yet seen ringing |
| [Artist page: Shuffle all songs, and the Shuffle station fixed](artist-shuffle-all-songs.md) | music | high | built 2026-10-14 → ADR 30 amended |
| [A stats page with drill-downs](stats-page.md) | library | high | built 2026-10-14 → ADR 44 (log and page, this batch) |
| [First-use proof, play-quality stats and TV time](first-use-proof-play-quality-and-tv-time.md) | diagnostics/stats | high | built 2026-12-11 → ADR 234; not yet seen on the phone |
| [Queue groups move and shuffle like items](queue-groups-move-and-shuffle.md) | queue | high | built 2026-10-14 → ADR 40, with the drag rewrite |
| [Surgius cries when Exsurge is off or paused](surgius-cries-when-off.md) | side-quest | medium | built 2026-10-14 → exsurge-et-disce feature doc |
| [One tap to switch between music and talk](music-talk-toggle.md) | queue/playback | high | built 2026-10-14 → ADR 42 |
| [Exsurge nudges when the phone has lain flat while it is off](exsurge-flat-phone-nudge.md) | side-quest | high | built 2026-10-14 → ADR 37 (still live); ADR 38 superseded by ADR 71 on 2026-10-22 |
| [An "Even out" loudness mode](even-out-loudness.md) | playback | high | built 2026-10-14 → ADR 35; made faster 2026-10-31 → ADR 112 |
| [Recent actions as a Recently row and app shortcuts](recently-row-and-shortcuts.md) | queue/ui | medium | built 2026-10-14 → ADR 36 |
| [Suggest groups of downloads to delete](suggest-downloads-to-delete.md) | downloads | high | built 2026-10-13 → [features/downloads-cleanup.md](../features/downloads-cleanup.md), ADR 31 |
| [Set today's alarm from the alarms page](alarm-on-from-the-page.md) | side-quest | medium | built 2026-10-12 → [features/daily-alarms.md](../features/daily-alarms.md) |
| [Shuffle everything a channel or podcast has published](shuffle-a-whole-source.md) | queue/channel | medium | built 2026-10-12 → [features/shuffle-all.md](../features/shuffle-all.md) |
| [Music favourites saved to the YouTube Music account](account-backed-music-favourites.md) | music/account | medium | built 2026-10-14 → [features/youtube-music.md](../features/youtube-music.md), ADR 32 |
| [Playback findings from the 0.1.601 phone reports](playback-defects-0.1.601.md) | playback/downloads | high | four repairs and the local-podcast picture correction released in 0.1.603; APK verified and server findings #37–41 fixed; attempt 602 withdrawn; live CI remains red on streaming failures; boost discussion and buffering cause remain open |
| [Intelligent search ("the best soothing flamenco album")](ai-search.md) | search | — | to discuss with Dewi |
| [Search's video hits use the watch URL as their id; everything else uses the video id](search-video-hit-ids.md) | search | medium | done — fixed in 94463e75 (DB v26); the file said open until 2026-10-14 |
| [A premium ("triple-A") look and better recommendations](premium-ui-and-recommendations.md) | ui | — | to discuss with Dewi: what "triple A" means, which screens, what recommendations draw on |
| [Cut more sponsor segments with SponsorBlock](more-sponsorblock-cuts.md) | playback/downloads | medium | built 2026-10-07 (ADR 16): downloads keep segments, files on disk skip live from the stored list; old cut files left alone |
| [Switching audio to video and opening a channel feel slow](slow-switch-and-channel.md) | playback/channel | high | phone: audio copy → video 16.7 s, 85% extraction; fixes shipped (ADRs 11, 12): solver cache, expiry-aware resolve cache kept across restarts, look-ahead, V8 solver, shared HTTP pool, caption translations limited, account calls off the critical path; to measure on the phone |
| [The "ask YouTube directly" fallback serves TV URLs that 403](tv-direct-ask-urls-403.md) | playback | medium | cause fixed 2026-10-15 (ADR 49): the TV-scale timestamp, not a missing PO token (the 2026-10-08 diagnosis was wrong); the ladder is still checked before it replaces yt-dlp's stream |
| [Queue items seem to finish a few seconds early](queue-items-feel-early.md) | playback | medium | closed 2026-10-08: phone reports show skip-silence cutting ~1.1 s of trailing quiet; old sponsor-cut downloads end minutes early; Dewi chose to leave both |
| [Seamless playback across TV, laptop, browser and other devices](seamless-cross-device-playback.md) | playback/integration | high | parked 2026-10-08 until Dewi picks it up; priority — "cast, in the broad sense, to my TV" (Fire TV Stick; Chromecast casting only best-effort today) |
| [seek-before-account-resume](seek-before-account-resume.md) | playback | high | fixed 2026-10-05: a seek overrides the cached account figure before its first resume |
| [shared-title-stays-placeholder](shared-title-stays-placeholder.md) | queue/downloads | high | fixed 2026-10-05 → [shared-link metadata](../features/shared-link-metadata.md) |
| [audio-download-recorded-as-full](audio-download-recorded-as-full.md) | downloads | high | fixed 2026-10-01 for new downloads: the signed-in fallback recorded audio as a full copy, so VIDEO mode played no picture; downloads already mislabelled need re-downloading |
| [playback-service-foreground-start-refused](playback-service-foreground-start-refused.md) | playback | high | fixed 2026-10-01: Media3's late notification callback is wrapped, so a refused foreground start is logged rather than crashing (also the cause of a missed autoplay) |
| [stall-rescue-overrides-a-pause](stall-rescue-overrides-a-pause.md) | playback | medium | fixed 2026-10-02 (the 2026-10-01 fix was ineffective on real Media3): a pause during a rescue now holds |
| [exsurge-et-disce](exsurge-et-disce.md) | side-quest | medium | built 2026-10-01 → [features/exsurge-et-disce.md](../features/exsurge-et-disce.md); awaiting a real day on the phone |
| [exsurge-back-goes-to-totum](exsurge-back-goes-to-totum.md) | side-quest | low | built 2026-10-07: Back opens the player if an item is loaded, else Totum |
| [exsurge-go-scrolls-to-current-lesson](exsurge-go-scrolls-to-current-lesson.md) | side-quest | medium | built 2026-10-07: GO opens Loquax on Learn, scrolled to the current lesson and highlighted (Loquax ADR 19) |
| [exsurge-continue-video-test-fails-on-emulator](exsurge-continue-video-test-fails-on-emulator.md) | testing | low | state-dependent; the 18:4x recurrence was host load (a second emulator at ~10 cores); the podcast twin's CI failure was a test bug, fixed (2026-10-14) |
| [Music favourites polish — a cover for Liked songs, and Like on album track rows](music-favourites-polish.md) | music | low | done 2026-10-14; player Like merge open |
| [MultiSelectTest fails locally; the long-press never reaches the row](multiselect-test-fails-locally.md) | testing | medium | fixed 2026-11-06 (e295172f: press the row's start, not the follow mark at its centre); 12/12 three runs on totum-api35 2026-11-14 |
| [daily-alarms](daily-alarms.md) | side-quest | high | built 2026-10-07 → [features/daily-alarms](../features/daily-alarms.md); ships off, awaiting Dewi's first weekday |
| [exsurge-ideas](exsurge-ideas.md) | side-quest | low | proposed: 24 ideas waiting on keep / cut / later |
| [youtube-requires-attestation](youtube-requires-attestation.md) | playback | high | the ~1MB cap was the ANDROID/WEB endpoint, not attestation: SABR now resolves from the embedded player and streamed 4.2MB+ on device with no token (shipped 2026-09-07); the signed-in TV client is no longer refused (timestamp scale). Still open: quality tiers above what the embedded response offers, and seeking. Ordinary streaming WORKS via the yt-dlp fallback routes — the earlier "nothing un-downloaded streams" here was stale (corrected 2026-09-06; 1080p streamed on the emulator that morning) |
| [sabr-serves-nothing-for-some-videos](sabr-serves-nothing-for-some-videos.md) | playback | — | **reopened for a re-check 2026-10-14**: the same "SABR served nothing" failure is back on CI (3 of the last 8 red runs); closed 2026-09-25 as the ANDROID endpoint's ~60 s wall |
| [subtitles-fail-to-parse-over-sabr](subtitles-fail-to-parse-over-sabr.md) | playback | low | FIXED and confirmed in run 35529171153: asks=vtt, zero parse failures, and the loads verified to have actually run |
| [instrumented-tests-read-the-wrong-item](instrumented-tests-read-the-wrong-item.md) | testing | medium | done 2026-10-08: all fourteen converted tests pass on totum-api35; CI's live phase had been skipping (stale home-IP secret), now follows the home domain |
| [YouTube refuses subtitles with 429; the app hammered it and said nothing](subtitles-refused-429.md) | playback | high | back-off shipped 2026-10-14; on-screen message and a second caption source open |
| [The learned fresh-URL window aims at the earliest acceptance](young-url-window-aims-too-early.md) | playback | medium | fixed 2026-11-14 offline from the emulator numbers (aims past the latest refusal when acceptances are all earlier); phone start time not yet seen |
| [an-hour-long-item-stalls-early-in-ci](an-hour-long-item-stalls-early-in-ci.md) | playback | high | cause found 2026-10-14: one request opened at play start drips (280 KB in 21.9 s); re-ask fix pushed (ADR 33, 3aadcf7a on origin/main); no CI run confirmed to prove it yet |
| [nightly-ci-red-every-night](nightly-ci-red-every-night.md) | ci | high | four causes found and fixed 2026-11-27 (a test off the main thread, a share that opened the chooser, a Wi-Fi that never came back, a runner lost inside the home tunnel); fully green with the live phase running on 2026-11-28 (run 46083657361), after `wg-home` on the Pi was found attached to no network since the reboot and the shared-links test was brought in line with ADR 186 |
| [stalls-near-the-end-of-an-item](stalls-near-the-end-of-an-item.md) | playback | high | not seen since 0.1.477 (10 phone reports, mostly local files); cause not established; its detector cried wolf on every seek and is fixed |
| [Explore channel content](../features/channel-browse.md) | channel | high | shipped |
| [Views and dates everywhere](../features/upload-dates.md) | video/search/playback | high | shipped (incl. the video page, 2026-08-06) |
| [background-audio-listen-mode](background-audio-listen-mode.md) | playback | high | shipped |
| [fullscreen-video-stretch](fullscreen-video-stretch.md) | playback | high | shipped |
| [long-press-context-menu](long-press-context-menu.md) | ui | medium | shipped (all feeds; go-to-channel split out) |
| [go-to-channel-action](go-to-channel-action.md) | ui | medium | shipped |
| [url-share-target](url-share-target.md) | integration | medium | shipped |
| [play-history-screen](play-history-screen.md) | library | medium | shipped |
| [local-cross-pillar-playlists](local-cross-pillar-playlists.md) | library | high | shipped |
| [skip-silence-on-video](skip-silence-on-video.md) | playback | medium | superseded — video cuts samples, picture follows the sound |
| [queue-first-playback](queue-first-playback.md) | playback | high | shipped (incl. drag-reorder and Search taps through the queue); the file said "in-progress" until 2026-11-14 |
| [auto-download-queue](auto-download-queue.md) | downloads | high | shipped |
| [autoplay-next-guaranteed](autoplay-next-guaranteed.md) | playback | medium | shipped |
| [volume-boost-normalize](volume-boost-normalize.md) | playback | medium | shipped |
| [Picture subtitles on the TV](picture-subtitles-on-the-tv.md) | playback/casting | low | open 2026-12-24; the player says why there are none (ADR 191), burning in or reading them into text is not built |
| [subtitles-captions](subtitles-captions.md) | playback | medium | shipped (video and podcast transcripts); 2026-12-11 downloads keep captions and a second caption language built (ADR 232), device look owed |
| [youtube-progress-two-way-sync](youtube-progress-two-way-sync.md) | video | medium | **shipped** → [features/progress-sync.md](../features/progress-sync.md) |
| [ui-polish](ui-polish.md) | ui | medium | partly shipped — quality/speed overlay, mini player, motion, queue marker; the channel avatar on the go-to action and any wider sweep are open |
| [rebrand](rebrand.md) | branding | medium | shipped as **Totum** |
| [crash-reporting](crash-reporting.md) | infrastructure | high | shipped (verbose reports live on the Pi) |
| [row-status-indicators](row-status-indicators.md) | ui | high | shipped (real PlayState behind it) |
| [high-quality-playback-fix](high-quality-playback-fix.md) | video | high | shipped |
| [feature-gap-review](feature-gap-review.md) | planning | — | triaged 2026-07-27 — seven of nine "Agree" rows DONE; the played flag and private feeds carry no outcome |
| [channel-groups](channel-groups.md) | video | high | shipped |
| [watch-history-not-recorded](watch-history-not-recorded.md) | video | high | done — fixed by an authenticated player call carrying a current signatureTimestamp |
| [sabr-streaming](sabr-streaming.md) | video | medium | fallback + QuickJS shipped; the ~1MB wall fell 2026-09-07 (embedded endpoint); seeking still open |
| [feed-pagination](feed-pagination.md) | video | high | shipped — feeds, channel tabs AND search; playlist/related still page one |
| [queue-drag-reorder](queue-drag-reorder.md) | queue | high | shipped (auto-scroll); pickup + resilience open |
| [public-domain-film-tv](public-domain-film-tv.md) | search | medium | **shipped** → [features/torrents.md](../features/torrents.md) |
| [ai-examples-in-the-public-domain](ai-examples-in-the-public-domain.md) | tooling | low | open: the files that ask an AI move to films in the public domain, with dry runs before and after |
| [speaker-ids-from-a-setting](speaker-ids-from-a-setting.md) | tooling | low | open: the speaker ids come from a setting |
| [age-restricted-videos](age-restricted-videos.md) | video | high | shipped — age-restricted videos play on-device |
| [torrent-zero-config](torrent-zero-config.md) | torrent | high | **shipped** — host from a CI secret, sign-in one tap |
| [testing-depth](testing-depth.md) | tests | medium | refined 2026-10-14 — the scenario half happened under other names; four named gaps remain |
| [audio-video-switching](audio-video-switching.md) | playback | high | shipped (local-audio merge outstanding) |
| [notification-opens-app](notification-opens-app.md) | playback | high | shipped |
| [listen-mode-exit-ux](listen-mode-exit-ux.md) | playback | high | shipped |
| [library-downloads-podcast-only](library-downloads-podcast-only.md) | downloads | medium | done |
| [playback-does-not-resume-after-network-loss](playback-does-not-resume-after-network-loss.md) | playback | high | done — StreamRecovery waits for a validated network, then resumes |
| [download-races-playback](download-races-playback.md) | playback | high | done — downloads now yield to playback; the duplicate extraction itself remains |
| [listen-mode-saves-data](listen-mode-saves-data.md) | playback | medium | done — YouTube always did; torrents stream audio-only via the Pi |
| [downloaded-video-not-played-offline](downloaded-video-not-played-offline.md) | playback | high | fixed — one routing decision for both pillars |
| [members-only-downloads](members-only-downloads.md) | downloads | high | shipped — yt-dlp falls back to the app's own signed-in fetch |
| [torrents-through-the-unified-route](torrents-through-the-unified-route.md) | torrent | medium | answered + fixed; films no longer auto-fetched |
| [metered-audio-switch](metered-audio-switch.md) | playback | high | shipped — proven with the radios toggled |
| [prefetch-the-next-item](prefetch-the-next-item.md) | playback | medium | done — readiness and byte preload, Wi-Fi only |
| [skip-silence-smoothness](skip-silence-smoothness.md) | playback | high | superseded — it never cut anything; see features/skip-silence.md |
| [offline-queue-e2e](offline-queue-e2e.md) | tests | high | done — in CI, and it found a real bug |
| [buffering-defects-0.1.332](buffering-defects-0.1.332.md) | playback | high | all four fixed with tests |
| [settings-only-change-when-asked](settings-only-change-when-asked.md) | settings | high | done — speed, boost and brightness hold, incl. across a fullscreen toggle (fixed 2026-08-08) |
| [buffer-ahead-gauge](buffer-ahead-gauge.md) | playback | medium | shipped — seconds-ahead gauge on the scrub bar; flicker fixed 2026-09-26 |
| [tab-state-preservation](tab-state-preservation.md) | navigation | high | shipped |
| [diagnostics-triage-state](diagnostics-triage-state.md) | diagnostics | high | shipped |
| [a-recovery-resumes-the-next-item-at-the-last-items-position](a-recovery-resumes-the-next-item-at-the-last-items-position.md) | playback | high | fixed 2026-09-06 — StreamRecovery drops stale failures |
| [outbound-progress-sync-is-dead](outbound-progress-sync-is-dead.md) | video | **critical** | **fixed 2026-09-20** — not a regression: three untrackable videos at the head of the outbox blocked 120 sendable ones, every pass |
| [the-next-video-does-not-play-offline](the-next-video-does-not-play-offline.md) | playback | high | fixed 2026-09-06 — resume no longer waits on the account offline |
| [a-share-replays-after-the-process-is-killed](a-share-replays-after-the-process-is-killed.md) | share | high | fixed 2026-09-23 — decided by how Android delivered the intent (Recents flag / saved state); the 0.1.346 mark never reached the task's copy |
| [a-shared-link-that-cannot-resolve-vanishes](a-shared-link-that-cannot-resolve-vanishes.md) | share | medium | fixed 2026-09-06 — queued by its id, resolved when it plays; the row now learns its title and date on resolution |
| [queue-rows-without-a-date](queue-rows-without-a-date.md) | ui/queue | medium | fixed 2026-09-06 — anchored instants rendered against a ticking clock; shared rows learn their facts |

All backlog items are Dewi requests. `refining` = spec written, decisions still open;
`ready` = decisions made, implementation waits for Dewi's explicit go (his standing
instruction on the queue/download/autoplay/volume group: refine first, implement on
command).
- [The signed-in TV client's /player is refused](tv-client-player-is-refused.md) — **fixed 2026-09-06**: the TV client wants `signatureTimestamp` 20697001, not the script's 20697; found by capturing SmartTube on the emulator
- [SABR cannot play a live stream without its initialization segment](sabr-live-needs-an-init-segment.md) — SABR fetches live fine (820KB kept in one fetch) and the player never becomes ready; the init data is on the wire in a part we discard
- [SABR is capped at ~1MB per format](sabr-stops-at-one-megabyte.md) — **ANSWERED 2026-09-07**: the cap belonged to the ANDROID/WEB endpoint; sessions now come from the embedded player and stream past it on device
- [A resend is read as an empty answer and answered with a 30-second skip](a-resend-becomes-a-thirty-second-skip.md) — fixed 2026-11-14: a resend of our own format is re-asked at the same time, within a budget; ranges now logged; not yet re-soaked
- [Move SABR onto a Media3 ChunkSource](sabr-as-a-chunk-source.md) — designed. The proper fix for seeking AND the only route to adaptive quality, which is structurally unreachable under a progressive source (proven against the media3 1.10.1 jars)
- [SABR cannot be opened part-way through](sabr-cannot-seek.md) — a cold jump IS served on the embedded endpoint (2026-09-07, an hour in, 500KB a fetch); what is left is ours: a byte-addressed reader cannot consume a time-addressed answer — the ChunkSource redesign
- [The signed-in TV /player answers UNPLAYABLE](signed-in-player-is-unplayable.md) — **fixed 2026-09-06**, it was the stamp's scale; age-restricted fallback re-measured working
| [Upgrading a download keeps the old copy until the new one lands](download-upgrade-keeps-the-old-copy.md) | downloads | medium | ✅ done 2026-10-23 |
| [The preloader's held copy should carry the next item's caption files](preload-keeps-captions.md) | playback | low | ✅ done 2026-10-23 (ADR 78) |
| ["Now playing" drifted after quick skips](now-playing-drifts-after-quick-skips.md) | queue | high | done 2026-10-23 (QueueSkips) |
| [Watch from the phone on the PC display](pc-display-receiver.md) | casting | high | ✅ built 2026-10-23 (ADR 81): a page the phone serves, found through the Pi bookmark |
| [A live strip on every tab while something long runs](progress-strip-for-long-operations.md) | ui | high | ⏳ seam + strip built 2026-10-23 (ADR 82); pages, torrents, batches to move on |
| [ExsurgeTakeoverFlowTest's paused-podcast case fails now and then on CI](exsurge-continue-podcast-test-flaky.md) | exsurge | medium | fixed 2026-10-29 (82b7fc38: the check was strict to the millisecond, Media3 reports a few ms back on resume); 3/3 on totum-api35 2026-11-14; whether a run leaves Exsurge enabled still open |
| [In Listen mode, offer the picture](listen-mode-offers-the-picture.md) | playback | high | done 2026-10-23 (ADR 84) |
| [Everything Totum runs on the Pi lives in this repo](totum-backend-in-this-repo.md) | pi/infra | medium | done 2026-10-23 (ADR 85) |
| [Does HDR content cast properly?](hdr-casting.md) | casting | medium | open — raised 2026-10-31 to discuss; no facts gathered yet |
| [Boost by speech: measure (and maybe lift) only detected speech](speech-gated-boost.md) | playback | medium | done 2026-12-29: tried and taken out (ADR 335) |
| [A model subscription of Dewi's own for the Pi, and a weekly value check](pi-model-subscription.md) | pi/infra | medium | to discuss 2026-11-01 |
| [The place is told late after some cut pauses](the-place-is-told-late-after-a-cut-pause.md) | playback | medium | open 2026-12-29 (cause found by reading, not proven by a test; no change yet) |
| [The engine loses the page of a new tab now and then](the-engine-loses-the-page-of-a-new-tab.md) | app | low | open 2026-12-30 (the tab asks once more by itself; the cause is a guess) |
| [The Android 16 emulator freezes now and then in the browser's tests](the-android-16-emulator-freezes-in-the-browser-tests.md) | ci | low | open 2026-12-29 (seen twice, in two tests; the cause is a guess) |
| [Media3 1.11 plays the silence at the end of an item](media3-1-11-trailing-silence.md) | playback | medium | fixed 2026-12-24: our players keep the fixed 10 ms work loop; soaked 2026-12-25, nothing worse (only a check by Dewi on the phone is still owed) |
| [What the next library batch should take along](next-library-batch.md) | ci | low | open 2026-12-25: two CI runners, both Aerarium's, still on Ubuntu 24.04 |
| [A TV that drops out during the hand-over loses the chosen item without a word](a-tv-that-drops-out-during-the-hand-over-loses-the-item.md) | casting | low | open 2026-12-26 |
| [An item that waits while a PIN is typed is not on the card, and Cancel does not reach it](an-item-that-waits-for-a-pin-is-not-on-the-card.md) | casting | medium | done 2026-12-26, with Totum TV |
| [An item chosen for a TV just as that TV answers a tap without one may stay silent](an-item-chosen-just-as-its-tv-answers-an-empty-tap.md) | casting | low | open 2026-12-26 |
| [The card does not name the app that answers on the device, or its version](the-card-does-not-name-the-app-on-the-device.md) | casting | low | open 2026-12-26 |
| [When a browser page cannot play an item sent by the Pi, its own reason is not on the card](the-reason-of-a-browser-page-is-not-on-the-card.md) | casting | low | open 2026-12-26 |
| [A DLNA TV that still loads an item is told as playing it](a-dlna-tv-that-still-loads-is-told-as-playing.md) | casting | medium | open 2026-12-26 |
| [A film in pieces with no index starts slowly on Kodi for Android](a-film-in-pieces-with-no-index-starts-slowly-on-kodi.md) | casting | low | open 2026-12-26 |
| [🪜 Anything plays anywhere, what is left](anything-plays-anywhere-what-is-left.md) | casting | high | open 2026-12-28 (the ladder, every sound, live, the converted picture, photos and subtitles are built, ADR 323; what a phone cannot decode is next) |
| [The receiver bench does not see a small slide after a jump](the-bench-does-not-see-a-small-slide-after-a-jump.md) | casting | low | open 2026-12-26 |
| [Cancelling Kid TV while it starts leaves the TV connected](cancelling-kid-tv-leaves-the-tv-connected.md) | casting | medium | open 2026-12-25; waits until somebody can try it on a TV |
| [A device that says place 0 as an item ends takes the item's real place away](letting-go-as-a-film-ends-starts-it-again.md) | casting | medium | done 2026-12-28 (ADR 201 amended; not seen on a real TV) |
| [Small things on the alarms, work apps and phone use pages](small-things-on-the-alarms-and-work-apps-pages.md) | side-quest | low | done 2026-12-26 (ADR 23 amended) |
| [Quick alarm from the alarm notification, with saved presets](quick-alarm-presets.md) | side-quest | high | built 2026-10-30 (ADR 99), awaiting Dewi on the phone |
| [PO token minting works; it has not lifted the ceiling](po-token-minting.md) | playback | — | superseded 2026-09-06 — the ceiling was the request shape, not attestation; no PO token is minted in the app and none is needed (corrected 2026-11-14) |
| [Switch the video track off while no picture is on screen](picture-off-screen-video-track.md) | playback | low | built 2026-12-11 (wave E pack M, ADR 204 amendment); battery saving and the on-device re-sync not measured |
- [🔈 A second queue on the Pi's speakers](speaker-queues.md) — superseded 2026-11-07: folded into `TargetDeck` (ADR 152, [the Pi playing everywhere](pi-plays-everywhere.md)); `TargetDeckSpeakerTest` covers it
- [🏠 Move or copy a phone download to home](move-to-home.md) — done 2026-11-01 (ADRs 110, 111)
- [✨ Ask about anything, as a chat that knows your taste](ask-everything.md) — done 2026-11-01 (ADR 109; chats kept across restarts the same day)
- [📺 Totum TV is found, and opens, while something else is on the TV](totum-tv-found-while-something-else-is-open.md) — done 2026-12-26, not tried on a real TV yet (ADR 297)
- [🖼️ Photos on every nearby device, Totum TV first, and the album picture with a song](totum-tv-photos-and-album-pictures.md) — open, the first pull request after Totum TV (ADR 297)
- [📺 A far Totum TV plays its own queue from the Pi](a-far-totum-tv-plays-from-the-pi.md) — open: the gate and the Pi's part run, no phone can let a TV in yet (ADR 332)
- [📺 Totum TV decodes for itself, and says what it can](totum-tv-decodes-for-itself.md) — open: written, to try on a real TV (ADR 324)
- [📺 Totum TV receives more from other apps](totum-tv-receives-more-from-other-apps.md) — open: other people's apps to try, photos, no gaps (ADR 315)
- [📌 The clock's padlock can also keep Totum open](clock-lock-can-also-keep-the-app-open.md) — open (ADR 337)
- [📺 The big timer on Totum TV](clock-on-totum-tv.md) — open (ADR 337)
- [🗓️ What is new, summed up for each week](whats-new-by-the-week.md) — open (ADR 356)
