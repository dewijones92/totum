---
title: Architecture decision records
kind: index
updated: 2026-12-30
---

# Architecture decision records

One file per decision: `NNNN-short-title.md`, with status, date, context, decision and
consequences (the same shape as Loquax's `docs/adr/`). **Create, update or supersede the relevant
ADR in the same change as the code** (see `CLAUDE.md`, "Docs are part of done"). A superseded ADR stays, with
its status changed to `superseded by NNNN`, so the history of why still reads end to end.

Decisions made before 2026-10-01 live only in the Decisions table, which is
[`docs/decisions.md`](../decisions.md) (it was in `CLAUDE.md` until 2026-11-28, ADR 199). That table
remains the one-line summary of every standing decision; a row whose decision has an ADR links to it.

| # | Decision | Status |
|---|---|---|
| 1 | [Record decisions as ADRs](0001-record-decisions-as-adrs.md) | Accepted |
| 2 | [Exsurge et Disce is a side-quest module: a pure brain plus Android adapters](0002-exsurge-side-quest-module.md) | Accepted |
| 3 | [Exsurge's voice is an alarm, not media](0003-exsurge-voice-is-not-media.md) | Accepted |
| 4 | [Playback gets setPlaying and an interruption that resumes only what it paused; Continue Totum explicitly resumes during a walking break](0004-playback-set-playing-and-interruption.md) | Accepted |
| 5 | [Exsurge wakes with exact alarms, and a health foreground service holds the step counter](0005-exsurge-alarms-and-the-sticky-banner.md) | Accepted |
| 6 | [The takeover uses a full-screen intent, plus "display over other apps" when granted](0006-exsurge-takeover-over-other-apps.md) | Accepted |
| 7 | [Exsurge's tests run only when its area changes](0007-exsurge-tests-run-only-when-touched.md) | Accepted |
| 8 | [An unproven break earns no laurel](0008-an-unproven-break-earns-no-laurel.md) | Accepted |
| 9 | [Video fullscreen follows phone rotation; the button locks landscape](0009-rotation-follows-video-fullscreen.md) | Accepted |
| 10 | [The Exsurge break length is chosen at the summons and fixed for that break](0010-break-length-is-chosen-at-the-summons.md) | Accepted |
| 11 | [Switching to video is made fast by caching and readying, not by changing the extractor](0011-make-switching-to-video-fast.md) | Accepted |
| 12 | [YouTube's JS challenge is solved in Android's V8, with the player kept loaded](0012-solve-youtube-challenges-in-v8.md) | Accepted |
| 13 | [A fresh YouTube URL is waited for, a preloaded source is played, and a copy on disk is used first](0013-playback-start-young-urls-held-bytes-and-copies.md) | Accepted |
| 14 | [The playback service stays in the foreground for two hours after playback stops](0014-playback-service-stays-foreground-after-a-pause.md) | Accepted |
| 15 | [The Exsurge banner is an Android 16 Live Update, so it shows on the lock screen](0015-exsurge-banner-is-a-live-update.md) | Accepted |
| 16 | [Downloads keep their sponsor segments; playback skips them live from the latest list](0016-downloads-keep-sponsor-segments.md) | Accepted |
| 17 | [A reminder kit shared by the side quests](0017-reminder-kit-shared-by-side-quests.md) | Accepted |
| 18 | [Daily alarms — asked each morning, rung by Totum itself](0018-daily-alarms.md) | Accepted |
| 19 | [The Videos feed is hidden until asked, and hides again when you leave the tab](0019-videos-hidden-until-asked.md) | Accepted |
| 20 | [Gapless queue — the player holds the next item, and the queue adopts the crossover](0020-gapless-queue-the-player-holds-the-next-item.md) | Accepted |
| 21 | [Daily alarms are shown on one pinned board, soonest first](0021-alarm-board.md) | Accepted |
| 22 | [Every row says whether you follow its channel or show, and the mark subscribes](0022-every-row-says-whether-you-follow-its-source.md) | Accepted |
| 23 | [The Exsurge banner and the alarm board alert silently, so they show on every lock screen, and the board is always pinned](0023-pinned-notifications-alert-silently.md) | Accepted |
| 24 | [A Music tab takes Search's place in the bar; search is an action in every header](0024-music-tab-and-search-in-every-header.md) | Accepted |
| 25 | [Music plays as sound unless you ask for the picture](0025-music-plays-as-sound.md) | Accepted |
| 26 | [Albums, artists and your library come from YouTube Music; Play inserts after what is playing](0026-albums-artists-and-the-youtube-music-library.md) | Accepted |
| 27 | [Radio tops itself up; repeat and shuffle are queue features, for both pillars](0027-radio-repeat-and-shuffle-are-queue-features.md) | Accepted |
| 28 | [Anything can be pinned; a pin plays at once, from the app or the home screen](0028-pins-and-home-screen-shortcuts.md) | Accepted |
| 29 | [An out-of-date build says so on every tab](0029-an-out-of-date-build-says-so-on-every-tab.md) | Accepted |
| 30 | [Shuffle all walks every page of a source into one queue group](0030-shuffle-all-walks-every-page-into-one-queue-group.md) | Accepted |
| 31 | [Downloads suggest groups to delete, reviewed before anything goes](0031-downloads-suggest-groups-to-delete.md) | Accepted |
| 32 | [Music favourites live on the YouTube Music account, and a change counts only once the account shows it](0032-music-favourites-live-on-the-account.md) | Accepted |
| 33 | [A range that drips is asked for again from the byte it reached](0033-a-dripping-range-is-asked-for-again.md) | Accepted |
| 34 | [The side quests look Roman and bold, with laurel gold that only they use](0034-the-side-quests-look-roman-and-bold.md) | Accepted |
| 35 | [An "Even out" boost rides the level passage by passage](0035-even-out-rides-the-level.md) | Accepted |
| 36 | [Recent actions come back as a Recently row and app-icon shortcuts](0036-recent-actions-come-back.md) | Accepted |
| 37 | [Exsurge nudges when the phone has lain flat while it is off](0037-exsurge-nudges-a-flat-phone.md) | Accepted |
| 38 | [Exsurge switched off comes back on when the next active day starts](0038-exsurge-off-means-off-for-today.md) | Superseded by 71 |
| 39 | [The floor is Android 13 (minSdk 33), so Totum runs on a Pixel 4a](0039-minsdk-33-for-the-pixel-4a.md) | Accepted |
| 40 | [The queue drags with the Reorderable library, and a group moves as one block](0040-the-queue-drags-by-real-positions.md) | Accepted |
| 41 | [Renovate runs at weekends, merges only its own green PRs, and Media3 waits for a soak](0041-renovate-runs-at-weekends-and-media3-waits-for-a-soak.md) | Accepted |
| 42 | [One tap switches between music and talk, within the queue](0042-one-tap-switches-between-music-and-talk.md) | Accepted |
| 43 | [Every state string starts with an emoji, and nothing spoken carries one](0043-every-state-string-starts-with-an-emoji.md) | Accepted |
| 44 | [Stats are an append-only event log, aggregated when the page opens](0044-stats-are-an-append-only-event-log.md) | Accepted |
| 45 | [A group asks before it downloads](0045-a-group-asks-before-it-downloads.md) | Accepted |
| 46 | [A shuffle can start each item at a random point](0046-a-shuffle-can-start-each-item-at-a-random-point.md) | Accepted |
| 47 | [Next and previous in the queue, everywhere the player is](0047-next-and-previous-everywhere.md) | Accepted |
| 48 | [The video page goes black when left alone](0048-the-video-page-goes-black-when-left-alone.md) | Accepted |
| 49 | [Signed-in TV links are served when the request is SmartTube's](0049-signed-in-tv-links-are-served.md) | Accepted |
| 50 | [Signed in, the account answers first and yt-dlp is the backup](0050-signed-in-first-yt-dlp-as-backup.md) | Accepted |
| 51 | [A polite YouTube client](0051-a-polite-youtube-client.md) | Accepted |
| 52 | [Blocked videos download with picture, through the signed-in path](0052-blocked-videos-download-with-picture.md) | Accepted |
| 53 | [Google Drive backup through the system picker, merged on restore](0053-google-drive-backup.md) | Accepted, amended 2026-11-06 (side quests, recorder) and 2026-12-17 (every setting decided: 12 more in, two secrets and SABR out) and 2026-12-24 (the newest place wins; ADR 277: a failed restore writes nothing) and 2026-12-25 (listening alone waits up to 30 min; what a backup or a restore still lost, the speed among it) |
| 54 | [The side-quest cards sit at the top and pop down on events](0054-side-quest-cards-sit-at-the-top-and-pop-on-events.md) | Accepted |
| 55 | [Every collection tile has a long-press menu](0055-every-collection-tile-has-a-long-press-menu.md) | Accepted |
| 56 | [Player tabs, and Explore mode](0056-player-tabs-and-explore-mode.md) | Accepted |
| 57 | [Rewind on resume, and skipping each show's intro and outro](0057-rewind-on-resume-and-per-show-intro-outro.md) | Accepted |
| 58 | [A silent tail ends the item, and end cards are skipped by default](0058-a-silent-tail-ends-the-item.md) | Accepted |
| 59 | [New uploads flow into their shuffled group, or into an inbox](0059-new-uploads-flow-into-shuffled-groups-and-an-inbox.md) | Accepted, amended 2026-12-25 (ADR 280) |
| 60 | [A transcript tab, for videos and podcasts](0060-a-transcript-tab.md) | Accepted |
| 61 | [The UI does no work per playback tick](0061-the-ui-does-no-work-per-playback-tick.md) | Accepted |
| 62 | [The quick controls sit under the title](0062-the-quick-controls-sit-under-the-title.md) | Accepted |
| 63 | [The queue says whose each run is, and which group is playing](0063-the-queue-says-whose-each-run-is.md) | Accepted |
| 64 | [Auto-play stays in music or in talk](0064-auto-play-stays-in-music-or-talk.md) | Accepted |
| 65 | [The player says everything about the item](0065-the-player-says-everything-about-the-item.md) | Accepted |
| 66 | [One sort and filter menu everywhere; a queue sort changes the play order](0066-one-sort-and-filter-menu-everywhere.md) | Accepted |
| 67 | [The player's title has the whole width; the menu and Cast are in the top bar](0067-the-title-has-the-whole-width.md) | Accepted |
| 68 | [Casting plays a stream the phone serves, with Totum's own audio and the original video packets](0068-cast-a-stream-the-phone-serves.md) | Accepted, amended 2026-12-25 (a film of more than 2 GB with its index last) |
| 69 | [Live streams play a manifest Totum builds from the live head](0069-live-streams-play-a-manifest-totum-builds.md) | Accepted |
| 70 | [Listen and Watch follow the picture, not the pillar](0070-listen-and-watch-follow-the-picture-not-the-pillar.md) | Accepted |
| 71 | [Exsurge switched off stays off, and reminds once a day](0071-exsurge-off-stays-off-and-reminds-once-a-day.md) | Accepted |
| 72 | [A playback cache under every stream](0072-a-playback-cache-under-every-stream.md) | Accepted |
| 73 | [The Library is a hub, and downloads have their own page](0073-the-library-is-a-hub-and-downloads-have-their-own-page.md) | Accepted |
| 74 | [The queue passes over finished talk when it moves on](0074-the-queue-passes-over-finished-talk.md) | Accepted |
| 75 | [A locked download is kept until it is unlocked](0075-a-locked-download-is-kept-until-unlocked.md) | Accepted |
| 76 | [Kid lock pins the app to a bare full-screen video](0076-kid-lock-pins-the-app-to-a-bare-video.md) | Accepted |
| 77 | [A download asks sound or video, and which quality](0077-a-download-asks-sound-or-video-and-quality.md) | Accepted |
| 78 | [Captions are on in English, off is for one item, and a file's own tracks are offered](0078-captions-are-on-in-english-and-off-is-for-one-item.md) | Partly superseded by 123 |
| 79 | [A star for anything, kept here, and a Like on YouTube for YouTube items](0079-a-star-for-anything-likes-youtube-items.md) | Accepted |
| 80 | [Choose episodes to download, and an interrupted download starts again by itself](0080-choose-episodes-to-download-and-resume-interrupted-ones.md) | Accepted |
| 81 | [The PC screen is a page the phone serves, found through a Pi bookmark](0081-the-pc-screen-is-a-page-the-phone-serves.md) | Accepted |
| 82 | [Every async operation shows itself, and an artist's shuffle plays at once](0082-every-async-operation-shows-itself.md) | Accepted |
| 83 | [Every search box offers its recent searches](0083-every-search-box-offers-its-recent-searches.md) | Accepted |
| 84 | [Listen mode offers the picture when you start something that has one](0084-listen-offers-the-picture-when-you-start-it.md) | Accepted |
| 85 | [The Pi back end lives in this repo](0085-the-pi-back-end-lives-in-this-repo.md) | Accepted |
| 86 | [Torrentio is searched beside Prowlarr](0086-torrentio-beside-prowlarr.md) | Accepted |
| 87 | [MP3 in an AVI is cut into whole frames before the decoder](0087-mp3-in-an-avi-is-cut-into-whole-frames.md) | Accepted |
| 88 | [A page opened over a list keeps the list's place](0088-a-page-opened-over-a-list-keeps-its-place.md) | Accepted |
| 89 | [A torrent result without a magnet is resolved when it is chosen](0089-a-result-without-a-magnet-is-resolved-when-chosen.md) | Accepted |
| 90 | [Each device has its own home-server token, and no link carries one](0090-a-token-per-device-and-none-in-links.md) | Accepted |
| 91 | [A one-off alarm is a daily alarm with a date](0091-a-one-off-alarm-is-a-daily-alarm-with-a-date.md) | Accepted |
| 92 | [A reminder is a daily alarm that nags, and every time is one tap away](0092-a-reminder-is-a-daily-alarm-that-nags-and-every-time-is-one-tap.md) | Accepted |
| 93 | [The private area opens the PC screen, and Watch here takes over](0093-the-private-area-opens-the-pc-screen-and-watch-here-takes-over.md) | Accepted |
| 94 | [A group's dates come from the channel feed, then each video's own publish day](0094-a-groups-dates-come-from-the-feed-then-each-videos-own-day.md) | Accepted |
| 95 | [Groups say what's new, notify each new video, and live in the Library](0095-groups-say-whats-new-and-live-in-the-library.md) | Accepted |
| 96 | [A group asks the account how far each of its videos was watched](0096-a-group-asks-the-account-how-far-each-video-was-watched.md) | Accepted |
| 97 | [The subscriptions feed is the All tab's date grid, paged by its own token](0097-the-subscriptions-feed-is-the-all-tabs-date-grid.md) | Accepted |
| 98 | [A feed never moves the rows already loaded](0098-a-feed-never-moves-rows-already-loaded.md) | Accepted |
| 99 | [A quick alarm from the alarm notification, with saved presets](0099-a-quick-alarm-from-the-alarm-notification.md) | Accepted |
| 100 | [A stalled main thread logs where it was](0100-a-stalled-main-thread-logs-where-it-was.md) | Accepted |
| 101 | [Torrent results carry trust badges](0101-torrent-results-carry-trust-badges.md) | Accepted |
| 102 | [Torrent results say what you have watched, and a tap resumes](0102-torrent-results-say-what-you-have-watched.md) | Accepted |
| 103 | [A stalled torrent holds its place, and downloads retry themselves](0103-a-torrent-holds-its-place-and-downloads-retry-themselves.md) | Accepted |
| 104 | [Downloads in three sections, and a notification per running download](0104-downloads-in-three-sections-and-a-notification-per-download.md) | Accepted |
| 105 | [Audiobooks are Internet Archive items played as podcast feeds, and torrents in the audiobook category](0105-audiobooks-are-books-from-the-archive-and-torrents.md) | Accepted |
| 106 | [A torrent wears its poster, from its site or its IMDb id](0106-a-torrent-wears-its-poster.md) | Accepted |
| 107 | [A tab says what is new since you last looked at it](0107-a-tab-says-what-is-new-since-you-looked.md) | Accepted |
| 108 | [Consistent everywhere, with its exceptions recorded](0108-consistent-everywhere-and-its-recorded-exceptions.md) | Accepted |
| 109 | [✨ Ask: Haiku picks what, the app finds and ranks which copy](0109-ask-haiku-picks-what-the-app-finds-and-ranks-which-copy.md) | Accepted |
| 110 | [Downloads at home: the Pi fetches with the app's own code](0110-downloads-at-home-the-pi-fetches-with-the-apps-own-code.md) | Accepted |
| 111 | [Finished torrents at home are filed into Jellyfin by Haiku](0111-finished-torrents-at-home-are-filed-into-jellyfin.md) | Accepted, amended 2026-12-25 (ADR 280; a film filed where an older one was) |
| 112 | [The boost is at full loudness at once, not after it has caught up](0112-the-boost-is-at-full-loudness-at-once.md) | Accepted |
| 113 | [An AI service on the Pi, and health the Pi judges](0113-an-ai-service-on-the-pi-and-health-the-pi-judges.md) | Accepted, amended 2026-12-25 (`ai-serve` has a log; neither service logs what was asked or answered) |
| 114 | [Back and forward through what played](0114-back-and-forward-through-what-played.md) | Accepted |
| 115 | [The boost can listen for speech, two ways, each with feedback](0115-the-boost-can-listen-for-speech.md) | Superseded by 335 |
| 116 | [A speaker's queue plays on the Pi, on the shared queue model](0116-speaker-queues-play-on-the-pi.md) | Accepted |
| 117 | [A restarted clock can run for its own length, for that sitting only](0117-a-restarted-clock-can-run-for-its-own-length.md) | Accepted |
| 118 | [Every new-content notification can be switched off, per group and per kind](0118-every-new-content-notification-can-be-switched-off.md) | Accepted |
| 119 | [The cast and sound code lives in two JVM modules the Pi shares](0119-cast-and-sound-code-shared-with-the-pi.md) | Accepted |
| 120 | [A flight recorder, and a reason for every pause and cast drop](0120-a-flight-recorder-and-reasons-for-every-pause.md) | Accepted |
| 121 | [The AI service decides each caller's tools](0121-the-ai-service-decides-each-callers-tools.md) | Accepted |
| 122 | [A cast sends the best picture the target can show, and steps down itself](0122-a-cast-sends-the-best-rung-and-steps-down-itself.md) | Accepted |
| 123 | [Subtitles off stays off until turned on](0123-subtitles-off-stays-off.md) | Accepted |
| 124 | [Work apps are snoozed outside work hours, by a notification listener](0124-work-apps-are-snoozed-outside-work-hours.md) | Accepted, amended 2026-11-06 (groups, change notifications) |
| 125 | [Modes that are quietly on are one flow](0125-active-modes-are-one-flow.md) | Accepted |
| 126 | [A move to the Pi sends the file, and every download says what moves where](0126-a-move-to-the-pi-sends-the-file-and-every-download-says-where.md) | Accepted |
| 127 | [Downloads honour the phone's decoders, and every quality names its codec](0127-downloads-honour-the-phones-decoders-and-qualities-name-their-codec.md) | Accepted |
| 128 | [Undo, already-queued prompts and not-for-me share one snackbar and one queue seam](0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md) | Accepted |
| 129 | [Periodic jobs remember their last run, and mobile data is counted from the app's own byte counters](0129-periodic-jobs-remember-their-last-run-and-data-is-counted-from-the-uid.md) | Accepted |
| 130 | [The banner can install the update, and the first launch after one says what changed](0130-update-from-the-banner-and-say-whats-new.md) | Accepted |
| 131 | [A play carries its reason, and the notification says what is next](0131-a-play-carries-its-reason-and-the-notification-says-whats-next.md) | Accepted |
| 132 | [The live tag is read from one registry and kept true](0132-the-live-tag-is-read-from-one-registry-and-kept-true.md) | Accepted |
| 133 | [Bedtime arms the one sleep timer, and every sleep timer fades out](0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md) | Accepted |
| 134 | [Share and copy link are on every item menu, and a group shares its titles](0134-share-and-copy-link-are-on-every-item-menu.md) | Accepted |
| 135 | [Totum records the screen, with voice, a face bubble and shown taps](0135-totum-records-the-screen-with-voice-face-and-taps.md) | Accepted |
| 136 | [Offline playable is whatever routeNow plays from the device](0136-offline-playable-is-whatever-routenow-plays-from-the-device.md) | Accepted |
| 137 | [Carry on is play history joined to progress](0137-carry-on-is-play-history-joined-to-progress.md) | Accepted |
| 138 | [A queue group says how long is left, at the speed it will play](0138-a-queue-group-says-how-long-is-left-at-the-speed-it-will-play.md) | Accepted |
| 139 | [The decoder and the screen are told the frame rate](0139-the-decoder-and-the-screen-are-told-the-frame-rate.md) | Accepted |
| 140 | [Ask answers about your own app with jq only, and keeps the data away from the web](0140-ask-answers-about-your-own-app-with-jq-only.md) | Accepted |
| 141 | [A spoiler shield hides results in titles, pictures and lengths, through one title seam](0141-a-spoiler-shield-hides-results-in-titles-pictures-and-lengths.md) | Accepted |
| 142 | [TL;DR, chapters and ask about this video are one transcript digest](0142-tl-dr-chapters-and-ask-about-this-video-are-one-transcript-digest.md) | Accepted, amended 2026-12-25 (ADR 280) |
| 143 | [🤖 For you and the 🌅 morning digest are one morning job](0143-for-you-and-the-morning-digest-are-one-morning-job.md) | Accepted, amended 2026-12-25 (ADR 280) |
| 146 | [GPL-3.0, and reports go to the Pi only from a phone signed in to the home server](0146-gpl-3-and-reports-go-to-the-pi-only-when-signed-in.md) | Accepted |
| 147 | [The sponsor link is one build value, and the button is hidden while it is empty](0147-the-sponsor-link-is-one-build-value-and-hidden-when-empty.md) | Accepted |
| 148 | [Kid TV: one tap casts a pinned playlist to a chosen TV in kid mode, and the phone stays free](0148-kid-tv-is-kid-mode-on-the-tv-and-a-pinned-playlist.md) | Accepted |
| 149 | [Trip mode fills the phone over Wi-Fi through the existing download paths](0149-trip-mode-fills-the-phone-through-the-existing-download-paths.md) | Accepted |
| 152 | [A target is anything the Pi plays to, and each has its own queue](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md) | Accepted |
| 153 | [The Pi runs the phone's sound processing](0153-the-pi-runs-the-phones-sound-processing.md) | Accepted |
| 154 | [Jellyfin is browsed and streamed through the Pi, with the key kept there](0154-jellyfin-is-browsed-and-streamed-through-the-pi.md) | Accepted |
| 155 | [A target repeats, plays sound files on the Pi, and says why it could not play](0155-a-target-repeats-plays-files-on-the-pi-and-says-why-it-could-not-play.md) | Accepted |
| 156 | [One casting brain, the Pi casts with the phone's own code](0156-one-casting-brain-the-pi-casts-with-the-phones-own-code.md) | Accepted |
| 157 | [A player error with no recovery tells the user why, and offers Listen when the picture is the problem](0157-a-player-error-with-no-recovery-tells-the-user-and-offers-listen.md) | Accepted, in part superseded by 327 |
| 158 | [Targets, end-of-batch fixes: loops, ids, a loopback listener, slow answers, a TV that is switched off, resume, structured problems](0158-targets-end-of-batch-fixes.md) | Accepted |
| 159 | [A crash screen for everyone, reports to the Pi as a setting, and a state dump with every report](0159-a-crash-screen-and-a-state-dump-for-every-report.md) | Accepted |
| 160 | [Phone use is read from Android's own history, and the unlock nudge only asks](0160-phone-use-is-read-from-androids-own-history-and-the-nudge-only-asks.md) | Accepted |
| 161 | [The screen stays on for a video playing, and for a paused full-screen video only while charging](0161-the-screen-stays-on-for-a-video-and-for-a-paused-one-on-the-charger.md) | Accepted |
| 162 | [Exsurge keeps a durable history of its settings changes](0162-exsurge-keeps-a-durable-history-of-its-settings-changes.md) | Accepted |
| 163 | [A long silence cut on a video is paid out in short clock jumps](0163-a-long-silence-cut-on-a-video-is-paid-out-in-short-clock-jumps.md) | Accepted |
| 164 | [Casting fixes from the diagnostics of 7 to 11 November](0164-casting-fixes-from-the-diagnostics-of-7-to-11-november.md) | Accepted |
| 165 | [A speaker can be kept awake by the Pi, and its volume slider is the speaker's own](0165-a-speaker-is-kept-awake-and-has-one-volume-its-own.md) | Accepted |
| 166 | [The sleep timer fades by how loud it sounds, on the phone and on a Pi target](0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md) | Accepted |
| 167 | [Discover, a bolder radio that walks YouTube Music's related-artist graph](0167-discover-a-bolder-radio-that-walks-the-related-artist-graph.md) | Accepted |
| 168 | [Home torrents hold together: retries are shown, the phone's address is kept, a film is its main file, a late-Tracks MKV is remuxed](0168-home-torrents-hold-together-retries-shown-main-file-first-and-a-fixed-remux.md) | Accepted |
| 169 | [Play on… is one choice that remembers the last device, offered everywhere, with home devices always listed](0169-play-on-is-a-choice-that-remembers-the-last-device.md) | Accepted |
| 170 | [A browser is a target the Pi plays to, found by opening the Pi's address; Play on… says how a device comes on](0170-a-browser-is-a-target-the-pi-plays-to-found-by-opening-its-address.md) | Accepted |
| 171 | [Metadata repair runs off the main thread, asks once per torrent, works in batches, and both it and the spoiler shield log one line per pass](0171-repair-runs-off-the-main-thread-once-per-torrent-in-batches-and-logs-one-line-per-pass.md) | Accepted |
| 174 | [DLNA and AirPlay devices are two more controls behind the one cast player, fed one more route of the one stream server](0174-dlna-and-airplay-are-more-controls-behind-the-one-cast-player.md) | Accepted |
| 175 | [DLNA, AirPlay and Kodi carry the picture over the one stream server's HLS, and Kodi is driven by its own JSON-RPC](0175-dlna-airplay-and-kodi-carry-the-picture-over-the-one-stream-servers-hls.md) | Accepted |
| 176 | [📱 On this phone is one more source behind the one player, with Google Photos picked into it](0176-on-this-phone-is-a-source-behind-the-one-player.md) | Accepted |
| 177 | [A device says how it comes on and goes off in one place; the LG is driven over webOS and a Kodi Android has killed is started over adb](0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md) | Accepted, amended 2026-12-25 (a TV that is already off is sent no `turnOff`; a TV nobody asks about is checked once a minute) |
| 178 | [A channel's past live streams are its Live tab, found through the channel's own tab list, and shuffle all walks them](0178-a-channels-past-streams-are-its-live-tab-found-through-its-tab-list.md) | Accepted |
| 179 | [A TV that goes quiet is moved to the next codec, an unmeasured model gets H.264 first, and the receiver's own words are logged](0179-a-silent-cast-moves-to-the-next-codec-and-an-unmeasured-tv-gets-h264-first.md) | Accepted |
| 180 | [The selected device owns the dock's now-playing bar on every tab, and its remote page is one scrolling list with a compact card on top](0180-the-selected-device-owns-the-dock-bar-and-the-remote-page-is-a-card-over-its-list.md) | Accepted |
| 181 | [Exsurge lengths are sliders at the summons, a walk says it is a walk, and five steady minutes of walking finish a break](0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md) | Accepted |
| 182 | [A friend's Chromecast fetches home-only items from the home server, by a link scoped to one cast session (amends ADR 90)](0182-a-friends-chromecast-fetches-home-items-from-the-home-server-by-a-session-link.md) | Accepted |
| 183 | [Search shows what you already have, first, in a 📥 Yours tab: the phone's downloads, the Pi's finished downloads and the Jellyfin library, one row each](0183-search-shows-what-you-already-have-first.md) | Accepted |
| 184 | [BBC programmes are followable sources whose episodes open in iPlayer](0184-bbc-programmes-are-followable-sources-that-open-in-iplayer.md) | Accepted |
| 185 | [Long ones are built from what is cached, and fill in lengths lazily](0185-long-ones-are-built-from-what-is-cached-and-fill-in-lengths-lazily.md) | Accepted |
| 186 | [One fetch per item: a playing stream is its own download, and nothing swaps a healthy stream for a file](0186-one-fetch-per-item-a-playing-stream-is-its-own-download.md) | Accepted |
| 187 | [A running Jellyfin app is a target the Pi drives by item id, and it takes only Jellyfin items](0187-a-running-jellyfin-app-is-a-target-the-pi-drives-by-item-id.md) | Accepted |
| 188 | [The selected device is a second media session beside the phone's, so the lock screen and the notification control it](0188-the-selected-device-is-a-second-media-session-for-the-lock-screen-and-notification.md) | Accepted |
| 189 | [An adapter owns transport only; policy is shared and pinned by the contract suite](0189-an-adapter-owns-transport-only-policy-is-shared-and-pinned-by-the-contract-suite.md) | Accepted |
| 190 | [Hold the top-right corner to send a report, and one report never blocks the next](0190-hold-the-top-right-corner-to-send-a-report-and-a-report-never-blocks-the-next.md) | Accepted |
| 191 | [Casts from the Pi carry captions under the phone's own caption choice, and a speaker's Bluetooth link is measured and logged](0191-casts-from-the-pi-carry-captions-and-a-speakers-bluetooth-link-is-measured.md) | Accepted |
| 192 | [One watch-page parse fills views, date and description everywhere, group news judges new by video id, a day-only date never says hours](0192-one-watch-page-parse-fills-views-everywhere.md) | Accepted |
| 193 | [Totum's played state is pushed to the account, and repaired there when the account disagrees](0193-totums-played-state-is-pushed-to-and-repaired-on-the-account.md) | Accepted |
| 194 | ["Best" means the best this device decodes, and a playback failure says why and offers a way out](0194-best-means-the-best-this-device-decodes-and-a-failure-says-why-and-offers-a-way-out.md) | Accepted |
| 195 | [Play next stacks in the order you chose it, behind the last play next](0195-play-next-stacks-in-the-order-you-chose.md) | Accepted |
| 196 | [The treat button puts a chosen film or playlist on a TV for a while, and the Pi ends it](0196-the-treat-button-puts-a-film-on-the-tv-for-a-while-and-the-pi-ends-it.md) | Accepted |
| 197 | [The auto-downloader counts every skip, and restarts a download that says it is running when nothing is](0197-the-auto-downloader-counts-every-skip-and-restarts-a-download-nothing-is-running.md) | Accepted |
| 198 | [A header slides away on scrolling down and comes back on scrolling up, from one place](0198-a-header-slides-away-on-scrolling-down-and-comes-back-on-scrolling-up.md) | Accepted |
| 199 | [CLAUDE.md holds the rules, and the Decisions table lives in docs/decisions.md](0199-claude-md-holds-the-rules-and-the-decisions-table-lives-in-docs.md) | Accepted |
| 200 | [Dolby and DTS audio decode in software through FFmpeg on the phone](0200-software-ffmpeg-audio-decoder-for-dolby-and-dts.md) | Accepted |
| 201 | [Nearby device discovery on any Wi-Fi and shared pure-Kotlin DLNA and AirPlay controls](0201-nearby-device-discovery-and-shared-kotlin-dlna-and-airplay.md) | Accepted |
| 202 | [Two release channels: canary prereleases and a stable Latest promoted by the emulator tests](0202-two-release-channels-canary-prereleases-and-a-stable-latest-promoted-by-the-emulator-tests.md) | Accepted |
| 203 | [Every bulk play asks where it goes: now, after this one, or the end of the queue](0203-every-bulk-play-asks-where-it-goes-now-after-this-one-or-the-end.md) | Accepted |
| 204 | [A picture that stops drawing steps down, frame rate first and then height, on the phone and on the Pi](0204-a-picture-that-stops-drawing-steps-down-its-frame-rate-then-its-height.md) | Accepted |
| 205 | [Kodi gets VP9 and AV1 pictures over its HLS, cut from the file the way H.264 and HEVC are](0205-kodi-gets-vp9-and-av1-pictures-over-its-hls-by-cutting-them-like-h264-and-hevc.md) | Accepted |
| 206 | [Diagnostics reach the Pi on their own when there is signal: one drain, gzip, keys and a saved state](0206-diagnostics-reach-the-pi-on-their-own-when-there-is-signal.md) | Accepted |
| 208 | [A Jellyfin item whose file is already on the Pi's disk is never downloaded again, and two jobs for one file are one row](0208-a-jellyfin-item-already-on-the-pis-disk-is-never-downloaded-again.md) | Accepted, amended 2026-12-25 |
| 209 | [Every row and the item page say where copies are, what they are and where the sound plays from](0209-every-row-and-the-item-page-say-where-copies-are-and-what-they-are.md) | Accepted |
| 210 | [A rescue that comes back late is dropped when you have moved on](0210-a-rescue-that-comes-back-late-is-dropped-when-you-have-moved-on.md) | Accepted |
| 211 | [Every shown or queued video gets a length from one back-fill that reuses the Long ones look-up](0211-every-shown-or-queued-video-gets-a-length-from-one-back-fill-that-reuses-the-long-ones-look-up.md) | Accepted |
| 212 | [A bad network pauses a download and never fails it, and one retry brain keeps the bytes](0212-a-bad-network-pauses-a-download-it-never-fails-it-and-one-retry-brain-keeps-the-bytes.md) | Accepted |
| 213 | [An unreadable saved file is kept aside and never overwritten, saves are atomic, and a throwing player callback cannot take the Pi server down](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md) | Accepted |
| 214 | [A speaker's play checks its Bluetooth sink first, and a sink that goes is a lost speaker](0214-a-speaker-play-checks-its-sink-first-and-a-sink-that-goes-is-a-lost-speaker.md) | Accepted |
| 215 | [Phone files and photos go to the Pi's targets over the home Wi-Fi, fetched from a keyed address on the phone](0215-phone-files-and-photos-go-to-the-pis-targets-over-the-home-wi-fi-from-a-keyed-address-on-the-phone.md) | Accepted |
| 216 | [The bundled yt-dlp and its solver library run first, and a downloaded yt-dlp is a proven rescue only](0216-the-bundled-yt-dlp-and-solver-run-first-a-downloaded-yt-dlp-is-a-proven-rescue.md) | Accepted |
| 217 | [A seek on a processed speaker restarts it from the new place, and a TV's natural end counts when the deck thought it paused](0217-a-seek-on-a-processed-speaker-restarts-it-from-the-new-place-and-a-tvs-natural-end-counts-when-the-deck-thought-it-paused.md) | Accepted |
| 218 | [A cancelled download is remembered until you ask for it again, and a film the Pi keeps is never fetched to the phone by the queue](0218-a-cancel-is-remembered-and-a-film-the-pi-keeps-is-never-fetched-by-the-queue.md) | Accepted |
| 219 | [Downloads show what the Pi is doing, fold one torrent into one row, and cancel from every place a running download is shown](0219-downloads-show-what-the-pi-is-doing-fold-one-torrent-into-one-row-and-cancel-from-every-place-a-running-download-is-shown.md) | Accepted |
| 220 | [History and every row say which device an item was played on, or is in progress on](0220-history-and-every-row-say-which-device-an-item-was-played-on-or-is-in-progress-on.md) | Accepted |
| 221 | [The PC screen page is served under the relay's session path, so the home server's tokenless route reaches it](0221-the-pc-screen-page-is-served-under-the-relays-session-path.md) | Accepted |
| 222 | [The Exsurge clock is a plain timer unless the step-aware clock is switched on](0222-the-exsurge-clock-is-a-plain-timer-unless-the-step-aware-clock-is-switched-on.md) | Accepted |
| 223 | [An MKV whose Tracks come last is read from the SeekHead in the one extractor chain, and an empty track list is told even while the clock runs](0223-an-mkv-whose-tracks-come-last-is-read-from-the-seekhead-in-the-one-extractor-chain.md) | Accepted |
| 224 | [The Pi keeps the play log of its targets and the phone collects it into History](0224-the-pi-keeps-the-play-log-and-the-phone-collects-it-into-history.md) | Accepted |
| 228 | [When the phone and the Pi cannot reach each other, the phone says what it last heard, holds what you sent, and can hand a failed download home](0228-when-the-phone-and-the-pi-cannot-reach-each-other.md) | Accepted |
| 229 | [One player for every destination: the device is a colour and a line, not a second player](0229-one-player-for-every-destination-the-device-is-a-colour-and-a-line.md) | Accepted |
| 225 | [Wave E robustness pack](0225-wave-e-robustness-the-newest-reply-wins-state-files-are-replaced-whole-and-a-start-cannot-take-a-deck-down.md) | Accepted |
| 226 | [Download files are named from a digest, the queue saves only what changed, and a cancel survives a restore and holds in Trip mode](0226-download-files-are-named-from-a-digest-the-queue-saves-only-what-changed-and-a-cancel-survives-a-restore.md) | Accepted |
| 227 | [One network health says how good the connection is, and weak is judged, not guessed](0227-one-network-health-says-how-good-the-connection-is-and-weak-is-judged-not-guessed.md) | Accepted |
| 230 | [A video credited to several channels asks which one, and subscribes per channel](0230-a-video-credited-to-several-channels-asks-which-one-and-subscribes-per-channel.md) | Accepted |
| 231 | [A stream the server holds back is a fact about its route, so the next rescue uses another and the link is not blamed](0231-a-stream-the-server-holds-back-is-a-fact-about-its-route.md) | Accepted |
| 233 | [Put in order numbers rows one, two, three and places them straight after what is playing, on the phone and on a device](0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md) | Accepted; amended 2026-12-18 (choose a number) and 2026-12-29 (Refine; the numbers outlive the tab) |
| 232 | [A download keeps its captions, and a second caption language is a line under the first](0232-a-download-keeps-its-captions-and-a-second-caption-language-is-a-line-under-the-first.md) | Accepted |
| 236 | [The notification offers Play next, Add and Download; the sleep timer can stop at a chapter's end; a moment is saved from the player or the notification](0236-notification-actions-an-end-of-chapter-sleep-and-moments.md) | Accepted |
| 234 | [A feature proves itself on its first use, and the Stats page reports play quality and TV time](0234-a-feature-proves-itself-on-its-first-use-and-the-stats-page-reports-play-quality-and-tv-time.md) | Accepted |
| 235 | [The Pi and the phone say when they drift, share Jellyfin resume points, pre-summarise overnight and pass items between phones](0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md) | Accepted; deploy by hand only superseded by 250 |
| 237 | [Automatic downloads start when fetching becomes allowed, a podcast date reads in any common shape, and a target says when it cannot reach its source](0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md) | Accepted |
| 238 | [The kept log ring gives each tag a share, a repeating line is logged when it changes, and background YouTube work has its own tokens](0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md) | Accepted |
| 239 | [Queue positions are gapped, a Pi deck has a revision, and a target whose source keeps failing stops](0239-queue-positions-are-gapped-a-pi-deck-has-a-revision-and-a-target-whose-source-keeps-failing-stops.md) | Accepted |
| 241 | [Automatic downloads pause under 2 GB free, the weekly tidy frees played downloads, and the channel freshen works in slices](0241-automatic-downloads-pause-under-2-gb-free-the-weekly-tidy-frees-played-downloads-and-the-channel-freshen-works-in-slices.md) | Accepted |
| 240 | [One seam for notification and intent identity, one for feed dates, validated podcast refreshes, one state for a Pi too old, an honest morning job and a Pi banner that is not always on](0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md) | Accepted |
| 242 | [A show is its cleaned title, not a folder name, and a later season never makes a second show](0242-a-show-is-its-cleaned-title-not-a-folder-name-and-a-later-season-never-makes-a-second-show.md) | Accepted |
| 244 | [A video search says where it searches from, a picked or shared file is a phone file, playlists take any of them and a phone file can be copied to the Pi](0244-a-search-says-where-it-searches-from-a-picked-file-is-a-phone-file-and-a-phone-file-can-be-copied-to-the-pi.md) | Accepted |
| 243 | [Queue placement: put the playing item after a row, Play next moves what is queued, a row tap that plays a run asks, and a device's queue opens on what is playing](0243-queue-placement-put-the-playing-item-after-a-row-play-next-moves-what-is-queued-a-row-tap-asks-and-a-device-queue-opens-on-what-is-playing.md) | Accepted |
| 245 | [A resume rewind lands on a keyframe only while a video track plays, and the guard puts back a seek the player sent to the start](0245-a-resume-rewind-lands-on-a-keyframe-only-while-a-video-track-plays.md) | Accepted |
| 246 | ["Switch off when the timer ends" is kept per target, shows the armed timer, and a tick changes that timer](0246-switch-off-when-the-timer-ends-is-kept-per-target-and-a-tick-changes-the-armed-timer.md) | Accepted |
| 247 | [A seek sent before a receiver can take it is held until it can, and a refused seek is not kept as the place](0247-a-seek-sent-before-a-receiver-can-take-it-is-held-until-it-can-and-a-refused-seek-is-not-kept-as-the-place.md) | Accepted |
| 248 | [Changes reach main by pull request, with required checks that always report, and Claude merges its own green PRs](0248-changes-reach-main-by-pull-request-with-required-checks-that-always-report-and-claude-merges-its-own-green-prs.md) | Accepted |
| 249 | [A tap while the video controls fade out shows them, and never reaches a control](0249-a-tap-while-the-video-controls-fade-out-shows-them-and-never-reaches-a-control.md) | Accepted |
| 250 | [The Pi updates itself to each Latest release when it is idle](0250-the-pi-updates-itself-to-each-latest-release-when-idle.md) | Accepted |
| 251 | [A 3-second hold on the fullscreen picture padlocks the screen; a 3-second hold on the top-left corner unlocks it](0251-a-long-press-on-the-fullscreen-picture-locks-the-brightness-and-volume-swipes-until-switched-off.md) | Accepted |
| 252 | [Android's record of why the process ended is read at every start, and an unexpected end is reported](0252-android-s-record-of-why-the-process-ended-is-read-at-every-start-and-an-unexpected-end-is-reported.md) | Accepted |
| 253 | [The channel check remembers failures across restarts, stops at a wall of server errors, saves as it goes and says how far it got](0253-the-channel-check-remembers-failures-across-restarts-stops-at-a-wall-of-server-errors-and-saves-as-it-goes.md) | Accepted |
| 254 | [The PC screen page shows the phone's queue and has play controls; the phone still decides](0254-the-pc-screen-page-shows-the-phones-queue-and-has-play-controls-the-phone-still-decides.md) | Accepted |
| 255 | [A yellow banner hides itself after five seconds and a red one stays](0255-a-yellow-banner-hides-itself-after-five-seconds-and-a-red-one-stays.md) | Accepted |
| 256 | [A radio has a variety dial and moods, and rests what was just heard](0256-a-radio-has-a-variety-dial-and-moods-and-rests-what-was-just-heard.md) | Accepted |
| 257 | [A collection is downloaded whole through one seam, and adding to a playlist says what it did](0257-a-collection-is-downloaded-whole-through-one-seam-and-adding-to-a-playlist-says-what-it-did.md) | Accepted |
| 258 | [A sound with no decoder, and a video container a TV cannot be sent, both say so](0258-a-sound-with-no-decoder-and-a-container-a-tv-cannot-be-sent-both-say-so.md) | Accepted |
| 259 | [One decider skips SponsorBlock segments, with two callers, the phone's player and the Pi's deck](0259-one-decider-skips-sponsorblock-segments-with-two-callers-the-phones-player-and-the-pis-deck.md) | Accepted |
| 260 | [One queue page and one set of edits, for the phone and every device](0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md) | Accepted |
| 261 | [A 5-second hold on a button in the fullscreen controls switches the brightness and volume swipes off and on](0261-a-5-second-hold-switches-the-brightness-and-volume-swipes-off-and-on.md) | Accepted |
| 262 | [A saved place, a download part and a server job each say what they know, so an older or failed answer cannot replace a newer one](0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md) | Accepted |
| 263 | [A report goes in parts and goes on from where it stopped](0263-a-report-goes-in-parts-and-goes-on-from-where-it-stopped.md) | Accepted |
| 264 | [A pin says what its row says, and pins can be rearranged](0264-a-pin-says-what-its-row-says-and-pins-can-be-rearranged.md) | Accepted |
| 265 | [A download's picture is saved with it and drawn when the network cannot give it](0265-a-downloads-picture-is-saved-with-it-and-drawn-when-the-network-cannot-give-it.md) | Accepted |
| 266 | [A state dump is written a row at a time, gives way to the phone, and is not tried for ever](0266-a-state-dump-is-written-a-row-at-a-time-gives-way-and-is-not-tried-for-ever.md) | Accepted |
| 267 | [The Pi goes back to its last healthy release when an update is not healthy](0267-the-pi-goes-back-to-its-last-healthy-release-when-an-update-is-not-healthy.md) | Accepted |
| 268 | [A queue group is one panel, from its header to its last row on screen](0268-a-queue-group-is-one-panel-from-its-header-to-its-last-row.md) | Accepted |
| 269 | [A state goes on a phone that is nearly full, and one line says how a report stands](0269-a-state-goes-on-a-phone-that-is-nearly-full-and-one-line-says-how-a-report-stands.md) | Accepted |
| 271 | [A tick, a poll and a badge read only what they use](0271-a-tick-a-poll-and-a-badge-read-only-what-they-use.md) | Accepted |
| 273 | [The emulator tests run in two shards, and a count proves none dropped out](0273-the-emulator-tests-run-in-two-shards-and-a-count-proves-none-dropped-out.md) | Accepted |
| 274 | [What was found, missed or shared is said in full, and a feed is read in the encoding it was sent in](0274-a-found-thing-is-said-in-full-and-text-is-read-as-the-characters-it-was-sent-as.md) | Accepted |
| 276 | [Each media controller gets the commands it has a button for, and a phone file is shared by its folder and its type](0276-each-media-controller-gets-the-commands-it-has-a-button-for-and-a-phone-file-is-shared-by-its-folder-and-its-type.md) | Accepted |
| 277 | [A place that already holds a backup is never written over by a phone that did not restore it](0277-a-place-that-already-holds-a-backup-is-never-written-over-by-a-phone-that-did-not-restore-it.md) | Accepted |
| 278 | [Everything you can play says where it is kept](0278-everything-you-can-play-says-where-it-is-kept.md) | Accepted |
| 279 | [The phone names the Pi job list it holds and is sent only what changed](0279-the-phone-names-the-pi-job-list-it-holds-and-is-sent-only-what-changed.md) | Accepted |
| 280 | [A look that failed is not a look that found nothing, and work that was done is not forgotten](0280-a-look-that-failed-is-not-a-look-that-found-nothing-and-work-that-was-done-is-not-forgotten.md) | Accepted |
| 281 | [What was asked for is kept until it is done or said to have failed](0281-what-was-asked-for-is-kept-until-it-is-done-or-said-to-have-failed.md) | Accepted |
| 282 | [A sound that broke off is asked for the rest, and is not called finished](0282-a-sound-that-broke-off-is-asked-for-the-rest-and-is-not-called-finished.md) | Accepted, for the Pi's own speakers |
| 283 | [A place reached on a device comes back to the phone](0283-a-place-reached-on-a-device-comes-back-to-the-phone.md) | Accepted |
| 284 | [Each half-heard item of a queue starts at the phone's place on a device](0284-each-half-heard-item-of-a-queue-starts-at-the-phones-place-on-a-device.md) | Accepted |
| 285 | [The kids' corner is pictures and voices kept in the app, under the kid lock](0285-the-kids-corner-is-pictures-and-voices-kept-in-the-app-under-the-kid-lock.md) | Accepted |
| 286 | [What rings opens inside the app that is pinned](0286-what-rings-opens-inside-the-app-that-is-pinned.md) | Accepted |
| 287 | [A film's sound that runs out of room on the Pi goes on from the film](0287-a-films-sound-that-runs-out-of-room-on-the-pi-goes-on-from-the-film.md) | Accepted |
| 288 | [A grown-up says a word of the kids' corner, and the recording stays on this phone](0288-a-grown-up-says-a-word-and-the-recording-stays-on-this-phone.md) | Accepted |
| 289 | [The train arrives in the meadow, and every visit to the kids' corner is a little different](0289-the-train-arrives-in-the-meadow-and-every-visit-differs.md) | Accepted |
| 290 | [The driver of the kids' train has a name and a face, and they stay on this phone](0290-the-driver-of-the-train-stays-on-this-phone.md) | Accepted |
| 291 | [A message is told where every word of it can be read](0291-a-message-is-told-where-every-word-of-it-can-be-read.md) | Accepted |
| 292 | [The copy in your hand comes first, and says so](0292-the-copy-in-your-hand-comes-first-and-says-so.md) | Accepted |
| 293 | [The kids' games change language at a touch, and show their words](0293-the-kids-games-change-language-at-a-touch-and-show-their-words.md) | Accepted |
| 294 | [A TV that does not connect says so, and nothing starts until it is connected](0294-a-tv-that-does-not-connect-says-so-and-gets-nothing.md) | Accepted |
| 295 | [One long journey carries what the child made from stop to stop](0295-one-long-journey-carries-what-the-child-made.md) | Accepted |
| 296 | [The same playlists on every device, through the Pi](0296-the-same-playlists-on-every-device-through-the-pi.md) | Accepted |
| 297 | [Totum TV is a small app that follows the phone's screen link](0297-totum-tv-is-a-small-app-that-follows-the-phones-screen-link.md) | Accepted |
| 298 | [An icon unlocks a locked screen, and at rest nothing lies over the picture](0298-an-icon-unlocks-and-nothing-lies-over-a-locked-picture-at-rest.md) | Accepted |
| 299 | [Every casting change is played to real receivers](0299-every-casting-change-is-played-to-real-receivers.md) | Accepted |
| 300 | [Mango the otter is the mascot of the kids' corner, alive and everywhere in it](0300-mango-the-otter-is-the-mascot-of-the-kids-corner.md) | Accepted |
| 301 | [The installed app plays to the installed TV app on pull requests](0301-the-installed-app-plays-to-the-installed-tv-app-on-pull-requests.md) | Accepted |
| 302 | [A screen gets the picture, a speaker the sound, and one rule decides](0302-a-screen-gets-the-picture-and-a-speaker-the-sound.md) | Accepted |
| 303 | [One card says what is happening while something is sent to a TV or speaker, and why](0303-one-card-says-what-is-happening-while-something-is-sent.md) | Accepted |
| 304 | [A TV that plays files is given the original](0304-a-tv-that-plays-files-is-given-the-original.md) | Accepted |
| 305 | [A karaoke song is kept by its id, and looked up when it plays](0305-a-karaoke-song-is-kept-by-its-id-and-looked-up-when-it-plays.md) | Accepted |
| 306 | [The kids' games remember on this device how it goes, and a visit can end with an evening](0306-the-kids-games-remember-on-this-device-how-it-goes.md) | Accepted |
| 307 | [The kids' games climb six levels, answer clearly and put the child in the scene](0307-the-kids-games-climb-six-levels-answer-clearly-and-put-the-child-in-the-scene.md) | Accepted |
| 309 | [YouTube comments support sorting, pagination, rich badges, clickable timestamps and a per-video cache](0309-youtube-comments-support-sorting-pagination-badges-timestamps-and-per-video-cache.md) | Accepted |
| 310 | [Marking an item unplayed resets play progress to zero everywhere](0310-marking-an-item-unplayed-resets-play-progress-to-zero-everywhere.md) | Accepted |
| 311 | [Every player control declares its fullscreen placement and shares one controls seam](0311-every-player-control-declares-its-fullscreen-placement-and-shares-one-controls-seam.md) | Accepted |
| 312 | [Extras fold to one line, and a title row keeps few actions beside one More menu](0312-extras-fold-to-one-line-and-a-title-row-keeps-few-actions-beside-one-more-menu.md) | Accepted |
| 313 | [What stays on this device is capped at what it decodes, and the Pi keeps the best](0313-what-stays-on-this-device-is-capped-at-what-it-decodes-and-the-pi-keeps-the-best.md) | Accepted |
| 314 | [The picture follows what the link carries, on the phone, on a cast and on the PC screen page](0314-the-picture-follows-what-the-link-carries.md) | Accepted |
| 315 | [Totum TV plays what other apps send over DLNA, once somebody at the TV allowed it](0315-totum-tv-plays-what-other-apps-send-over-dlna-once-somebody-allowed-it.md) | Accepted |
| 316 | [The kids' corner is one story that gives the rainbow its colours back](0316-the-kids-corner-is-one-story-that-gives-the-rainbow-its-colours-back.md) | Accepted |
| 317 | [Each chapter of the kids' story is a world with its own map, and most new things to do are a sorting or a rubbing](0317-each-chapter-of-the-kids-story-is-a-world-with-its-own-map.md) | Accepted |
| 318 | [The kids' story ends with a festival made of what the child did, and the next ride differs](0318-the-kids-story-ends-with-a-festival-made-of-what-the-child-did-and-the-next-ride-differs.md) | Accepted |
| 320 | [The words of a song come with their times from LRCLIB](0320-the-words-of-a-song-come-with-their-times-from-lrclib.md) | Accepted |
| 321 | [The words fill the screen and a colour goes along with the singing](0321-the-words-fill-the-screen-and-a-colour-goes-along-with-the-singing.md) | Accepted |
| 322 | [The parts of a karaoke song lie side by side in one file](0322-the-parts-of-a-karaoke-song-lie-side-by-side-in-one-file.md) | Accepted |
| 323 | [Nothing is refused while a way is left](0323-nothing-is-refused-while-a-way-is-left.md) | Accepted |
| 324 | [Totum TV decodes for itself, and says what it can and cannot play](0324-totum-tv-decodes-for-itself-and-says-what-it-can-and-cannot-play.md) | Accepted |
| 325 | [The heading of the queue group you are in stays at the top](0325-the-heading-of-the-queue-group-you-are-in-stays-at-the-top.md) | Accepted |
| 326 | [The actions of a whole list come back with a small scroll up](0326-the-actions-of-a-whole-list-come-back-with-a-small-scroll-up.md) | Accepted |
| 327 | [A picture that fails here never stops the queue](0327-a-picture-that-fails-here-never-stops-the-queue.md) | Accepted |
| 328 | [Gradle asks Google's copy of Maven Central first, and goes on when it fails](0328-gradle-asks-googles-copy-of-maven-central-first.md) | Accepted |
| 329 | [The kids' games wait for a small hand, and show what they mean](0329-the-kids-games-wait-for-a-small-hand-and-show-what-they-mean.md) | Accepted |
| 330 | [The Pi plays karaoke songs, and keeps neither their names nor the page](0330-the-pi-plays-karaoke-songs-and-keeps-neither-their-names-nor-the-page.md) | Accepted |
| 331 | [A jump made during a rescue is kept](0331-a-jump-made-during-a-rescue-is-kept.md) | Accepted |
| 332 | [A Totum TV away from home plays its own queue, straight from the Pi](0332-a-totum-tv-away-from-home-plays-its-own-queue-from-the-pi.md) | Accepted |
| 334 | [Totum Browser is an app of its own, with uBlock Origin in it](0334-totum-browser-is-an-app-of-its-own-with-ublock-origin-in-it.md) | Accepted |
| 335 | [The speech-aware settings go, and Even out stays as it is](0335-the-speech-aware-settings-go-and-even-out-stays.md) | Accepted |
| 336 | [A device that goes away by itself leaves the item paused on the phone](0336-a-device-that-goes-away-by-itself-leaves-the-item-paused-on-the-phone.md) | Accepted |
| 337 | [A clock that can be read across a table](0337-a-clock-that-can-be-read-across-a-table.md) | Accepted |
| 341 | [My devices: who is signed in, and a way to end it](0341-my-devices-who-is-signed-in-and-a-way-to-end-it.md) | Accepted |
| 342 | [One list of Totum's parts, and each one opens like its own app](0342-one-list-of-totums-parts-each-one-like-its-own-app.md) | Accepted |
| 343 | [A label says who talks and what is a clip, and who says so](0343-a-label-says-who-talks-and-what-is-a-clip-and-who-says-so.md) | Accepted |
| 345 | [A sound-only download never fetches a film by itself](0345-a-sound-only-download-never-fetches-a-film-by-itself.md) | Accepted |
| 346 | [A download says what it is, in the same words everywhere](0346-a-download-says-what-it-is.md) | Accepted |
| 347 | [Extras come when they are wanted, and their list is signed with the key of the app](0347-extras-come-when-they-are-wanted-and-their-list-is-signed.md) | Accepted, not built yet |
| 348 | [An update fetches only what is new in it, and the rest comes from the installed app](0348-an-update-fetches-only-what-is-new-in-it.md) | Accepted |
| 351 | [A new choice is heard on the TV at once](0351-a-new-choice-is-heard-on-the-tv-at-once.md) | Accepted |
| 352 | [The kids' story grows with the child, for each kind of movement by itself](0352-the-kids-story-grows-with-the-child.md) | Accepted |
| 353 | [A visited TV forgets the phone by itself](0353-a-visited-tv-forgets-the-phone-by-itself.md) | Accepted |
| 356 | [What is new is told in plain words, from the pull requests, on one card and one page](0356-what-is-new-is-told-in-plain-words-from-the-pull-requests.md) | Accepted |
| 359 | [A phone that is not at home asks before it wakes a device, and a wake can be taken back](0359-a-phone-that-is-not-at-home-asks-before-it-wakes-a-device.md) | Accepted |
| 360 | [One flexible fuzzy query engine for local filters and remote search](0360-one-flexible-fuzzy-query-engine-for-local-filters-and-remote-search.md) | Accepted |
| 361 | [The captions go with the item, and the button says what was sent](0361-the-captions-go-with-the-item.md) | Accepted |
