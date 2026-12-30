---
title: Consistent everywhere, with its exceptions recorded
kind: adr
status: accepted
updated: 2026-12-30
---

# 108. Consistent everywhere, with its exceptions recorded

- Status: Accepted
- Date: 2026-10-31

## Context

A video opened from a notification showed no date while the same video had one in every list. Dewi: *"that date
issue just now is indicative of multiple things not being consistent throughout the app … I want this app to be as
consistent as possible … in the special cases, we'll discuss."* Four read-only scouts audited item facts, actions per
kind of item, UI and wording, and data paths on `4edbb3b1`; about 60 findings
(`C:\Users\DewiJones\claude-html\totum-consistency-audit-2026-10-31.html`). Dewi accepted the recommended answer to
each special case and asked for decisions to be recorded.

## Decision

The rule (also in `CLAUDE.md`): the same kind of thing looks, behaves and carries the same facts wherever it appears;
a change to one path checks its siblings; a deliberate exception is never built silently, it is asked and recorded.

Fixed on 2026-10-31 (batches 1–4): dates by link and notification, one day-only rule (noon UTC), one date format,
LIVE by link, chapters into queue rows, failed lookups retried, channel fallback facts, radio pin art, song rows,
backups keep dates and views, search kinds, posters fitted, download cards, one watch-URL builder; every download
through one chooser with an honest label, YouTube-only choice, pinned and paused films with pictures, mode toasts,
follow marks, one nearly-finished rule; the wording vocabulary (ADR 43); one list loading look (the skeleton) and
one list message; an emoji'd queue empty state; a selection's download uses the remembered choice.

Fixed on 2026-11-01: queue rows with no date (report 0.1.814). The signed-in TV answer only asks the account's watch
page, where the date is, when the title is unknown, so a listing that had a title but no date never learned one. The
metadata repair (`SharedMetadataRepair`) now also fills a missing date from the watch page for the queue rows around
what is playing (5 before, 30 after) and every download, at most twice per video a session; songs are left alone. An
item entering the queue with no date is logged with its source (`[facts]`), so the next report names the path.
The 🏠 At home rows became the shared item row (poster, menu, play), with 📥 Copy to the phone now, and say "stays
there until you copy it" when they will not copy by themselves.

Also fixed on 2026-11-01 (the overnight consistency batch):

