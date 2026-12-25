---
title: Views and dates everywhere — including the video page
kind: feature
status: shipped
area: video/search/playback
updated: 2026-12-24
---

# Views and dates everywhere

The view count and the publication date under every video title, on every surface that lists one —
and, since 2026-08-06, on the video page too.

Dewi, 2026-08-06: *"i want things like videoviews, datestuff, datepublished always visible whenever
videos are listed (test scrolling down also to see if they work for scrolled down of list of
videos). this additional detail must appear within video page also"*.

## One formatter, everywhere — one fact per line

`mediaItemFacts(item)` returns **`[maker, publisher, views, date]`** and every list calls it — Videos, Search,
Channel, Related, Playlists, Podcasts, History, Library, Notifications, Queue. Each gets its own
line. Duration is deliberately absent — it rides on the thumbnail, where nothing can truncate it and
it costs no vertical space.

### Why it is a list and not a line (2026-08-15)

It used to return one string, `author · views · date`, rendered at `maxLines = 1`. Dewi: *"the view
count and the date published on YouTube videos sometimes gets hidden, there's like a 3-dot thing. I
want them each to be on a separate line … and they need to be also visible within the video page
itself."*

The facts were being listed and were not visible, which is the letter of the 2026-08-06 request
without the point of it. A channel name of any length pushed the rest past the right-hand edge and
Compose replaced it with an ellipsis — so the two facts he had asked for were the two that
disappeared. Splitting them meant a line held ONE fact, so an ellipsis could only ever shorten a
long channel name — and since 2026-09-21 it cannot shorten even that, because nothing in the app
truncates at all (see [text-wraps-never-truncates.md](text-wraps-never-truncates.md)).

Returning the *parts* rather than a rendered line is what lets one seam serve both the row and the
video page: whoever renders decides how, and only `mediaFacts` decides what and in what order. The
row also takes `subtitleLines: List<String>`, so a caller with something extra to say appends
another line instead of splicing it into a sentence that then truncates — the Library's file size
was doing exactly that, glued to the end where the ellipsis reached it first.

His layout call, asked and answered rather than assumed: channel, views and date each on their own
line; duration stays on the thumbnail; and it applies to **both pillars**, so a podcast episode
shows two lines rather than three because it has no view count.

### An emoji on each line (2026-08-15)

Dewi: *"can we put in emojis? Views has an eyes emoji prefix to it … I love emojis. I'm gonna give
you a bit of creative freedom with that."*

They earn their place beyond decoration, which is the test applied to each one: three stacked grey
lines of similar length are hard to tell apart at a glance, and a leading glyph says *which* fact a
line is before you read it.

| | Fact | Why |
|---|---|---|
| 📺 / 🎙️ | The maker | A TV for a channel, a mic for a podcast — so a mixed list says which of the two a row is |
| 🏷️ | The publisher | The network behind a show, under its name — a label rather than a second mic, since two mics read as one fact repeated |
| 👁️ | Views | Dewi named this one |
| 📅 | Published | Dewi named this one |
| ⚠️ | Not playable | A queue row that will be passed over |
| 🎵 | Songs | The search page's YouTube Music section |

`FactEmoji` holds them, so nothing can disagree about which glyph means what, and the pairing is
unit-tested. The maker's badge takes the **passed** pillar, never `MediaItem.pillar` — every caller
already knows it exactly (it hands the same value to `MediaItemRow` on the next line), and that
property is documented as a guess for items with no handle yet. Re-deriving it here would put back
the second rule a Shorts URL once fell down the gap between.

Where they were deliberately NOT added: the bottom navigation and the status chips, which already
carry icons, and the empty states, which already carry a large illustration. A second signal for
the same thing is noise, not emphasis.

Two smaller rules sit behind it, both now unit-tested:

