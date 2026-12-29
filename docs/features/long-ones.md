---
title: Long ones: unwatched videos over 20 minutes from what you follow
kind: feature
area: library
status: built 2026-11-20 (unit tests green; seen on totum-api35 with the real account, not yet on a phone)
updated: 2026-12-29
---

# 🧘 Long ones

Dewi, 2026-11-20: a calm list of long-form videos he has not watched, "things that won't blast my dopamine receptors", from his
subscriptions only. Decision: [ADR 185](../adr/0185-long-ones-are-built-from-what-is-cached-and-fill-in-lengths-lazily.md).
Follow-ups: [todos/long-ones-follow-ups](../todos/long-ones-follow-ups.md).

## What a person sees

- **Library → 🧰 Everything in Totum → 🧘 Long ones** ([ADR 342](../adr/0342-one-list-of-totums-parts-each-one-like-its-own-app.md)), with
  "✅ N ready" under the icon once a list has been built since the app started. No badge, no pulse.
- **The page** (🧘 Long ones, with the usual sort-and-filter and a 🔄): a one-line explanation, then up to **12** rows, newest
  first, **at most 2 from one channel or show**, each an ordinary row (thumbnail with its length, 🔴 tags, the spoiler shield,
  the item menu, Play on…). Tapping plays it. While lengths are still being looked up it says "⏳ N video lengths are still being
  looked up"; on mobile data "📶 Waiting for Wi-Fi: N more video lengths to look up". Empty: "📭 Nothing long and unwatched yet. It
  looks again whenever you open this page."