- **Torrents are shown as torrents**, not podcasts: one rule (`isTorrent` in `:core:domain`, `Shown` in the app)
  decides the maker line (🧲 and the torrent's name), the row's status icon, the player's badge and the mini player's
  glyph. A torrent still plays through the podcast handle; only what is shown changed.
- **Queuing an entry again keeps what its row knew**: its sound-only route (a torrent's audio playlist) and its
  learned facts, not only for the playing entry.
- **One clock parser** (`ClockText` in `:lib:common`) for YouTube durations, RSS durations and chapter times.
- **D4, recent searches are chips everywhere** (`RecentChips`): Search's list became the same chips as every filter,
  channel, transcript and ✨ Ask box; a tap searches, ✕ or a long press forgets; Search keeps its heading and Clear all.
- **D6, a sort and filter sheet on every list of items**: history, notifications, a local playlist, a group page
  (sorted within "new since you looked" and "earlier") and an artist's songs joined the lists that had one. Lists of
  shows, channels or playlists (not items) keep their own order.
- **An episode with neither guid nor enclosure is identified by its title and date**, not by its position, which
  moved whenever the show published.

Recorded exceptions (kept on purpose):

- **Search results have no sort sheet**: they are ranked by relevance.
- **The Shorts reel and the "new content" notification show the title only**: a full-screen reel and a
  notification line are not rows.
- **The cast strip keeps its own spinner**: it is the TV's live status, not a task with an end.
- **The queue's sort sheet ticks "As listed" after a sort**: a queue sort reorders the queue (ADR 66).
- **`canonicalItemId` only rewrites exact watch URLs**: it mirrors the v26 database migration, so widening it would
  stop restored ids matching stored rows.
- **A group shares its list of titles, and has no Copy link** (2026-11-06, [ADR 134](0134-share-and-copy-link-are-on-every-item-menu.md)):
  a queue group or torrent pack has no address of its own.
- **Group and new-upload items have no duration**: the channel RSS feed carries none. **Corrected 2026-11-27 ([ADR 192](0192-one-watch-page-parse-fills-views-everywhere.md)):
  this line also said "or views", which was wrong.** The feed carries `<media:statistics views="N"/>` (checked against the
  real `youtube-channel-feed.xml`), and `ChannelFeedParser` now reads it, so group and new-upload rows have views.
- **Row tags are upper-case badges, facts are words**; "Show more", "Show all N" and "⬇️ Show N more" are different
  affordances (ADR 43).

- A tile says what it is (2026-11-01, report 0.1.824): every Pinned and Recently tile carries its kind under the title
  (`Pin.kindWords`), the way list rows already carry 🎤/💿/🎵 lines.

Decided, not yet built (next consistency batch):

- D1 torrent results get the full long-press menu: done 2026-11-01. A long-press prepares the torrent at home (the
  progress strip shows it) and opens the ordinary item menu for a single file, or for a pack one menu acting on every
  file (play next and add to queue as the pack's group, add to playlist, choose episodes to download, mark played)
  (`TorrentMenuSheet`, `SearchViewModel.openTorrentMenu`); in search and in ✨ Ask. A result already at home says so
  and offers 📥 Copy to the phone (`torrentAtHome`).
- D2 intro/outro skips only for a season pack, keyed by the show's title; never a single film: done 2026-11-01. A
  torrent file whose title carries an episode code is keyed `show:<title>`, the show's name cut from the torrent's name
  before its season mark with the year dropped, so two packs of one show share their skips; a torrent film has no key
  and no skips section (`showKey`, `showTitleOf`, the episode code parser now one copy in `:core:domain`, `EpisodeCode.kt`).
- D3 the thin top busy bar folds into the progress strip; needs a design for background lookups, which the bar
  covers today and which must not fill the strip. Still open on 2026-11-13.
- The audit's remaining items: stored queue/history rows lose show notes and chapters (a schema bump); private page
  spinners into the strip; six empty-state looks; three search-field designs. All four still open on 2026-11-13, with
  their evidence and effort in [consistency-leftovers](../todos/consistency-leftovers.md), the one list of what is
  left. The search fields are one design since 2026-12-24 (`SearchBox`,
  [ADR 83](0083-every-search-box-offers-its-recent-searches.md)); ✨ Ask's message box is the exception. The spinners that
  were tasks are on the strip since the same day; the ones that stay, and why, are in the same list.

Consistency sweep, 2026-11-06 (done): one download wording on the strip and the Pi notices; the leftover "at home"
words say "the Pi"; a bulk delete says "Delete from both" when a Pi copy exists; the episode picker names the codec; a
reopened channel refreshes Shorts and Playlists by the Videos rule; the retired-token scrub covers channel-latest,
cached feed and podcast episode rows; the Shorts reel switches Repeat one off like any other run (Dewi's decision).

Consistency sweep, 2026-11-06 (second pass, done): the empty-queue related fallback skips Not for me like Explore; the
player's Up next has Undo and the ordinary long-press menu; audiobook rows have a menu; Ask's video "Go to channel" works;
the pinned tile menu, shuffles and notification plays record their own reasons (`ChosenWay.SHUFFLE`, `NOTIFICATION`);
un-pin, Recently, recent searches and group membership have Undo; a torrent pack's menu has Star and Not for me; the
queue tidy-up notice has Undo; removing the playing entry leaves no row current; gapless arming follows the kid lock like the
advance; a download-delete batch has one Undo window; the live registry survives a restart.

Decisions Dewi delegated to the coordinator, 2026-11-06 ("your call on each"; each is the coordinator's call, and Dewi
delegated it), built the same day:

- **Deleting a whole playlist and clearing the History offer ↩️ Undo, not a confirm dialog or a hold** (a playlist from
  the Playlists list, in bulk, or from its own page); the two were the last destructive actions of their kind with a
  confirm in front of them, so they are not recorded as exceptions ([ADR 128](0128-undo-already-queued-and-not-for-me-share-the-queue-entry-seam.md)).
- **The All subscriptions page's latest-upload line carries the live tag** (🔴 LIVE, ⏺️ WAS LIVE, starts soon) through
  the one `liveTagOf` rule, like every row ([ADR 132](0132-the-live-tag-is-read-from-one-registry-and-kept-true.md)). It
  is not filtered by Not for me: it is a fact about your own subscription, not a suggestion.
- 🙅 Not for me on the item playing now skips to the next item, and removing the playing entry keeps it playing with no row
  marked as playing, with Undo putting it back as current (ADR 128).
- Every sleep timer fades out over its last 20 s, and cancelling Bedtime's own timer keeps Bedtime off until that night ends
  ([ADR 133](0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md)).

Recorded exceptions from that pass:

- **A book's menu has Share (title only), Not for me and Details, and no Star, queue, download or Copy link.** A book is a
  feed of chapters at `archive.org/metadata/<id>`, not one playable thing, so there is nothing to star, queue or fetch as
  one item and no address worth copying (its chapters have the full menu).
- **A torrent pack's menu has no Copy link** (already recorded under the groups above): a pack has no public address.
  Its Star stars every file and its Not for me suppresses the pack by its show title.
- ~~Group membership Undo re-adds the channel at the end of the group~~: **no longer an exception since 2026-12-24**; it goes
  back to the slot it left (`SourceGroupStore.restoreMember`).

Recorded exceptions from the Pi-plays-everywhere review, 2026-11-07 (the coordinator's calls; Dewi delegated them):

- **Opening the Shorts reel is always on the phone.** A full-screen reel is phone-only by nature, so it ignores the
  target being looked at ([ADR 152](0152-a-target-is-anything-the-pi-plays-to-and-each-has-its-own-queue.md)). Kid TV and
  kid-locked shortcuts are local too, by the same rule.
- **A remote queue's row menu has no Add to queue or Peek.** "Add to queue" on a row of another device's queue has no clear
  meaning (this phone's queue or that one's), and a peek is a one-off listen on the phone. (Until 2026-12-24 it had no move
  either; [ADR 260](0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md) gave a device every edit the phone has.)
- **The Jellyfin tile shows whenever a home server is set**, even when Jellyfin is not configured there; the page then
  says "Jellyfin isn't set up on the home server".

Consistency fixes, 2026-11-07 (Jellyfin, found on the emulator): a Jellyfin film or episode is shown as a video, has no
follow mark (`FollowedSources.nothingToFollow`, one rule for book chapters, torrent files and Jellyfin items), shows its
year as its date fact and its overview in Details, wears its poster everywhere (the Pi serves `/jellyfin/image/<id>` and
the shared image loader sends the device token), and its page uses the shared back header
([ADR 154](0154-jellyfin-is-browsed-and-streamed-through-the-pi.md)). A player error with no recovery is told to the user
through the refused-tap message, for every source ([ADR 157](0157-a-player-error-with-no-recovery-tells-the-user-and-offers-listen.md)).

Leftovers sweep, 2026-11-13 (every leftover re-checked against the code; the table is
[consistency-leftovers](../todos/consistency-leftovers.md)): fixed, **Clear all recent searches offers Undo**
(`SearchViewModel.clearHistory` returns the cleared slots, `rememberClearRecent`), **a channel page's rows carry the
account's watched marks** like a group's (triage finding 95, [ADR 96](0096-a-group-asks-the-account-how-far-each-video-was-watched.md)),
and the stale comment on the cached-feed rows is true again. Still open: D3, show notes and chapters on stored rows,
private spinners, empty-state looks, search-field designs, group membership Undo returning to the old slot, the channel
marks on Shorts and later pages, and marks on search results and related videos (a product call: no per-video progress
call exists).

Recorded exceptions from BBC programmes ([ADR 184](0184-bbc-programmes-are-followable-sources-that-open-in-iplayer.md), 2026-11-20):

- **A BBC episode opens in the iPlayer app (else the browser) instead of playing in Totum.** Its menu has no Play next, Add
  to queue, Peek, Listen/Watch, Download or Play on…, it never enters the queue (every add path leaves it out and logs
  it), and a list that holds one plays the rest and skips it. Star, Add to playlist, Share, Not for me, Details and the
  follow mark are as for any episode.
- **A BBC programme's page has no Shuffle all and no Inbox toggle**: both exist to fill the queue, which cannot hold its episodes.
- **A starred or playlisted BBC episode does not carry its "on iPlayer until" date**: those tables have no such column.

## Consequences

- New work is reviewed against this list; an exception added later is recorded here.

Views everywhere ([ADR 192](0192-one-watch-page-parse-fills-views-everywhere.md), 2026-11-27): Related, Up next and Explore read a
bare compact count beside the date; rows from links, notifications, shares, Send to Pi and plays carry the resolver's views;
stored queue rows and downloads learn them lazily from the same watch-page read as the date; RSS rows read the feed's own
count; songs get their plays the same way. A day-only date says "Today", "Yesterday", "5 days ago", never hours.

Recorded exceptions from that pass:

- **The All subscriptions page's latest-upload line has no views** (a Room table of title, author, picture and date; a
  column would be a schema bump for a line with no facts block).
- ~~**Starred, playlist and History rows keep the views of the row they were saved from**~~: they learn them too since
  2026-12-24, twenty rows a day ([ADR 192](0192-one-watch-page-parse-fills-views-everywhere.md)).

Lists, 2026-11-13 (Dewi: *"make it more consistent … they should all be fuzzy find lists with appropriate sorts"*):
every list now has the shared fuzzy filter and a sort that makes sense for what it holds. The group page, an artist's
songs, a Jellyfin page, an artist's releases, an album's tracks, the Downloads sections (In progress, Failed, On the Pi,
beside On the phone, all through one `DownloadsListHeader`), the clean-up review, the episode picker (All and None act on
what is shown), the Not for me list, the Inbox sources sheet and the player's Up next carry the filter; the group edit
sheet, the transcript search and the Up next filter use `FuzzyMatch`, not substring matching. Lists of items sort by
`MediaSort`; lists of folders, releases and settings use `NameSort` (as listed, title, newest, oldest by whatever date
they have).

Recorded exceptions from that pass:

- **A Jellyfin download is the whole file, with no 🎧 Sound or 🎬 Video choice.** The Pi serves Jellyfin's original file
  (`static=true`) and there is no separate audio rendition to offer, so the sheet has nothing to ask; the download label
  says "Download".
- **Up next has a filter and no sort.** Its order is the play order; the Queue tab's sort rewrites that order (with Undo),
  and a view-only sort in the player would show an order the player will not follow.
- **The back and forward list is in play order, newest first, with a filter and no sort**, for the same reason: it is a
  history, and its order is what back and forward walk.
- **Closed 2026-12-24 by [ADR 260](0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md): a device's queue is the phone's own page.** Before that: the Pi target's remote queue is not covered here (the targets builder owns it). One difference closed 2026-12-02: the 🎯
  jump to what's playing is now on the remote page too, through the phone's own helper and button
  ([ADR 180](0180-the-selected-device-owns-the-dock-bar-and-the-remote-page-is-a-card-over-its-list.md), amended). One difference
  left, awaiting Dewi's word: the phone's queue also jumps to the playing item by itself when the tab opens, and the remote page
  opens on its card instead.
- **An album's tracks sort like any list, and keep their album number** (`3.`) whatever the order shown.
- **The group edit sheet only offers channels you are subscribed to on the account.** A channel you do not follow joins a
  group from its own page or from "Add channel to group" in any item's menu.

Recorded exceptions from the end-of-batch review, 2026-11-14:

- **A torrent pack's menu has no "📡 Play on…" and no Move to Phone.** A pack has no single item to play on a device
  (the item menu plays one item, and a pack menu acts on every file); no group menu has it, the queue's included, and
  the remembered device already takes the pack's Play next and Add to queue. Move to Phone is a finished file at the Pi,
  and a pack that has only just been prepared has no job there; once its files are at home, each is a row with the full
  menu. A single-file torrent opens the ordinary item menu, which has both.
- **A pack's download picker leaves the extras unticked from every way in**: the search menu passes the prepared torrent's
  file roles, and a queue group's picker reads the roles kept in `torrents-seen.json` (`extraDetailsOf`), so the three
  ways in agree. A queue group of a torrent never seen on this phone (restored from a backup) has no roles and ticks all.

Recorded exception from the Play on… pass ([ADR 169](0169-play-on-is-a-choice-that-remembers-the-last-device.md), 2026-11-13):

- **Peek stays on this phone whatever device is remembered.** Peek plays one item without touching the queue and opens the
  phone's own full player; a remote device has neither a queue to leave alone nor a player to open (the same reason as the
  Shorts reel). "📡 Play on…" in the item menu is the way to play one item on a device.

Recorded exception from On this phone ([ADR 176](0176-on-this-phone-is-a-source-behind-the-one-player.md), 2026-11-14):

- **A file on the phone has no Download, no Add to group, no "📡 Play on…" and no Send to…** It is already on the phone, it came
  from no channel or show, and the Pi's targets cannot reach a file only the phone holds (a note on the page says so);
  `TargetsRepository.take` keeps any batch containing one on the phone. Casting from the phone itself is unchanged.

Recorded exception from Jellyfin apps as targets ([ADR 187](0187-a-running-jellyfin-app-is-a-target-the-pi-drives-by-item-id.md), 2026-11-20):

- **A Jellyfin app target takes only Jellyfin films and episodes.** Jellyfin's Sessions API gives a client an item id and has no
  parameter for an address, so a YouTube video, a podcast or a torrent file cannot be played on it. The picker says "🎞️ Jellyfin
  films and episodes only", the Pi refuses anything else with a reason, and `TargetsRepository.take` plays a batch with anything
  else in it on the phone. Everything else about the target (queue, volume, sleep timer, problems, colour) is the deck's, as for
  every other target.

Consistency sweep, 2026-12-04: **a download card's thumbnail wears the show's artwork like every other row.** `DownloadCardHeader`
read `item.thumbnailUrl` bare while `MediaItemRow`, Carry on and Up next read it through `withArtworkFrom(LocalSourceArtwork.current)`,
so an item stored before its show had artwork lacked it on the Downloads, Library and Retrying cards only. It now uses the same call,
and `ItemThumbnailsCarrySourceArtworkTest` fails on any other UI file that reads a `MediaItem`'s `thumbnailUrl` bare (a phone
album's cover is the one recorded exception: a file on the phone has no show).

Recorded exceptions and reversals from the queue-placement pass ([ADR 243](0243-queue-placement-put-the-playing-item-after-a-row-play-next-moves-what-is-queued-a-row-tap-asks-and-a-device-queue-opens-on-what-is-playing.md), 2026-12-12; Dewi's words are in that ADR):

- **Reversed: a row tap that plays the rest of a list asks where it goes** (ADR 203 had exempted it). It now asks on the phone's Videos / Audio list, a Jellyfin list, a local playlist, an Ask card's rows, a torrent group in Downloads, a torrent search hit and an audiobook (Play and a chapter tap).
- **Still direct, on purpose:** the Shorts reel's own binding (an automatic, full-screen, phone-only run with `byYou = false`: asking on a swipe would be a tax); a single-item Play (nothing to place: Play next and Add to queue name their placements); a Jellyfin episode that plays its whole series (`playAsSeries`: the series is the run). The single-item Play stays direct as Claude's call.
- **Reversed: Play next on an item already queued moves it into the Play next chain** instead of offering Move up (ADR 195). Add to queue keeps its Move up offer.
- **A device's queue opens on its playing row**, which closes the open difference recorded on 2026-12-02. The remaining remote-versus-phone differences are the table in [other-devices-queues-match-the-phones](../todos/other-devices-queues-match-the-phones.md); each is a missing Pi action or a device-only control, not a layout choice.

One queue page for the phone and every device ([ADR 260](0260-one-queue-page-and-one-set-of-edits-for-the-phone-and-every-device.md), 2026-12-24; Dewi: *"exactly the same functionality ... just a
different colour"*). The table above is closed. Recorded exceptions:

- **Tools that only mean something on the phone are not on a device's queue page**: a group's auto-download and Keep at home,
  Pull new uploads, Send to phone, Send to, Tune, random start points, Explore, Listen/Watch and the offline summary. They are
  hidden, not greyed. Downloading a row or choosing a group's episodes stays: it fetches to the phone from any list.
- **Removing what a device is playing starts the next item there.** On the phone it plays on with no row marked. A device's deck
  plays its queue and has nowhere to keep an item that has left it.
- **Clear all stops the device**, for the same reason.
- **Time left in a device's group counts at normal speed and counts every item**: a device has no speed setting, and which items
  the phone would skip is the phone's own setting.

Everything you can play says where it is kept, 2026-12-24 ([ADR 278](0278-everything-you-can-play-says-where-it-is-kept.md)). These places do not, on purpose:

- **A comment** shows the picture of whoever wrote it, not a thing to play (added 2026-12-28).
- **The mini player and the player's title** say where the sound is playing *from* (ADR 209). The item page below says where it is kept.
- **The Shorts reel** shows the title only, as above: the picture fills the screen, and a swipe moves on before anyone reads facts.
- **Toasts, notifications and the dialogs a row opens** (how to download, where to put it, where to play): they ask or report one thing, and the row they came from says where it is kept.
- **The Refine page of the queue** ([ADR 233](0233-put-in-order-numbers-rows-one-two-three-and-places-them-after-what-is-playing.md)): it was asked for as a page with small rows, so that many can be seen at once. On an ordinary phone
  the words do not fit beside the maker, and a title often fills two or three lines already, so many rows would grow by a line. The
  queue it is opened from, one step back, says it for each row (added 2026-12-29, Claude's call).
- **The episode picker for downloads**: choosing what to download is its whole job, so it already marks what is here, in its own list.
- **A show's or a channel's page header**: every row right under it says its own, so the header would repeat them. An artist's page does say it, as it lists only some songs.
- **Lists of shows and channels** (All subscriptions, the channel strip): those are sources, not things to play.
- **The grid of the phone's photos** and a photo opened from it: all of it is on the phone, as its title says.
- **Home-screen icons and the Kid TV and Treat tiles**: Android draws the icons and allows a name only; the tiles are controls that show a name and whether they are on, with no room for a second line.
- **The queue page on a PC** is a remote control for the phone's queue; the queue on the phone says it.
- **Not for me and the statistics** are records of what you did, not places to play from: the lists hold names.

What was written twice, 2026-12-30 (the choices are Claude's). A search of the code found 17 things written more than once, and in 12 the
copies had come to differ, often because only one was repaired. These have one home now:

- **Running an outside program:** `OutsideProgram`. What it says goes to files that are deleted afterwards, so its time limit works even when
  it never closes its output. A program that is stopped takes with it the ones it started. `VideoRemux` stays apart, because it reads
  ffmpeg's progress while it waits. The programs of a program are found by reflection: Android's public API does not have `ProcessHandle`.
- **Season and episode in a name:** `EpisodeCode.kt` knows `S01E02`, `S01 E02` and `1x03`. Names that begin with a title are read with more care:
  `10x10` alone, or with a year after it, may be a film. **The filing on the Pi keeps its own reader**, because it moves files
  ([filing-reads-no-1x03](../todos/filing-reads-no-1x03.md)).
- **Signs written as names, in XML and subtitles:** `MarkupText`.
- **This phone's address at home:** `WifiLanNetwork`, which passes over a tunnel by its name too.
- **A short sound:** `ShortSound`, which lets go of a player that could not start. Who gives way to whom stays apart on purpose.
- **"Slow down" from YouTube, said through yt-dlp:** `heedRefusal`, which reads all that yt-dlp said and not only its end.
- **Reading a length:** `ClockText`. **A part of a file:** `LocalRanges`, also for the files the Pi keeps; an empty one is still refused there,
  or the phone would keep it as a finished download. **YouTube's stream addresses:** `isYouTubes`.
- **Adding a podcast or a channel by its address:** `AddByAddressDialog`, with a keyboard for addresses and a Done key.

Still written more than once: [content types](../todos/two-tables-of-content-types.md), [lengths](../todos/a-length-is-written-in-eight-places.md),
[the screen kept on](../todos/the-screen-is-kept-on-in-three-places.md), [touches held back](../todos/a-second-finger-may-get-through.md) and
[the time of day](../todos/the-time-of-day-follows-the-phone.md).
