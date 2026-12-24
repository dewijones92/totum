---
title: The channel check remembers failures across restarts, stops at a wall of server errors, saves as it goes and says how far it got
kind: adr
status: accepted
updated: 2026-12-22
---

# 253. The channel check remembers failures across restarts, stops at a wall of server errors, saves as it goes and says how far it got

- Status: Accepted
- Date: 2026-12-22
- Extends: [ADR 241](0241-automatic-downloads-pause-under-2-gb-free-the-weekly-tidy-frees-played-downloads-and-the-channel-freshen-works-in-slices.md)
  section 3 (slices of 400), [ADR 238](0238-the-kept-log-ring-gives-each-tag-a-share-repeats-are-logged-on-change-and-background-work-has-its-own-tokens.md)
  (the background lane), [ADR 51](0051-a-polite-youtube-client.md) (the polite gate, which is not changed)
- Source: Dewi, 22 Dec 2026, on report `20261222T061227-8b0d508b` (*"those crashes this morning, can you sort them out?"*). The
  orchestrator asked for the four behaviours; the numbers (10 in a row, 5 s, 30 s, 7 days) and the file beside the table are the
  builder's call, open to change. The fixes after the Opus review of the branch (off the main thread, failed channels last and not
  counted towards a wall, a future stamp expired, the hold shown on the page) were the orchestrator's asks, the same day.

## Context

On the morning of 22 Dec the app's process ended four times in eight minutes (ADR 252). Each end came 60 to 80 s after the same line:

```
[subs] channel check: 400 due of 1638 (force=false, fresh within PT6H skipped, 0 failed within PT30M skipped,
183 stale ones left for a later run by this run's limit of 400, the stalest taken first)
```

at 06:08:41, 06:10:25 and 06:12:07. The counts were identical every time, so nothing a run did was kept, and every reopen started
the same 400 again. YouTube's channel feeds (`www.youtube.com/feeds/videos.xml`) were answering HTTP 503 that morning (the
new-uploads check logged `"…" feed: HTTP 503` at 05:25 and again at 06:06:49 and 06:08:40). Three things in
`ChannelLatestUploads` made a death mid-run expensive and blind:

- the time a channel failed (`failedAt`) was kept in memory only, so a restart forgot it and asked the failed channels again;
- the rows were saved every 50 successes, and failures not at all until the run ended, so a death threw away up to 49 rows and
  every failure;
- a run worked through all 400 whatever the answers, and said nothing between its start line and its end line, which never came.

**Not claimed:** that the channel check caused the deaths. The record that would say what did is ADR 252's.

## Decision

### 1. A failure is remembered across a restart, in a file beside the table

- A new port, `ChannelCheckMemory` (`load`, `save` of `ChannelCheckNotes`: each failed channel's time, which of them answered a
  server error, and the time of the last wall of server errors), with `FileChannelCheckMemory` at `files/channel-check-failures.tsv` (`failed<TAB>id<TAB>epochMs`,
  or `failed-5xx` for one that answered a server error,
  `server-errors<TAB>epochMs`, written with `writeTextReplacing`). An unreadable file is logged and read as empty; unreadable
  lines are skipped and counted in one warning (`N of M line(s) could not be read and were skipped; kept …`), never fatal.
  (Until CodeRabbit's review of PR #85 this said lines were logged, but only a file that failed to read was; a bad line was
  skipped silently.)
- Beside the Room table, not in it: a failure time has nothing to do with a channel's newest upload, and a new column is a Room
  schema bump (the whole `:core:database` instrumented suite, and it blocks the baseline soak).
- A failure is kept until the channel answers, or for **7 days** (`KEEP_FAILURES`); it **skips** the channel only within the retry
  window (30 min, unchanged). The longer memory is what section 2's "failed before" needs. The 7 days hold in a long-lived
  process too: every run first forgets failures older than that or stamped after now, and logs how many (CodeRabbit's review:
  before, only a restart or a save dropped them, so a channel's eight-day-old failure kept its server errors from counting).
- Read once per process, at the first `refresh`, logged as `remembered from earlier runs (before any restart): N channel(s) that
  failed within PT168H and have not answered since (K of them within PT30M, so skipped; M older or stamped in the future
  forgotten), last wall of server errors: …`.
- **Off the main thread.** The app scope is `Dispatchers.Main` and nothing on the check's way switched, so the review found the
  file read and write and the memory line (an `ActivityManager` call) on the main thread. Every `ChannelCheckMemory` call and every
  `memoryNow()` now runs in the check's `io` context (`Dispatchers.IO` by default; the port stays a plain blocking interface, as
  `OkHttpTextFetcher` keeps its blocking call inside `withContext(Dispatchers.IO)`).
- **A clock that jumped back.** A failure or wall stamped after now is treated as expired (`within(at, now, window)` is false
  for a future `at`), so a channel or the whole check is never held for longer than its window by a wrong clock.