- **`mediaDateText`** renders the publication **instant** as a relative age against `LocalNow`, a clock
  ticking once a minute, so "2 hours ago" becomes "3 hours ago" while the screen stays open. This
  **reversed** the earlier rule (the source's wording won) on 2026-09-06 — Dewi: *"this should
  obviously increase as time goes by"*. YouTube's wording is anchored to an instant when observed
  (`PublishedAge`), so nothing drifts from the site at the moment it is listed and everything ages after.
  Wording with no instant (rows persisted before anchoring) is shown verbatim. See
  [../todos/queue-rows-without-a-date.md](../todos/queue-rows-without-a-date.md).
- **`formatViewCount`** turns a raw number into YouTube's own shape, truncating and never rounding
  up, so a yt-dlp row (which gives a count) and an InnerTube row (which gives text) cannot look like
  different apps in the same list.

Neither `mediaItemFacts` nor `mediaFacts` is `@Composable` any more. Neither ever called
anything composable, and the annotation was the only thing keeping the app's most-seen piece of
formatting out of reach of a JVM unit test.

## Where the data comes from

| Surface | Views | Date | Source |
|---|---|---|---|
| Subscriptions / feeds / Watch Later / History | ✅ | ✅ | `LockupParser`, `VideoTileParser` |
| Channel videos | ✅ | ✅ | InnerTube channel browse |
| Related videos | ✅ | ✅ | `RelatedVideosParser` |
| Search | ✅ | ✅ | `InnerTubeVideoSearchSource` (primary) |
| Search, yt-dlp fallback only | ✅ | ❌ | `extract_flat` entries carry a count but no date |
| A resolved / shared video | n/a | ✅ | yt-dlp's `timestamp` / `upload_date` via `MediaMetadata.publishedAt`; fills a listing that had none (2026-09-06) |
| Podcast episodes | n/a | ✅ | `RssParser` `publishedAt` |
| **The video page** | ✅ | ✅ | the listing, round-tripped through the session |

## The video page: why it needed more than UI work

It showed only the title and the channel, and no amount of Compose would have changed that, because
**the facts were being destroyed before playback started**.

Resolving a video builds a *fresh* `MediaItem` from what the extractor says — in three separate
places in `VideoResolver` — and an extractor says nothing about view counts and nothing about
publication dates. All three set `publishedAt = null`. So a row reading "1.2M views · 2 days ago"
arrived at the player with both gone, along with the members-only flag and the content kind.

Two changes, both single-seam:

- **`MediaItem.withStreamFrom(stream)`** in `:core:domain` — the rule for which facts belong to a
  resolution and which to the listing that asked for it. Deliberately the *smallest* rule that fixes
  the loss: the resolution wins wherever it actually says something, and the listing fills the
  silence. An earlier version also preferred the listing's *title*, which changed shipped behaviour
  nobody had asked to change; `SearchViewModelTest` failed on it immediately and it was reverted.
- Applied **once**, in `VideoPlaybackLauncher.play`, at the moment of resolution — so every path
  downstream (a quality switch, Listen mode, a stall replay) carries the facts without knowing it
  has to. `play` now takes the listing item rather than a bare URL; there was exactly one production
  caller, and it already held it.

Then `PlaybackState` gained `viewsText`, `publishedText` and `publishedAt`, and `FullPlayer` renders
them through the same `mediaFacts` the rows use — one per line, as of 2026-08-15 — with the author
omitted, because the artist line is directly above.

They are **held on the controller**, exactly as the skip segments, chapters and subtitles already
are, and for exactly the same reason: they do not reliably cross the session. The first version put
them in `MediaMetadata.extras`, which worked locally and then failed *intermittently* on CI — the
view count came back null from the queue's play path in one run and not the next, on a commit that
touched only test files. A `MediaController`'s copy of an item does not dependably carry extras, so
that channel was a race rather than a mechanism, and on a device the page would have shown the
numbers and then dropped them with nothing to explain it. The pattern was already in the file; it
should have been followed the first time.

## Coverage

| Level | What it holds |
|---|---|
| JVM unit | `MediaItemSubtitleTest` — the line's order, the date rule, absence, and that a counted and a quoted view figure render identically |
| JVM unit | `WithStreamFromTest` — which facts a resolution may change, and which it may not |
| JVM unit | `VideosPagingTest` — a **page-2** video keeps its views and date. This is where "scrolled down" can really break: one composable renders every row, so what differs about row 60 is where its data came from |
| Instrumented | `PlayerMetadataTest` — the values come back out of the *real* session, including that absence stays absence, and via the queue's own play path. Run five times over to confirm the earlier intermittency was gone rather than quiet |
| Instrumented | `ScrolledRowMetadataTest` — a row at index 60 of 80, the last row, and a row scrolled back into view, each showing its own numbers and not another's |
| Instrumented | `ItemFactsSurviveStorageTest` — the facts survive the **database**, on the queue and on history, and absence stays absence |

## And then they died in the database (2026-08-07)

The above shipped and CI failed on `playing from the queue carries the listing facts too` — a test
that had passed locally, on timing. It was right and the feature was half-broken.

`PlaylistItemColumns` is the denormalized shape a `PlayableItem` persists as, shared by the queue,
play history, downloads and local playlists. It had no column for a view count or a relative date,
and its shared rebuild set `publishedAt = null`. So the facts survived the media session and then
died on the way to disk: the video page showed them for an item tapped from a feed and showed
nothing for the same item replayed from the queue — which is the ordinary case, and the only case
after a restart.

Exactly the same shape of defect as the resolver one above, in a second place, and found the same
way: by a round-trip test rather than by reading the code. Fixed by migration **v17 → v18**, three
nullable columns on each of the four tables, no backfill possible — nothing can reconstruct them.

`DownloadsMigrationTest` had to change with it: it ran only the v13 → v14 step and then compared
the result against a table Room builds fresh at the *current* version, quietly assuming no later
migration would touch `downloads` again. It now runs every migration from v13 upward, which is the
upgrade a real v13 install actually takes.

**The lesson, since it has now cost twice:** a fact that only a listing knows dies at every rebuild
boundary — resolution, persistence, and the session — and each boundary needs its own round-trip
test. Two of the three were only found because something else failed.

## Superseded

The 2026-07-24 note in this doc's history said search-result dates were **deferred**, because the
yt-dlp `extract_flat` path has no cheap date. That is no longer the gap: search resolves through
`InnerTubeVideoSearchSource` first, which carries `publishedTimeText` and `shortViewCountText`, and
yt-dlp is only the fallback. The stale claim mattered — `docs/todos/_index.md` still listed this as
`planned` while `docs/features/_index.md` said `shipped`, and the two disagreed for weeks. Both are
corrected; treat this area's map as having been unreliable.

## 2026-11-27: views on every item, and a day-only date never says hours ([ADR 192](../adr/0192-one-watch-page-parse-fills-views-everywhere.md))

Where views were still dropped, and what fills them now:

| Surface | Why it had none | Now |
|---|---|---|
| Related, Up next, Explore | the lockup gives `107K`, not `107K views` | a bare count beside the date part is the views (`LockupParser`) |
| Rows from links, notification taps, shares, Send to Pi, plays | the resolver items carried none | `PlayerDetails.viewsText`, `MediaMetadata.viewCount`, `withStreamFrom` |
| Stored queue rows and downloads | saved without | `SharedMetadataRepair` `Need.VIEWS`, from the date's own `/next` read |
| Starred, playlist and History rows | saved without | the same repair, twenty rows at most once a day, a minute after the start and never on mobile data, and every saved copy learns what any repair learned |
| Group newest items, New uploads, Long ones | `ChannelFeedParser` skipped `media:statistics` | read with `formatViewCount` (RSS has no duration) |
| Radio and Discover songs | no plays column | the same repair, never a date |

New uploads (the bell) pages through the subscriptions feed as the list is scrolled, and its header says it is every
subscription's newest, not one group's. `BackHeader` wraps its actions under the title (`TitleAndActions`) so a title is
never squeezed to a letter per line at 320 dp.

Left out on purpose: the All subscriptions latest-upload line, and Starred, playlist and History rows saved without views
(they take them from the row they were saved from).

A date that is only a day (`PublishedAge.ofDay`, noon UTC) reads "Today", "Yesterday", "5 days ago", "3 months ago" (the same wording as every other row) and never "18 hours ago".
`WatchNextParser.facts` is the one read of a watch page: description, day, wording and views. A row entering the queue with no
views is logged under `[facts]` with its source (`shared`, `ytfeed:…`, `music:radio:…`). Tests: `LockupParserTest`,
`TheWatchPageCountsTheViewsTest`, `ChannelFeedParserTest`, `SharedMetadataRepairTest`, `PublishedAgeTest`,
`WithStreamFromTest`.

## 2026-12-11: a podcast episode's date is read in any common shape ([ADR 237](../adr/0237-automatic-downloads-start-when-fetching-becomes-allowed-a-podcast-date-reads-in-any-common-shape-and-a-target-says-when-it-cannot-reach-its-source.md))

The table above says podcast episodes have a date from `RssParser`, and that had been true only for feeds that wrote
`GMT` or `+0000`: `RssParser` used `RFC_1123_DATE_TIME` alone, so `EST`, `PDT`, `UT`, `UTC`, `Z`, a weekday that did not
match, a full weekday or month name, `+01:00`, an ISO-8601 date and a double space gave no date, and a two-digit year gave the
year 26. An undated episode sorts last in its show (`NULLS LAST`). The status of that row was therefore wrong for those feeds
until this change.

`FeedDates.parse` (since 2026-12-12 in `:lib:common`, `common/`, so `:lib:innertube` can use it; it was `:core:data`, `data/rss/`)
is the one tolerant reader and since 2026-12-12 every machine date goes through it too (`ChannelFeedParser`, `PlayerResponseParser`,
`IblEpisodesParser`, `ProwlarrJson`, `PhotosPickerApi`; [ADR 240](../adr/0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
section 3): any weekday or none
(ignored), full or abbreviated English month, any spacing, a trailing comment, a zone of `Z GMT UT UTC`, `+hhmm`, `+hh:mm` or a
named zone (`EST EDT CST CDT MST MDT PST PDT AKST AKDT HST BST WET WEST CET CEST EET EEST JST AEST AEDT NZST NZDT`), then
ISO-8601 (an offset, a `Z`, a space for the `T`, no zone, a date alone). Two-digit years use RFC 2822's window (00-49 is 20xx,
50-99 is 19xx). A date with no zone is read as UTC; a zone name outside the table, an impossible date and a non-date give null.
A feed with unreadable dates says so once per process, with the count and the first text
(`feed "<title>": 3 of 40 episode date(s) could not be read`), and counts `rss.feedsWithUnreadableDates`. Tests: `RssParserTest`
(one per shape, and the log's once-per-feed rule), `FeedDatesTest` (`:lib:common`) and `MachineDatesTest` (`:core:data`, one
per moved parser), `TheWatchPageDatesTheVideoTest` (the microformat stamp).

A YouTube player response whose microformat `publishDate` is a date alone (no time) now has `publishedAt` at midnight UTC
of that date; it was null before (`OffsetDateTime.parse` refused it), and `publishedOn` carried the day. One that carries an
offset without a colon (`-0700`) now reads where it used to give null.
