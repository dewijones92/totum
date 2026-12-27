---
title: Two-way progress sync with YouTube
kind: feature
status: both halves shipped; the app's plays reached YouTube as fully watched until 2026-10-23, fixed
area: video
updated: 2026-12-27
---

# Two-way progress sync with YouTube

> 🔁 **What YouTube is not told about comes back from a device by itself, 2026-12-25 ([ADR 283](../adr/0283-a-place-reached-on-a-device-comes-back-to-the-phone.md)).** A place reached
> on a speaker or a TV in a podcast, an audiobook, or a video the Pi does not report, goes to the phone that sent it. See
> [pi-plays-everywhere.md](pi-plays-everywhere.md).

> 🔧 **Totum's played state is pushed to the account and repaired there, 2026-11-27 ([ADR 193](../adr/0193-totums-played-state-is-pushed-to-and-repaired-on-the-account.md)).**
> Dewi: *"I don't like any inconsistencies … play status, progress, finished should match YouTube on the web."*
> Three reports (22, 23 and 27 Nov, v0.1.944) showed videos Played in Totum after listens of 9 to 26 minutes
> while the account read the 10% floor. On the normal path the final ping works (25 of 28 natural ends read 100%
> within 1 to 5 minutes), so these are a minority class with an **unproven cause**: the evidence had been evicted
> from the report buffer. What changed:
> - **Evidence kept.** `yt-sync-item` is a kept tag. Each final ping writes `yt-sync-item <id>: pings=N lastCmt=…
>   final=sent|failed session=fresh|reused ageMs=… httpLast=<status>`, an item left without one says `final=none`, and
>   every account read writes `readback: the account lists N video(s); Totum holds M of them Played, X read 100% and
>   Y read less (id=pct%)`. `ping()` keeps the HTTP status.
> - **Repair.** When an account read (the five-minute history read, or the `account-progress` of a group or channel
>   page) shows an item Totum holds Played below 100%, or in progress and ahead of the account, its final or position
>   is re-sent **once** through the outbox (`PlayedStateRepair`, `accountRepairFor`). It acts only while the account
>   has not moved since Totum last acted on it, so a newer position from another device still wins.
> - **Hand marks reach the account.** `setPlayed(true)` on a YouTube item (menu, bulk select, group mark played,
>   start again) enqueues a final; `setPlayed(false)` pings 0 when the account holds a position for it (YouTube's
>   history cannot read below 10%, so a reset can still read as started there). Backup restore is repaired on the
>   next read rather than pinged item by item.
> - **A second completion is reported** (`WatchHistorySync.finishedVideoId` is cleared when another video becomes
>   current or the item is no longer at its end).
> - **A permanent refusal ends.** A video YouTube refuses tracking for as claimed content, copyright or private
>   (and `ERROR`, age check, offline live) is dropped from the outbox after 3 refusals, with one kept line and
>   `yt-sync.refused` in the state block, instead of `gKo4mgMgOMw×6091`. No tracking in a normal answer is still never
>   dropped.
> Tests: `AccountRepairTest`, `PlayedStateRepairTest`, `PlayedByHandReporterTest` (through `AccountPlaybackProgressStore`),
> `SegmentSkipDeciderTest`, `WatchHistorySyncTest` (+3), `ProgressOutboxDrainTest` (+5), `HttpYouTubeWatchHistoryTest`
> (+6), `PlaybackTrackingParserTest` (+2).

> 🐛 **The app's plays reached YouTube as fully watched. Fixed 2026-10-23.** Dewi asked whether a video
> half-watched in the browser shows in the app and the other way round. Tested against his signed-in
> browser (History card bar, `C:\edge-cdp\yt-sync.js`): **browser → app worked** (Big Buck Bunny to 53% in
> Edge, the app resumed at 5:36), **app → browser did not**: Tears of Steel, Cosmos Laundromat and Spring,
> each played 18–32% in the app, showed **100%** on YouTube and restarted from 0:00, although no `final`
> was ever sent. SmartTube, signed in on the same emulator as the control, left Sprite Fright at **37%**,
> so the TV identity was not the problem. Its pings on the wire: `www.youtube.com/api/stats/playback` then
> `watchtime` with only `ns ver docid len cmt cpn ei vm of` (+`st et`), its Cobalt TV user agent, and
> spans that start at 0 (`st=0 et=3`, then `st=3 et=96`). Ours went to the tracking URL's own host with all
> its extra parameters (`cl fexp plid uga el`), with OkHttp's default user agent, and every span was
> zero-length (`st=et=`position). The pings now copy SmartTube's on all of those at once; which one YouTube
> cared about is not isolated (`el=detailpage` alone and the minimal parameters alone each still gave 100%).
> After the change: Everything Blender, 0:00 → 3:14 of 12:48 in the app, showed **25%**; finishing it in
> the app showed 100%. The September check below proved only that the plays *appeared* in history, never
> where they stood, and the 16 Aug check (13%) shows partial positions had worked before then.
> `HttpYouTubeWatchHistoryTest`: real spans (seen red), a jump or rewind starts afresh, nothing empty is
> sent, the TV agent.
> Batch review, same day: with no earlier report in the session (an update held offline and sent later) or after a
> jump, the span is now the minute before the position rather than empty, so the report is never dropped while the
> outbox marks it sent. Only a report under a second after the last is skipped.