### 2. A wall of server errors stops the run and holds the next one

- **Ten answers in a row in 500-599** (counted from the last success; a failure that is not a server error, such as a dropped
  connection or a page that is not a feed, neither counts nor resets) stop the run: nothing more is asked, the requests already in
  flight finish, the rest are counted as `notAsked`, and `Done.stoppedEarly` says why. One `channel check stopping early` warning
  carries the counts and memory.
- The wall's time is saved (`serverErrorsAt`) at once. A run that is not forced within the same 30-minute window a failed channel
  already waits (`FAILED_RETRY`) asks nothing and returns `ChannelCheckSummary.HeldAfterServerErrors(since, until)`, logged as
  `channel check not started: the channel feeds answered 10 server errors in a row at …, so nothing is asked until …`. The freshen
  says `not run: the channel feeds answered a wall of server errors at …, so nothing is asked before …`.
- A pull to refresh on All subscriptions (`force = true`) still asks, as it already ignored the failed-channel window, and still
  stops at a wall.
- **Channels that always answer 5xx cannot make the wall permanent.** The review found that ten or more channels that never
  answer are never stamped as checked, so they sorted first (`checkedAt ?: Instant.MIN`) into every slice, met the wall again and
  starved every healthy channel for good. Now a channel whose remembered failures (section 1) include a server error has
  its server errors not counted towards a wall (nor reset it), until it answers or the 7 days pass; the done line says how many there were. The first wall cannot be told apart from an
  outage and still happens once. A channel that only failed another way, such as with no network, still counts: before the
  24 Dec review any remembered failure was exempt, so one check made offline switched the wall off for every channel it tried.
- **A channel that failed before keeps its turn.** The first fix for the case above also sorted every remembered failure after
  every other due channel. The second review showed that this starved them instead: an automatic slice takes 400, Dewi's stale
  backlog is usually over 400 (`400 due … 183 left` on 22 Dec), so a channel that failed once would never be in an automatic
  slice again until a pull to refresh or the 7-day expiry, and a morning like 22 Dec would have demoted about 100 channels. That
  sort was dropped: the slice is the stalest first, as before, and not counting their server errors is what keeps the healthy
  channels reached (the 12-in-1,000 case still passes without it).
- **A success ends the wall.** Any channel that answers during a run that has not itself met a wall clears `serverErrorsAt` and
  saves that, so after a pull to refresh that gets answers, the next unforced check is not held for the rest of the 30 minutes
  and the paused line does not come back.