- Left out: anything under 20 minutes, Shorts, **any live stream: on now, not started, or ended** (since 2026-11-27, ADR 185: by
  kind, by the live registry, by the length check, and by a channel's Live tab; kept for good in `files/known_streams.json`),
  **any video over 4 hours** (a podcast episode has no upper limit), anything you have started or finished
  (on this phone or on YouTube), anything 🙅 Not for me, and anything from a channel you do not follow.

## How it works

`LongOnes` (`app/…/longones/`) keeps one `StateFlow<LongOnesState>` and one `refresh`, at most one at a time.

1. **Pool, from caches only** (`longOnesPoolOf`): the newest upload per followed channel (`ChannelLatestUploads`' Room table), the
   cached Subscriptions feed, the stored episodes of followed shows. Merged by video id, keeping any known length.
2. **Eligibility:** not in `rowPlayStates` (any progress), through `NotForMe`, not a live stream in any phase by the registry
   (`liveTagOf`) and not in `KnownStreams`; a look-up that finds a stream drops it from the same refresh.
3. **Pick** (`pickLongOnes`, `:core:domain`): newest first, ≥ 20 min, a video ≤ 4 h (`tooLong`), ≤ 2 per source, ≤ 12; hands back
   the unknown-length items that could still change the answer.
4. **Lengths**, cheapest first: the item; `VideoLengths` (kept for good, `files/video_lengths.json`, the feed's lengths too);
   the lookup store (`VideoResolver.knownLength`); then `VideoResolver.lengthCheck`, a lean anonymous `player` ask with no `n`
   solve, sharing the second opinion's back-off. 4 at a time in the polite gate's background lane, 40 asks a refresh, never on
   mobile data. Live / not started: set aside an hour; "no length": six hours; unanswerable: 15 minutes.
5. The list is published from the cache first and again after every batch of asks.

Since 2026-12-04 ([ADR 211](../adr/0211-every-shown-or-queued-video-gets-a-length-from-one-back-fill-that-reuses-the-long-ones-look-up.md))
`VideoLengths` lives in `app/…/durations/` and is shared with the row back-fill ([video-lengths.md](video-lengths.md)): one kept
file, one set of set-aside windows, one `[durations]` log tag, so a length Long ones asks for is already on every row.

**Refreshes:** opening the page, its 🔄, 20 s after the app opens on an unmetered network, and the 2-hourly `new-uploads` job
(`NewUploadsWorker`). No loop of its own.

**Keeping the channel table fresh (2026-12-11, wave E pack K3).** Dewi: sorted newest first, the newest shown was three weeks old.
Nothing on the Long ones path ever fetched a channel's new uploads: the table was refilled only when the All subscriptions page
opened (the 9-10 Dec report's trail has two page refreshes, the 06:30 `new-uploads` job and no `[subs] channel check` line). The
app-open path and the 2-hourly job now first run `freshenChannels` (`LongOnesWiring.kt`): the channels not checked in the last
6 hours, through the same `ChannelLatestUploads.refresh` the All subscriptions page uses, unmetered only, stopped at 8 minutes
(a WorkManager window is 10). A check that is stopped keeps every channel it had finished (it used to drop up to 49), so the next
run carries on with the rest. The page says how many channels are still older than 6 hours ("🕒 N channels have not been
checked…"), and the refresh line now carries `newestInPool=`, `newestChosen=` and `channelsNotCheckedInTheLast6h=`.
The page's own refresh still reads the table without fetching: a 1,600-channel check takes about 13 minutes.

**The freshen works in slices (2026-12-12, wave F pack F7, [ADR 241](../adr/0241-automatic-downloads-pause-under-2-gb-free-the-weekly-tidy-frees-played-downloads-and-the-channel-freshen-works-in-slices.md)).**
Dewi: each run checks at most **400** channels, the stalest first (never checked, then oldest check), so a run finishes inside
its 8 minutes instead of being stopped part-way. `ChannelLatestUploads.refresh(ids, atMost = 400)` (a channel that failed
recently takes no slot) and `CHANNELS_PER_RUN` in `LongOnesWiring.kt`. The line: `channel freshen (why): slice 1 of 5 (at
most 400 channels a run, the stalest first): checked 400 of 1634 channels, stale before=1634 after=1234, oldest check age
before=34h (300 never checked), after=32h (0 never checked), …`. At 1,634 channels a cycle is five runs; at the 2-hourly cadence
that is about 200 checks an hour, so each channel is checked about every 8 hours against a 6 h `maxAge` (ADR 241 makes no claim
that the stale count reaches 0; the freshen's own line shows where it sits).

**A run held after a wall of server errors says so (2026-12-22, [ADR 253](../adr/0253-the-channel-check-remembers-failures-across-restarts-stops-at-a-wall-of-server-errors-and-saves-as-it-goes.md)).**
When the channel feeds have just answered ten server errors in a row, the check asks nothing for 30 minutes, and the freshen's
line says `not run: the channel feeds answered a wall of server errors at …, so nothing is asked before …` instead of a
summary. A run that meets such a wall stops early and keeps what it had finished. Test: `FreshenChannelsTest`.

## Diagnostics

`[longones]` lines: the pool read (`subscribedChannels= subscribedShows= feed= uploads= episodes=`), each ask
(`length of <id>: …s via … in Nms`, or why not and for how long it is set aside), and one `refresh (why): …` summary with the
counts and the time. Report vitals `longones.lastRefresh` and `longones.chosen`. Tile and page taps are logged.

## Seen on the emulator (20 Nov 2026, `totum-api35`, signed in as Dewi, build 319244f1)

- First refresh, with 243 of the 1,622 channels checked: pool 243, **32 asks in 11.5 s** (30 lengths, 2 "live now"), 16 too short,
  **12 of 12 chosen**. Every refresh after asked nothing and took 223 to 506 ms (`[longones] refresh (…)` lines).
- The tile reads "✅ 12 ready" and wraps cleanly at **320x640@160** (the CI geometry) and 1080x2400@420; the page's rows are the
  ordinary rows, with lengths on the thumbnails and the "✅ subscribed" mark. At 320x640 the header title wraps over three lines
  beside its three icons (the sort, filter and refresh buttons and the cast button take the width), the same as other list
  headers; nothing is cut.
- A 9-hour "practice cam" stream that had ended was listed on 20 Nov as an ordinary video; that was reversed on 27 Nov (ended
  streams and anything over 4 hours are left out, ADR 185). Not yet seen on the emulator after the change.
- Screenshots (scratch, not kept in the repo): `library-tile.png`, `long-ones-page.png`, `long-ones-320x640.png`,
  `tile-320-step2.png` under the session scratchpad `longones/` folder.

## Tests

See [the tests index](../tests/_index.md), 2026-11-20 entry. Nothing here is covered by an instrumented test yet.

## Known limits

- Its depth is the newest-upload table: ONE upload per channel. A channel whose newest upload is short hides its earlier long
  one. Since 2026-12-11 the table is also refilled by the app-open path and the 2-hourly job, not only the All subscriptions page.
  Whether the three-week-old newest in the 9-10 Dec report was a stale table or this shallowness could not be told from the report
  (it carried no pool dates); `newestInPool=` in the next report settles it.
- A newer upload from a channel can push an older, already-listed one out of the list when its length is found; rows are not
  held in place the way a feed is (ADR 98) because the list is a ranking, not a feed.