> ✨ **Progress for any video Totum is told about (2026-10-28, Dewi's choice).** Besides the three history pages,
> the account's position now comes from two places that cost no extra request: **every list fetched as the
> account** carries YouTube's own progress bar on each tile (subscriptions, recommended, playlists; read by
> `VideoTileParser.parse` into `SeenProgress`), and **every signed-in player answer** names where the account
> would resume (`playerConfig.playbackStartConfig`, the exact millisecond: Threads 3,890,000 against history's rounded
> 3,867,050). A video queued **by hand, one at a time** is resolved ahead (one player request; bulk adds never do
> this), so its row and its resume know the account's position before it plays. A seen position beats the history
> page's. No per-row lookups while scrolling (Dewi's pick, for the polite-client rule). Logged `yt-sync <id>: the
> account resumes it at …` and `asking the account where <id> stands (queued by hand)` / `not asking …: <why>`.
> Tests: `PlayerResponseParserTest`, `VideoTileParserTest`, `AccountResumePositionsTest` (+2).

> 🐛 **Only the first page of history was read. Fixed 2026-10-28.** Report 20261028T175734 (0.1.737), Dewi:
> *"threads film in our app says I haven't seen it but I am half way through it in chrome"*. The account's watched
> positions came from `FEhistory`'s first page alone, about 15 videos, and that day's soak on the emulator (signed in
> to Dewi's account) had just put ten test videos on top of it. Three pages are now read (37 videos that day,
> Threads among them at 3867 s of 7031 s), and the line names each video and its position
> (`HttpYouTubeWatchHistoryTest`, red on one page). A test run can hold reports to the account: `soak.py` writes
> `shared_prefs/totum_test_holds.xml` before its first pass and deletes it at the end, and the app logs
> `not reporting <id> to YouTube: a test run on this device holds reports to the YouTube account`.

> ✅ **A group's rows get their marks from each channel, 2026-10-29.** A group read its channels anonymously, so
> only videos still in the history's three pages had a mark. Each member's channel is now also browsed as the account
> and its tiles feed `SeenProgress` ([ADR 96](../adr/0096-a-group-asks-the-account-how-far-each-video-was-watched.md)).

> 🐛 **YouTube's 10% is a floor, not a position. Fixed 2026-09-23.** Report 0.1.514, Dewi: *"why
> downloaded files have position of like 5% in to the video? please fix?"*. Five videos played for a
> few seconds each came back from `FEhistory` at exactly 10%. `resumeFrom` let each one win and
> `AccountResumePositions` adopted it, so reopening jumped a tenth of the way in and the row drew a
> 10% bar. Across all 17 distinct remote
> positions in every report on the Pi, 12 are exactly 10% and **none is below it**. So
> `percentDurationWatched` bottoms out at 10, and a 10 means only "started".
> `resumeFrom` now answers `REMOTE_ONLY_SAYS_STARTED` for anything at or under 10% and keeps this
> device's figure. A floor already adopted before the fix is recognised by matching the recorded
> figure to the millisecond, which only adoption produces, and is treated as no position. The floor
> is never recorded as acted on. It is not our own echo: all five read `youtube=none` on
> their first play (13:34–13:40), so the 10 was each one's first reading ever, with only a few seconds
> of `cmt` sent before it and nothing adopted. The cost: a genuine 10% watched elsewhere starts from the beginning here, because
> it can't be told apart from six seconds. The 77700-of-777000 in 0.1.496 below was this same floor.