- **The two stores cannot disagree about that** (CodeRabbit's review). The answer's row (Room) and the end of the wall (the
  notes file) are two writes; if the notes write failed or the process died between them, a restart read the old wall back and
  held the check although a channel had answered. Now the first run in a process takes the remembered wall as over when any
  channel's row was asked after it (the newest `checkedAt` after the wall, and not after now), and logs that. For that to be
  exact, a row's `checkedAt` is the time its feed was **asked**, taken under the run's lock before the request and only while the
  run has not met a wall; the wall's time is taken under the same lock. So the requests still in flight when a run meets a
  wall are stamped before it, and their late answers neither end the wall in that run nor after a restart.
- **A pull that gets no answer leaves the paused line up.** A run hides the paused line while its progress shows; when it ends
  (or is cancelled) with the pause still in force, because no channel answered and it met no new wall, the line comes back
  until the pause's end (before, a forced pull with only dropped connections hid it for the rest of the pause).
- **The wall is counted while the requests are held.** Each request is settled (counted, and a save made if one is due) before
  its permit is let go, so while a save holds the run's lock no more than the concurrency (6) are out. Before, a slow save let
  every remaining request start before the tenth server error was counted (400 of 400 in the test).
- **The hold shows itself** (CLAUDE.md, "every async operation shows itself"): `ChannelLatestUploads.held` is set while a wall
  holds the check (by the run that met it, or a run it held) and cleared when a run starts. `ChannelLatestUploads.showHeld` is
  what the page reads: the hold until its `until` time, then nothing, without waiting for another check (one
  `channel check pause lifted at …` line when it goes). All subscriptions shows
  `⚠️ Channel check paused: YouTube's channel feeds kept answering with server errors at <time>, so channels are checked again
  after <time>. Pull to refresh to try now.` in place of the progress line. Looked at once on the emulator, with a planted wall record; no test draws it.
- **Why not the polite gate's back-off.** `PoliteGate.tooManyRequests` (30 s doubling to 10 min, a banner on every tab) holds every
  YouTube call, playback and browse included. On 22 Dec the feeds endpoint answered 503 while the rest of YouTube worked (the
  subscriptions browse at 06:08:21 returned 969 channels; playback started at 06:12:06), so a gate-wide hold would have stopped
  what worked because one endpoint did not. `PoliteInterceptor` treats only 429 as a request to slow down, and that is unchanged.
  No new back-off curve was added: the hold reuses the check's own 30-minute retry window.

### 3. Progress is saved as the run goes

Rows and remembered failures are saved every 5 s by the run's clock, or every 50 rows, whichever comes first, and a wall at once;
the final save when a run ends or is cancelled is unchanged. At the background lane's pace (about 2 a second, ADR 238) a death
loses about the last 5 s of work, around ten channels, instead of up to 49 rows and every failure.

### 4. A long run says how far it has got and how memory looks

Every 30 s of a run, one line (counted, never per channel):
`channel check progress: N of M done in Ts (failed=, of them server errors=, server errors in a row now=, saved so far=), memory:
heapUsed= heapMax= nativeHeap= systemAvail= lowMemory=`. The memory is the app's one describer, `memoryNow` (ADR 252); the
`stopping early` and `done` lines carry it too. A 400-channel slice takes about 3 to 4 minutes, so about seven lines a run.

## Scale (Dewi's phone: 1,638 subscribed channels, about 6,869 queue items)

- A slice is still at most 400 channels. On a day like 22 Dec, the first run asks about a dozen feeds (the ten in a row, plus
  those already in flight) and stops, instead of 400, and the next 30 minutes ask none; before, every reopen asked up to 400
  again. **The count grows while an outage lasts** (the third review corrected the first version's "about 10 feeds" a run): the
  channels that failed and have not answered since are the stalest, so each later run asks them again first, their server errors
  no longer counting towards a wall, and then about a dozen more before the next wall. Run k of an outage asks roughly 12 × k
  feeds, still capped by the 400 slice, one unforced run per 30 minutes, so it is never more than main asked.
- The memory file holds one line per channel that failed in the last 7 days and has not answered since. A forced pull to refresh
  asks all 1,638, so on a bad day the file can reach about 1,640 lines (about 80 KB; the first version said at most 400, which
  the review showed was wrong for a forced run), written in `Dispatchers.IO` at most every 5 s while a run goes. The queue is
  not read.
- With 12 channels that always answer 503 among 1,000 (the review's case), the runs at 0, +31, +62 and +93 minutes reach all
  988 healthy ones; before the fix they reached none.
- With all 1,638 checked 7 hours ago, a channel that failed 40 minutes ago and is the stalest is in the next 400-channel slice;
  under the dropped sort it was not, and nor was any other remembered failure while more than 400 were stale.
- The table gets about 80 small writes in a 400-channel run instead of 8, each a Room upsert of about ten rows.

## Alternatives not taken

- A column in `channel_latest_uploads` (the schema bump above).
- Treating a 503 from the feeds as a 429 (above).
- Saving after every channel: 400 writes a run, each waking every observer of the table, for the last few seconds of work.

## Consequences

- A restart no longer retries channels that failed within 30 minutes, and a wall of server errors costs roughly 12 × k requests
  on the k-th 30-minute run of an outage (about a dozen on the first), capped by the 400 slice, not 400 per reopen.
- The table fills a little at a time, so the All subscriptions page and Long ones see progress sooner.
- `ChannelCheckSummary` has a third case; the freshen and the subscriptions page are its only callers.
- Once, on the update: rows written by earlier builds carry the answer time, not the ask time, so if the update lands
  within 30 minutes of a wall and a request in flight at that wall was answered, its row is newer than the wall and voids
  it on the first start. The cost is one extra automatic run, which stops at the next wall. A wall-clock step backwards
  inside a run can do the same, and fails the same safe way.

## Tests

`:core:data` `ChannelCheckSurvivesRestartsTest` (19; six seen red against the old code first: a restart retried the 30 failed
channels; 400 of 400 asked through a wall of 503s; the run after a wall asked everything again; a forced run did not stop; 0 of 38
checked channels saved before the death; no progress lines. Four more seen red against the first version, after the review: the
memory port and the memory line ran on the caller's thread; 0 of 988 healthy channels reached past 12 always-503 ones; a failure
and a wall stamped in the future held the check; the page was not told of the hold. Three more seen red after the second review:
the stalest channel, which failed once 40 minutes ago, was not in a 400 slice; a check after a pull that got answers was still
held; the paused line was still there after the hold lifted. Four more seen red after CodeRabbit's review: held after a restart
although a pull a minute after the wall got answers whose note was not saved; the paused line `null` after a forced pull that got
only dropped connections; 20 asked before the wall, where an eight-day-old failure should have counted, 10; 400 asked while one
save was slow, where at most 6 should be out. One more seen red after the 24 Dec review: 400 of 400 asked through a wall 31 minutes after a check made
offline), `FileChannelCheckMemoryTest` (3; the counted warning for unreadable lines seen
red, no warning), and the existing
`ChannelLatestUploadsTest`, `ChannelLatestUploadsSliceTest`, `ChannelLatestUploadsLaneTest` unchanged and green; `:app`
`FreshenChannelsTest` (1 new: a held run is said in words).