> ✅ **Outbound is back, 2026-09-06 (later the same day).** The sender was refused because the TV
> `/player` call declared the signature timestamp on the web scale (`20697`) where YouTube now wants
> the TV scale (`20697001`) — see [`../todos/tv-client-player-is-refused.md`](../todos/tv-client-player-is-refused.md).
> With `SignatureTimestamp.tv` on every TV player call, the outbox drained its held rows on the first
> launch (`outbound sync working — sent 4, 0 held`) and the four videos appeared at the top of the
> account's history in a signed-in browser. The report line that proves it in the wild is
> `yt-sync.outbound = Working(sent=N)` with `yt-sync.pendingUpdates` at 0 after being online.
>
> ⚠️ **Status correction, 2026-09-06 (earlier).** This page said `shipped` while the outbound half had been
> dead for nearly three weeks. Every report since ~2026-08-18 shows `carried no playback tracking;
> progress won't sync` and `-> NoSession`, and it was reproduced live on a signed-in emulator with
> YouTube's own history read back both from the app and from a signed-in browser: nothing arrives.
> The cause and every route probed are in
> [`../todos/outbound-progress-sync-is-dead.md`](../todos/outbound-progress-sync-is-dead.md).
>
> **Since 2026-09-06 nothing is lost any more.** Playback records every due update into a durable
> **outbox** (`AccountProgressOutbox`, Room v20) and a drain sends whatever it holds whenever a
> sender works — on every new record, at app start, and when the network comes back. What cannot be
> sent is kept, and the report says so: `yt-sync.outbound = Unavailable(reason, held)` and
> `yt-sync.pendingUpdates`. So listening on a plane is credited the moment a route works again, and
> a dead sender can never again look like a working one. The inbound half now reaches **rows** too
> (below). The rest of this page describes how the outbound half worked when it worked.

> 🐛 **Two faults from report 0.1.496 (2026-09-20), and they were feeding each other — both fixed.**
>
> **Outbound was not refused; it was BLOCKED.** The status said
> `Unavailable(… the signed-in TV /player is refused, held=123)` and that reading was wrong: the
> same report holds five `tracking acquired for the account` lines. Three videos YouTube gives this
> app no tracking for sat at the head of the outbox, `MAX_FAILURES_PER_PASS` was 3, and one video's
> `NoSession` stopped the whole pass — so the drain asked the same three, thirty-seven times,
> and never reached row four. See
> [`../todos/outbound-progress-sync-is-dead.md`](../todos/outbound-progress-sync-is-dead.md).
> Now a per-video verdict is a `SessionResult.NotTrackable` — read from `playabilityStatus`, since
> a refusal is HTTP 200 and `ERROR` ("this video is gone") means something different from
> `UNPLAYABLE` ("the page needs to be reloaded", which is what a **stale signature timestamp**
> looks like for every video at once). The pass carries on past a per-video verdict, and
> **every failure sinks its row** — `pending()` orders by attempts before age, so whichever rows
> are failing, the next pass tries the others first. Nothing is ever dropped, and that is a
> measurement rather than a preference: the obvious fix was to write a row off after a few tries,
> and probing those same three ids against the live account a fortnight later found **all three
> now answer with tracking**. Their refusal was temporary. A write-off would have destroyed real
> listening to solve a queueing problem that ordering solves for nothing.
>
> That is also **why the rewind bug bit**: with nothing draining, YouTube's figure for the item
> could never move, and a figure that cannot move out-ranked every rewind.

> 🐛 **A frozen remote position made rewinding impossible — fixed 2026-09-20.** Report 0.1.496,
> Dewi: *"I have tried to rewind the video back to the start but it is not working"*. He rewound
> `vceHVwxOnhA` six times in two minutes and every re-entry answered
> `resume … 77700ms — REMOTE_IS_AHEAD [local=11273 youtube=77700 of 777000]` — **the same 77700
> every time**, because the outbound half was refused again (`held=123`) and so the account's
> figure could not move. The rule was comparing VALUES when the question is whether the remote
> has anything NEW to say. See [Ahead has to mean new](#ahead-has-to-mean-new) below.

Dewi, 2026-07-25: *"confident that play progress is 2-way synced with YouTube servers or???"*. The
answer then was **no — one-way, and even that unverified**. Both halves are now true and measured.

## The outbound half was real, and is now proven rather than assumed

The spec said this had never been confirmed against YouTube itself, only that we send the right
request shape to a MockWebServer. Confirmed 2026-08-16, on Dewi's own account:

```
app log        [yt-sync] caVJh4jrOxE pos=789.873 -> Success
YouTube        FEhistory → caVJh4jrOxE, top of history, percentDurationWatched: 13
arithmetic     789 / 6253 (1:44:13) = 12.6%  ✓
```

So the pings do credit the account. That check was the prerequisite for building anything inbound —
there was no point reading a position back from a store we were not actually writing to.

## The inbound half, and the one constraint that shapes it

`FEhistory` returns, per tile, a `thumbnailOverlayResumePlaybackRenderer` carrying
**`percentDurationWatched`** — a whole number. Not a position.

That precision is the whole design. On a 1:44:13 video one percent is **62 seconds**, so a remote
position is good to about half a minute, while the local one is exact to the millisecond. Three
consequences, all deliberate:

- **The percentage becomes a position in the parser**, not later. The tile carrying the percentage
  carries the duration beside it, so that is the one place both numbers exist. `AccountProgress`
  carries the duration onward because the position's precision depends on it.
- **`resumeFrom` (`:core:domain`, pure) decides.** Local wins unless the remote is ahead by more
  than one percent of the duration, floored at 60s — one percent being exactly the resolution of the
  number being compared. At or under YouTube's own 10% floor it is not a position at all. Blindly preferring YouTube would make resume *worse* on the device you
  actually watch on: our own ping is what put that number there, rounded down on the way, so the
  remote is always slightly behind locally and would throw you back every time. **And it has to
  have MOVED** — a figure already acted on is old news; see below.
- **It is a decorator on the store**, not a second lookup. `Media3PlaybackController` asks one thing
  where an item resumes and that stays true. Podcasts fall straight through — YouTube has no opinion
  about them.

## Verified on device

Against Dewi's account, both directions:

```
# the device that did the watching keeps its exact position
resume caVJh4jrOxE at 1699621ms — LOCAL_IS_AS_GOOD [local=1699621 youtube=1688310 of 6253000]

# and a video watched ELSEWHERE, never opened here, resumes where he left it
resume 62HSUsS0ypo at 1654200ms — ONLY_REMOTE [local=none youtube=1654200 of 2757000]
playback  ready after 4507ms at 1656007ms      → started at 27:34
```

The log carries the inputs, not just the outcome, so a surprising resume can be re-judged from a
report without anyone guessing which side won.

## Resuming never waits on the account for long — and never offline (2026-09-06)

Report 0.1.477 (30 Aug), Dewi's note *"why the next video not playing??"*. The queue advanced, routed
to the downloaded audio, logged `play … from file:` — and then **nothing**, for 78 seconds, through six
taps. Every earlier play in the same offline session had waited 7s on `could not read watched
positions: Unable to resolve host` before its transition; the last six never transitioned at all,
because the read hung. `play()` asks for the resume position before it touches the player, and this
seam asked YouTube first, unbounded — so with no network the next item was held hostage to DNS.

Now `AccountResumePositions` is bounded (`REMOTE_WAIT_MS`, 1.5s — a healthy `FEhistory` answers in
~300ms) and **skipped when offline**. A read that does not make the cut keeps loading in the
application scope for the next play and for the rows; the resume line says which happened:
`(offline, so the account was not asked)` or `(the account did not answer within 1500ms …)`.
Guarded by `AccountResumePositionsTest."a hanging account read never holds up resuming"`, proven to
fail with the bound removed.

## Rows show the account's position too (2026-09-06)

Report 0.1.477 (22 Aug): *"Sutton video is actually half way through (playing it on YouTube website)
totum did not reflect this????"*. It did not, because the account's position was only consulted at
the moment of resuming a tap; every list drew its progress bars from the phone alone.

`AppContainer.rowPlayStates` now merges this device's `PlaybackProgressStore` with the account's
`FEhistory` map (`AccountResumePositions.watched`, refreshed on the same five-minute window while a
Totum screen is shown, see below) through **one rule** — `accountAwarePlayState` in `:core:domain`, which maps the
position `resumeFrom` would choose onto a `PlayState`. Same judgement as resuming, so the bar and
the tap can never disagree. A local *Played* is final (exact and deliberate); a remote 100% is
*Played*; otherwise the further position wins by `resumeFrom`'s own one-percent rule.

**The history is read only while a Totum screen is shown (2026-12-25).** `AccountReadsWhileShown` reads it when a screen
appears and what is held is more than five minutes old, then every five minutes until the last screen goes. From 22 October to
25 December it was read every five minutes for as long as the process lived, screen off and on mobile data too, because
`playStatesNow` kept the row flow, and the loop inside it, collected for ever. With the screen off the figures now move only
when a video starts (`refreshAhead`), so skipping an item finished on the TV may use a figure as old as the last play. Each
change of pace is a `[yt-sync]` line. `AccountReadsWhileShownTest` counts it: an hour with the screen off, 0 reads (it was 12, of up to 3 requests each).

## The outbox, in one picture

```
play (online or not) ─► WatchHistorySync records {id, pos, len, finished, at}   (latest per item)
                                   │ kick
                                   ▼
                        ProgressOutboxDrain ── sender works ──► sent, row removed
                                   └── refused / offline / signed out ──► kept; status says why + how many
   kicked again: app start · network offline→online edge · every new record
```

## Cost

One request per five minutes, not per play: `FEhistory` answers for every recent video at once, so
asking per tap would put a round trip in front of every play for a number that barely moves. Every
failure is an empty map — resuming from what the device knows is always safe, and an item resuming
locally is a far smaller problem than a screen that will not open.

## Ahead has to mean new

Three faults stacked into one symptom in report 0.1.496, and **any one of them left alone still
breaks the rewind** — which is why all three are fixed together.

| Fault | What it did | Fix |
|---|---|---|
| The remote could not move | Outbound refused, so YouTube stayed at 77700ms and out-ranked every rewind for ever | A remote figure already acted on is **old news** |
| The rewind was discarded | `RoomPlaybackProgressStore`'s five-second floor dropped saves at 3790ms, 2595ms and 1144ms, so `local` stayed 11273 | The floor does not apply to a **chosen** position, nor to one that moves an existing position back |
| The rewind was never written | Progress saved only on a pause or every tenth tick, so rewinding and tapping another row four seconds later lost it; several resumes read `local=none` | A seek saves at once, as `deliberate` |

**`ReconciledAccountProgress`** (`:core:domain`, Room table `account_progress_reconciled`, v21)
records the account figure each time one is *used*. `resumeFrom` takes it as
`remoteAlreadyUsedMs`, and when the remote equals it the answer is `REMOTE_IS_OLD_NEWS` and local
wins whatever the two values are. A figure that has genuinely **moved** still wins, so watching
forty minutes on the TV is untouched — that is the whole feature and it is guarded by its own test.

It is a table rather than a column on `playback_progress` because that row is upserted wholesale on
every save, so a column there would be wiped by the next tick. It is durable rather than in-memory
because a cold start would otherwise hand the frozen figure its veto straight back.

Rows get the same third input through `AppContainer.rowPlayStates`, so a progress bar and a tap
still cannot disagree.

### A finished item starts again, whatever the account says

`accountAwarePlayState` has always said "a local Played is final — exact and deliberate, a rounded
percent cannot un-play it" about ROWS. The tap could not say it, because `resumePositionMs` answers
null for a finished item *and* for one never played, so a video finished on this phone still jumped
to YouTube's stale figure while the row beside it showed the Played tick.

The store now hands back the whole answer (`playState`) rather than a position, so the tap applies
the same rule. **The trade, stated:** finish something here, then watch forty minutes of it on the
TV, and the phone starts from the beginning rather than offering the forty. Two surfaces disagreeing
about one item is the bug class this seam exists to prevent, so agreeing on a rule you can explain
beats disagreeing on a better one — and "played here" includes reaching the end normally, not only
marking it by hand. Marking it unplayed is the escape hatch. Since 2026-11-20 it also records the
account's current figure as acted on (see "A reset sticks" below), so the account's old position
cannot win the item back; before, a finished item recorded nothing and the account's figure got a
fresh hearing, which is how a reset item came back at the account's old place.

### What a stuck row costs now that nothing is dropped

Keeping every row for ever is only safe if it cannot become perpetual traffic, so a row that has
failed more than a few times is tried on one pass in ten (`STUBBORN_AFTER`, `RETRY_STUBBORN_EVERY`),
a pass is capped at twenty rows and a drain at three passes — the kick arrives every fifteen seconds
of playback, so bounding the pass without bounding the re-entry would have bounded nothing.

And the question the design now raises — *is anything permanently stuck, and which?* — is answered
in the report rather than by reading code, which is what 0.1.496 took: `yt-sync.stuck` names the
worst few by id and attempt count.

### "Acted on" has to be true, not assumed

Recording the figure at the moment the *answer is computed* was wrong in a way an adversarial pass
caught before it shipped. Watch forty minutes on the TV, tap the item here, and close the app two
seconds later — before any tick, pause or seek can save. The figure is recorded as used while this
device still holds its own ten minutes, so the next tap answers ten minutes and **can never offer
the forty again**, because a dead outbound sync means the number will never move. Thirty minutes of
progress, silently lost. A double-tap produced the same thing, since the second tap saw what the
first had recorded.

So when the account's figure wins it is **adopted into this device's own store** on the way past,
as a `deliberate` save. The two then agree, and the answer is the same whether or not anything is
played afterwards.

The same pass moved the old-news check **ahead** of the local-is-null case. Having no position for
an item already resumed once means the position was taken away — marked unplayed, or played to the
end — and an echo of the old decision must not put it back.

### A reset sticks (2026-11-20)

Dewi's decision, after an item he had set unplayed came back at the account's position on the next
play. Setting an item unplayed (`setPlayed(false)`, through the one `AppContainer.setPlayed`, so the item
menu, bulk select, the torrent menu and a group's Start again all go the same way) clears this device's
progress, and now also reads what the account holds (`AccountResumePositions.overriddenByReset`, bounded
like a play, skipped offline) and records that figure in `account_progress_reconciled` through
`ReconciledAccountProgress.reconcile`. The figure is then old news (`REMOTE_IS_OLD_NEWS`), so neither the
next tap nor the row shows it, and a remote "finished" no longer turns a reset item back into Played.
Watching further elsewhere after the reset moves the number and still wins. The account's own copy is not
written to: the app cannot zero it, it can only stop acting on it. If the account's history had not loaded
and the phone is offline at the moment of the reset, nothing is recorded (the line says so) and the account's
figure can win the item back once it is read. Logged on `yt-sync` as `marked unplayed <id>: ...` with the
account figure and what had already been acted on (the first five of a burst in full, then one line per hundred, so a group reset
is counted, not listed). A bulk reset of a 1,290-item group is one history read
(cached five minutes) and one small row per item with an account position.

### A reset clears every active and synced copy to zero (2026-12-27, [ADR 306](../adr/0306-marking-an-item-unplayed-resets-play-progress-to-zero-everywhere.md))

`AppContainer.progressByHand` (`HandPlayedProgressStore`) now resets every path on `setPlayed(id, false)`:
- Active phone/Cast/Nearby/Screen playback seeks to `0` via `PlaybackController.resetToStart` (cancelling pending saves, pausing an ended item, and using `ResetSeekGuard` so the landing seek does not write `InProgress(0, duration)` over `PlayState.Unplayed`).
- Any Pi target currently on the item is sent `TargetAction.SEEK` to `0` with `itemId` (`TargetDeck` checks `itemId` and clears `brokenOff` and `startPlaces`), and `PlaceBook.reset` clears waiting `others[id]`.
- `RandomStarts` clears any pending shuffle start for the item.
- `JellyfinResumeStore` reads duration before local deletion and keeps local `0` over older Jellyfin remote positions while an unsent reset waits.
- `AccountPlaybackProgressStore` passes local duration before deletion to `PlayedByHandReporter`, which drops any stale pending outbox entry when the account holds no position for the item.
Tests: `ResetSeekGuardTest`, `MarkUnplayedResetsProgressTest`, `PlayedSheetActionsTest`, `PlayedByHandReporterTest` (+2), `JellyfinResumeStoreTest` (+2), `TargetDeckRestartPlaceTest` (+2), instrumented `MarkUnplayedMenuTest`.

### Known limitation

`account_progress_reconciled` is keyed on the item alone, so figures recorded against one YouTube
account are compared against another's after a sign-out and sign-in. It takes a numeric coincidence
to matter, and Dewi uses one account, so it is documented rather than fixed. The table also grows
one small row per video ever resumed and is never pruned; `yt-sync.reconciled` in every report is
the gauge that will say when that stops being true.

**What a report now shows**, because a change has to be provable in the wild from its logs alone:

| Line | Answers |
|---|---|
| `resume <id> at Nms — <why> [local=… youtube=… of … alreadyUsed=…]` | which side won, and on what |
| `youtube=Nms for <id> is now acted on (was …) and adopted as this device's position` | when a figure stopped being news, and whether it was adopted |
| `saving <id> at Nms — the position was chosen` | that a seek reached the store |
| `not saving <id> at Nms — under the 5000ms floor` | that one did not, and why |
| `yt-sync.reconciled` / `yt-sync.reconciledInQueue` | what the table holds NOW, per queued item — not only at the instant of a play |

The last two are the ones whose absence hid this for two months: a dropped save and a stale figure
were both completely silent.

## Files

- `core/domain/…/ResumeChoice.kt` — `resumeFrom`, the rule and its reasons
- `core/domain/…/ReconciledAccountProgress.kt` — the account figures already acted on
- `core/database/…/RoomReconciledAccountProgress.kt` — Room v21 (`account_progress_reconciled`)
- `core/database/…/RoomPlaybackProgressStore.kt` — the floor, and the rewind it must not swallow
- `core/playback/…/Media3PlaybackController.kt` — `onPositionDiscontinuity`, which saves every seek
- `lib/innertube/…/VideoTileParser.kt` — `watchedPositions`, percent × the tile's own duration
- `lib/innertube/…/history/HttpYouTubeWatchHistory.kt` — the `FEhistory` read
- `app/…/video/AccountResumePositions.kt` — the seam and the live `watched` map; `HeldAccountPositions.kt` beside it holds
  the five-minute cache, the back-off after a failed read, and the clearing at sign-out
- `core/domain/…/AccountProgressOutbox.kt` — the outbox port and `PendingAccountProgress`
- `core/domain/…/AccountAwarePlayState.kt` — the row rule, built on `resumeFrom`
- `core/database/…/RoomAccountProgressOutbox.kt` — Room v20 (`account_progress_outbox`)
- `app/…/video/ProgressOutboxDrain.kt` — the only thing that talks to the account; `OutboundSyncStatus`,
  and the rule that one video's verdict is not the sender's
- `app/…/video/WatchHistorySync.kt` — decides WHEN; records and kicks, never sends

## Tests

- `ResumeChoiceTest` — 22 cases, among them: only-local, only-remote, remote ahead, remote behind, a lead inside
  one percent, a short item's floor, an unknown duration, and the four for old news (a figure already
  acted on losing, the same numbers without it still winning, a moved figure still winning, and
  nothing local to protect). Proven to fail with the rule removed: `expected:<0> but was:<77700>`.
  Plus the 10% floor (2026-09-23): not a position with nothing here or a small position here, 11% still
  a position, 0.1.496's own figure being the floor, an adopted floor being no position, this device's
  own tenth being kept, and an adopted floor giving way to real progress. The old-news cases moved to 27% so they still
  reach the rule they test; at 10% they would pass without it.
- `AccountResumePositionsTest` — the fall-through for anything YouTube never saw, the cache, a
  failed inbound read still resuming locally, and the three for 0.1.496: a rewind surviving a figure
  that cannot move, progress made elsewhere still overruling one, and what was acted on outliving
  the instance that used it; and 0.1.514 end to end, the floor neither moving a six-second video nor
  overwriting its local position (red with the floor check disabled)
- `RoomPlaybackProgressStoreTest` (instrumented) — a rewind below the floor moving an existing
  position, a trivial position still creating nothing where there is none, and a short replay not
  un-playing a played item. Proven red: `expected:<1144> but was:<11273>`
- `RoomReconciledAccountProgressTest` (instrumented) — remembered, latest-per-item, unknown is null
- `RewindIsRememberedTest` (instrumented) — the real player and the real store: a seek is written
  down well inside the five-second tick, and a rewind to the start replaces a position the floor
  used to protect. Proven red with the seek save removed
- `VideoTileParserTest` — the positions read out of a **real captured history response** from Dewi's
  account, including the 13%-of-1:44:13 tile the outbound proof came from

- `ProgressOutboxDrainTest` — held when the sender is down, sent the moment it works (as *finished*
  where it was), a failed session re-attempted next drain, a working one opened once, the status a
  report needs, a kick mid-drain not lost, and eight for 0.1.496: an untrackable video not blocking
  what is behind it, a failing row sinking rather than being dropped, one that starts working again
  still being sent, nothing lost when every row refuses, enough failures to end one pass not ending
  the next, a sender failure sinking its row too, a newer position keeping the attempts already
  made, and a pass staying bounded on a large backlog. Five of them proven red against the old
  drain, including `expected:<[bad1, bad2, bad3]> but was:<[bad1, bad2, bad3, good1, good2]>`
- `OneUntrackableVideoDoesNotBlockTheOutboxTest` (instrumented, live, manual) — the same thing
  against the REAL account: a dud ahead of a real row no longer stops the real row reaching YouTube
- `WatchHistorySyncTest` — unchanged assertions, now read through the outbox + drain as wired in the app
- `AccountAwarePlayStateTest` — the Sutton case and its neighbours
- `RoomAccountProgressOutboxTest` (instrumented) — latest-per-item, and a send never deleting a
  record written while it was in flight

**Not covered:** that YouTube itself honours what we send. That was verified by hand (above) and
cannot be a test — it is an assertion about someone else's server.

## Resuming a paused item takes the account's newer place (2026-11-06)

Report 0.1.859: a video watched to about 66% in Chrome sat paused in Totum for 45 minutes at 1040s while the
history poll logged `efnEcbHnRa0=1501s/2275s`. It resumed from 1040s (then rewound) and reported 965-1025s back to
the account. The account's position was compared only when an item STARTED (`resumePositionMs`), never when a paused
one played again.

Now a resume after a pause of 3 s or more, and the first play after the app is reopened on a paused item, asks the
same rule as a start (`resumeFrom`, with the player's own position as the local side). When the account is ahead by
more than its one-percent granularity and its figure is not one already acted on (`REMOTE_IS_AHEAD`), the player
seeks there, the figure is adopted and recorded as acted on, and a toast says
"▶️ Carried on from 25:01, watched elsewhere". Everything else stays put: a figure already used is old news, so a
deliberate rewind still sticks and reaches the account (`HttpYouTubeWatchHistoryTest`), a seek made while paused is
never overridden, a finished item, a live stream and a quick pause are not asked, and an unsigned or offline device
simply has nothing newer to offer. The history is re-read first when its copy is over five minutes old (the same
1.5 s bounded wait as a start), so a 45-minute pause sees the browser's progress.

The seam is pillar-neutral: `PlaybackProgressStore.watchedFurtherElsewhereMs` answers null by default, and only the
account-aware store (YouTube items) has anything to say. `Media3PlaybackController` seeks and emits
`PlaybackEvent.CarriedOn`; `PlaybackQueue` turns it into `QueueNotice.CarriedOn`, shown by the existing
`TellQueueNotices`.

| Line | Answers |
|---|---|
| `[yt-sync] resume of <id> carries on at Nms / stays put - <why> [playingAt=… paused …ms youtube=… of … alreadyUsed=…]` | which side won on a resume, and on what |
| `[yt-sync] resume of <id> not carried on - finished here …` | why a finished item was left alone |
| `[playback] <id> carried on to Nms from Nms: watched further elsewhere [resumed at …]` | that the seek happened |
| `[playback] <id>: not carried on to Nms [now=… at=…]` | that the answer arrived too late to use |
| `[playback] <id> resumed at Nms: nowhere else was it watched further` | that the account was asked and had nothing newer |
| `[playback] connected with <id> already loaded and paused at Nms` | that a reopen is watched for |

Tests still owed (code first, 2026-11-06): `AccountResumePositionsTest` cases for the resume (ahead and newer carries
on and is recorded; a figure already acted on, behind, a finished item and a 10% floor do not; the same figure is
never carried on to twice), seen red against the old code; `ResumeRewindTest` cases for the new callback (a long
pause asks, a quick pause, a seek while paused, another item, a live stream and a reopen do not or do as above);
`HttpYouTubeWatchHistoryTest:175-193` must stay green (pinned as unchanged).

## Seeking overrides a cached account figure before its first resume (2026-10-05)

Report `20261004T064739-53c7e60a`, v0.1.558 / `73b5db8`: a seek from 57,119ms to zero was
saved with `BY_SEEKING`. On switching away and back, resume chose YouTube's cached 3,038,880ms
because that figure had never been recorded as acted on. The local zero was correct; the previous
fix only reconciled account figures when a resume had already read one.

`AccountPlaybackProgressStore` now records the currently cached account figure as overridden when
saving a deliberate seek, before writing the local position. It asks no network question. A later
changed account figure still gets its normal hearing, and ordinary position ticks do not override
the account. The reconciliation survives process death through the existing Room store.

`[yt-sync] seek overrides cached youtube=…ms for …; it is now acted on` is the evidence in the next
phone report. Coverage: `ASeekOverridesTheCachedAccountTest` (the reported sequence, restart, changed
remote progress, ordinary saves) and the real-store case in `AccountResumeSurvivesTheProcessTest`.

## A failed read is not an empty account (2026-12-24, [ADR 262](../adr/0262-a-saved-place-a-download-part-and-a-server-job-each-say-what-they-know-so-an-older-or-failed-answer-cannot-replace-a-newer-one.md))

Until now a failed `FEhistory` read put an empty map in place of the positions held, and pages 2 or 3 failing put a shorter one.
The answer now says which it is; what is held stays unless the account is signed out, and a failure is followed by 30 s of
leaving YouTube alone.
