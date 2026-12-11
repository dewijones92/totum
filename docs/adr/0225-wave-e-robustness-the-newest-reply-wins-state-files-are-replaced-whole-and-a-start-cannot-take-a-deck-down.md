---
title: Wave E robustness pack: the newest reply wins, state files are replaced whole, a deck's lock is not held across a lookup, a start that throws is a visible problem, and the crash-log server's tests run in CI
kind: adr
status: accepted
updated: 2026-12-11
---

# 225. Wave E robustness pack

- Status: Accepted (JVM-proved; none of it seen on a real TV or the real Pi)
- Date: 2026-12-08
- Amends: [ADR 213](0213-an-unreadable-saved-file-is-kept-aside-never-overwritten-and-a-throwing-player-callback-cannot-take-the-pi-server-down.md)
  (its two "Not done" items, `decoders.json` and the deck lock held across stream lookups, are done here, and
  `startGuarded` now covers every start)

## Context

A scout's list of robustness faults in the phone's targets code and the Pi server (8 Dec 2026), each checked against the
code before it was taken up. Six items; each has its section below.

## 1. The newest request wins, in the phone's list of targets

`TargetsRepository.refresh` set the list on every `Ok` with no check, so a slow `GET /targets` that was sent first and
answered last overwrote a newer reading. The same hole sat between a poll and a command: a poll sent before a Pause, answered
after the Pause's own answer, put the old "playing" back for up to two seconds.

- **`RequestOrder` (`app/.../targets/RequestOrder.kt`) numbers every request when it is sent** (`issue()`), a poll, a queue
  request and a control alike, and admits a reply only if no reply to a newer request has been applied first. Two rules:
  a whole-list read is dropped when a newer whole-list read has already been applied (a dropped failed read counts as no
  failure and a dropped good read as no success, so a stale failure cannot raise "home devices unreachable"), and
  a target's state is kept as it is when a reply to a newer request for that target has already been applied (a poll keeps
  the newer command answer for that target and takes the rest; a command answer older than an applied one is not shown).
- The caller still gets its own answer back (a queue request's `HomeAnswer` is the Pi's reply, used by `settle`); only what
  the list shows is guarded.
- Sequence is the order requests were SENT from this phone, not the order the Pi handled them, so a reply that is dropped for
  being older is replaced by the next poll two seconds later at the latest.
- Logs, `dewidebug`, `[targets]`: `read #N (why) answered after a newer read had already been applied, so it is dropped`,
  `read #N (why): keeping <id> as it is ...` and `<id>: an answer to request #N arrived after a newer one for it ...`, each
  with the played/starting/at values of both sides.
- `PhoneFileSharing.prepared` moved the phone-file preparation out of `TargetsRepository` into `PhoneFileSharing.kt`, because
  the class was at detekt's `LargeClass` limit; behaviour is unchanged.

## 2. State files on the Pi are replaced whole

`HomeDownloads` wrote `decoders.json` with `File.writeText` and `YouTubeOwnership` wrote `youtube-owner.json` the same way, so
a crash mid-write left a half file. Both now use `writeTextReplacing` (`:lib:common`, ADR 213). The owner record uses
`durable = true`, because a missing or unreadable owner file lets another phone claim the Pi's YouTube sign-in. Every other
`writeText` under `cli/src/main` was read and left: `AskServer` (`--out` for a one-off report), `AskStateCheck` (a developer
tool's output), `SubtitleSidecars` (a derived sidecar that is rebuilt), `WebOsPairing` (a short-lived marker) and
`OwnerOnlyFile` (already a staged file moved over the target, `rw-------`); `UsageLog` and `PlayJournalKeeper` append.

## 3. A deck's lock is not held across a stream look-up

`TargetDeck.startAt` awaited `sounds.streamFor` inside `reachingFirst`'s lock, so a slow extraction (and each unplayable item in
a pass-over run) held every other control on that deck: Pause, Stop and Jump hung for as long as the look-up took. The
4 Dec test of that claim is in `docs/todos/deck-lock-held-across-lookups.md`.

- **The lock is released around the look-up only** (`lookUpWithTheDeckUnlocked`), and taken again (non-cancellably) before
  anything is written. A generation counter (`startGeneration`) is bumped by every start of a look-up and by
  `supersedeStart`, which Pause, Stop and every `finish`, a lost link, a link found gone, a move (Next, Previous, Jump)
  and an accepted run that starts call. A look-up that comes back under an older generation is dropped (`the look-up of <id>
  came back after Nms but was superseded meanwhile ... dropped, nothing is played from it`), whether it found a stream or threw,
  so a stale failure cannot put a problem on a deck that has moved on. `resolving` names the look-up in flight.
- **Newest wins, as before.** A Jump during a look-up starts its own look-up and the earlier one is dropped; a Pause during
  one stops the player, puts the place on the item that was about to start (so Play starts it from 0) and hands the link
  back, because the next item never loaded and the old one is dead; a Stop leaves nothing playing.
- **Controls that do not change what plays do not supersede it.** Repeat, captions, seek, volume and sleep arming are answered
  at once and the start goes on. A sound change during a look-up only records the sound (the item about to start takes it: it
  is read after the look-up) instead of restarting the old, ended item. Removing the item being looked up carries on with
  whatever now sits in its place; an item that moved is found again by id.
- **Things that read a deck mid-look-up leave it alone.** An end event while a look-up runs is the old item's again and is
  ignored (it would otherwise advance a second time); the 30 s progress tick, the stall watch and a move's progress report skip
  while `resolving` is set, so the dead item's position is not reported as progress or judged a stall.
- Cost of the design: a look-up that never returns keeps its coroutine until the caller gives up, and `resolving` stays set
  until it is superseded; Pause, Stop, Jump and a new run all clear it. Cancelling a hung extraction is not done.
- Tests: `TargetDeckLookupLockTest` (6), each answering within 2 s while a look-up is held, seen red at the "did not answer
  within 2000ms: it is waiting behind the look-up" assertion before the change.

## 4. Every start goes through `startGuarded`

ADR 213 guarded the pending-start and item-ended paths only. A Next, a Play from the saved place, a sound change, and the
removal of the playing item (by index or by id) called `startAt` directly, so a throw from a stream lookup left the control
failing with a 500 and the deck half moved (place forgotten, `playing` still true). All five now call `startGuarded`
(`TargetDeckGuardedStartTest`, one test per path, seen red at "the control threw out of the deck").

`startGuarded`'s catch now also stops the player and clears the loading hold, because a start that threw before
`player.play` leaves the device playing the item the deck is about to call stopped (the same as the pass-over loop, which
stops the player when every later item is unplayable). The warning names the item, whether it was playing and the queue
position, and the problem shown is `COULD_NOT_PLAY` naming the item whose start failed.

## 5. The device power tests run on a virtual clock and start no watcher

`DevicePowersTest` "wake-on-LAN goes first, then ... CEC" failed now and then. `SteppedPower` and `CecNudge` already took an
injectable `pause` and `clock`, but `DevicePowers` never passed them, so the test ran on the wall clock: a 1.5 s wake budget,
a real 1 s poll, and a CEC cycle (sleep key, settle, wake key) that on a loaded laptop took longer than the budget. A test
that puts 1.8 s of real time inside the CEC step failed on every run. `PowerTiming` now carries `pause`, `clock` and
`watches`; `DevicePowers` hands the first two to both classes, and the test's timing keeps a virtual clock that only `pause`
advances, so time spent inside a step costs nothing and the budget still runs out when a TV stays dark (the "stays dark" and
the "skipped, too soon" tests keep their meaning).

A second cause showed up while proving it: every `SteppedPower` starts a daemon thread that polls the TV every 5 s for the
life of the process, and in the suite those threads outlive their test and log into the next test's sink (a stray
"ON -> ASLEEP" made a "once per change" test count two). `watches` (true in production) is false for the tests' power.
`DevicePowersTest` has a test for each: the slow-CEC wake (seen red: `ensureAwake` was false) and the watcher count (seen red:
one more `device-power-` thread after building a power).

## 6. The crash-log server's tests run in CI, and one was a time bomb

`tools/crashlog-server/tests` (135 tests) was run by hand only, so nothing noticed
`test_the_bookmark_target_is_only_ever_a_redirect` going red. The test was wrong: it built phones at a fixed 14 Nov 2026 clock
but asked `screen_target()`, which read the real clock, so once 75 minutes had passed the phone was stale and the answer was
"choose", not a redirect. The server was right. `screen_target(now=None)` now takes the clock and the test passes its own.
`.github/workflows/crashlog-server.yml` runs `python -m unittest discover -s tests` (the suite is `unittest`, not pytest) on
Python 3.14, as the image does, on a push or pull request that touches `tools/crashlog-server/**`, with fastapi and httpx
installed so no test is skipped.

## 7. Removing the paused item unloads it, and Play starts what followed it

`TargetDeck.remove` and `removeIds` restarted only when the removed item was playing. Removed while paused, the item stayed
loaded on the TV, the queue's place moved to the item BEFORE it (the anchor), and the next Play started the anchor from 0:
the previous item replayed. Now a paused current item that is removed (by index, or by id with or without `stopIfCurrent`)
empties the device through `finish` (player stopped, link handed back, place forgotten), and Play starts the item that
followed it (`placeToStartFrom`: the place plus one when no item is current, the current one otherwise).

The anchor lived only in memory, so after a Pi restart the place was -1 and Play started from the head of the queue. `save()`
now writes it (`TargetState.anchor`, encoded only when set, so the phone never sees it) and `restore()` puts it back when the
item is still queued. Seen red: the removed item was still loaded (`player.stopped` false); after a restart Play started `a`
where `d` was expected.

## 8. A sound change while paused is applied by the next Play

A sound change on a paused deck was shown and saved but never reached the device: Play only un-paused the old stream. The
deck now remembers the sound the loaded item was started with (`loadedSound`); a Play whose sound differs restarts the held
item at the saved place with the new sound, and one whose sound was changed and changed back just resumes. Seen red: no new
`PlayRequest` after Play (2 requests where 3 were expected).

## 9. Five edge cases from the review of the deck

- **a. A sleep timer "after this item" stops the deck when the item failed (not changed).** `stoppedBySleepTimer` does not
  look at `failed`. Whether a failed item should count as "the item ended" is a product choice, not a defect I can show
  red: stopping keeps the promise "do not keep playing after this", skipping to the next item would not. Left as is and put
  to Dewi; decided in section 11 (it still stops, and the failed item stays the place).
- **b. `ended` is persisted.** After a Pi restart a deck whose queue had run out read as loaded and paused, so "After this
  one" and "End" only queued instead of starting. `save()` writes `TargetState.ranOut` (only when true) and `restore()`
  reads it back. Seen red: End after a restart played `a` again where `b` was expected.
- **c. mpv's natural end racing a Jump or Next (fixed).** The Chromecast helper compares the media id of an idle report
  (`PyCastControl.endsLoaded`) and Kodi, Jellyfin and DLNA share `RendererWatch`, which compares a generation inside its lock
  before it reports an end. Only `MpvPlayer` checked `process === started` and then acted outside any lock, so a natural
  exit seen a moment before `launch` replaced the process cleared the NEW process (`process = null`) and reported the old
  end; the deck then advanced past the item it had just started, and Stop could no longer reach mpv. `launch`, `stop` and the
  exit thread now share one monitor and the exit thread re-checks inside it. Seen red through a seam (`exitObserved`) that
  holds the exit thread between its check and the clearing: Stop did not reach the second item's process. Not closed: the
  deck receives an end asynchronously (`guarded.launch { deck.ended }`), so an end delivered a moment before a start can
  still be handled after it, and the deck cannot tell whose end it is without every player naming the item.
- **d. An end during a pending start is ignored.** `endedLocked` started the next item while the waiting start was still
  pending, and the pending start then started again (a double start, with `startAtMs` ignored by the first). An end that
  arrives while a start waits is the old item's, so it is logged and ignored. Seen red: 3 starts where 2 were expected.
- **e. The plays journal does not give a number out twice.** A failed append logged and carried on, and the header's high
  water mark is rewritten only on a prune or a load, so after a restart `nextSeq` could be a number a phone already held as
  its cursor and that play was never collected. A failed append now rewrites the whole file (header and all), through the
  replacing writer. Seen red: the new play was not returned to a phone whose cursor was 2. A crash in the middle of an append
  is not covered (the header would need to reserve numbers ahead, which changes what a restart numbers next).

## 10. A reload that has not moved off its start place is a load, not a picture stall

Dewi's report of 8 Dec 2026 (19:39 on the LG): two quick sound changes each reloaded the stream from 129162 ms, the second took
more than 10 s to start, and the deck's picture judge said `STEP_DOWN (target says playing but the position is frozen
(positionMs=129162 idle=10003ms))` and sent "📉 LG TV's picture kept stalling, so it is now sent at 720p". It was a load: after
the 720p reload the position moved at once.

- **`PictureStallJudge.loaded(atMs, fromMs)`** (`:core:cast`) is called by the deck after every (re)load: a start, a sound
  change, a move, and the reload a step-down itself causes. Until the position moves off `fromMs`, or 45 s
  (`START_TIMEOUT_MS`, its own timeout, longer than the 10 s window) pass, the verdict is the new `Kind.STARTING`
  (`⏳ starting: loaded from 129162ms 10003ms ago and the position has not moved off it yet, so it is a load and not a
  stall`) and nothing is judged. When the position moves off it, the ordinary 10 s freeze rule applies from there; when 45 s
  pass without a move, a never-starting stream is stepped down as before. A position that was never at `fromMs` (an item the
  receiver reports elsewhere) is judged exactly as it was.
- **The deck's own 20 s "STALLED" problem** is held back in the same way while the judge says STARTING, so a slow load does not
  show "stalled" either; it counts from the end of the start window. Audio-only items never reach the picture judge and keep
  the old stall rule.
- **Does a step-down ceiling stick?** Checked in `CastStreamServer`: the ceiling is held per stream id (`label|item`), is kept
  only for the step-down reload itself, and is removed by the next ordinary load of that stream (a sound change, a restart, a
  Jump back to it). It is in memory, so a Pi restart forgets it, and another item has another id. So a wrong step-down could
  not reach later items or sessions; it lasted for the rest of that item, or until its next reload. The fix is at the source,
  so no "proved false later" undo exists: moving at once after a step-down is what a real step-down looks like too.
- Not done (the two quick sound changes coalescing into one reload): needs a short settle delay before a sound change
  reloads, which makes every sound change take effect later and changes the contract `TargetDeckLoadingPlaceTest` pins
  (two changes, two reloads, the second reading the first's asked-for place). Decided in section 12.
- Tests: `TargetDeckPictureStepDownTest` (3 new, seen red at the "0 steps" assertions: a load on its start place for 12 s, the
  same after a sound change, a load that moves after 12 s) and the existing second-step test now needs the start timeout;
  `PictureStallJudgeTest` (4 new). A report shows `picture judge says STARTING (...)` and, after the timeout or the first move,
  the next verdict.

## 11. A sleep timer "after this item" still stops the deck when the item failed, and the failed item stays the place

Item 9a above was left open. Dewi delegated the choice on 9 Dec 2026 ("decide the right behaviour"), so this is **Claude's call, for him to
overturn**. The timer's promise is "nothing plays after this item", and someone asleep wants silence (and the TV off, when "🔌 Stop and
switch off" is on) whether or not the last item played to its end, so **a failed last item still stops the deck**; skipping on to the next
item would break the promise. What was wrong was what the stop did to the place: `stoppedBySleepTimer` moved the place on to the item after
it, so Play in the morning started the following item and the one that never played was skipped without ever having been heard (an
audiobook chapter, say). And on a failed LAST item of the queue it marked the queue as run out.

Now, for a failed item, the place stays on it (`currentIndex` is not advanced and the queue is not marked run out), so Play tries it again
from 0; the "could not play" problem is still shown; a finished item behaves exactly as before (the place moves to the next one). One
line says which it was: `dewidebug <id>: the sleep timer stopped the deck after "<title>" which FAILED, so the failed item stays the
place (Play tries it again)` or `... which finished, so the place moves on to <index>`. Seen red: after the failed item `deck.state().at`
was 1 where 0 was expected (the first assertion to fail; the later ones in that test only ran after the fix). The second test, a
failed last item that Play then retries, passed before and after: it guards the new `ranOut = !failed && ...` rule rather than
proving a bug.

Not changed: an earlier failed item of a timer's group is skipped as any failed item is (the stop is only at the timer's last item), and
the fade, the volume put-back and "switch off" are the same for a failed item as for a finished one.

## 12. Two quick sound changes are not coalesced

Dewi's condition (9 Dec 2026): coalesce only if a 300 to 500 ms settle is clean and testable on a virtual clock. It is not: the deck's tests
that change sound (18 calls in 7 classes) are all `runBlocking` on the real clock and assert the reload straight after the control,
`TargetDeckLoadingPlaceTest` pins "two changes, two reloads", a pending reload would be a third waiting state (beside `pending` and
`resolving`) for Pause, Stop, Next, Jump, Remove, Seek, a natural end, a lost link and a restore to each cancel or keep, and every single
sound change would take effect 300 to 500 ms later to save one reload on a rare double tap, whose harm (the wrong 720p step-down) section
10 already fixed. Skipped, with the cheaper option (the phone's sound tile sends one control for two taps inside about 400 ms) written
in [`docs/todos/coalesce-quick-sound-changes.md`](../todos/coalesce-quick-sound-changes.md).

## 13. A control that arrives during a look-up sees the item being started as the place (pack H, 11 Dec 2026)

The end-of-batch review found that section 3 left the queue's place on the OLD item while a look-up ran: a Jump, or a Play on an
idle deck, had not yet moved `currentIndex`, so a control that placed against it put things in the wrong spot.

- **Found, seen red.** Playing `a` in `[a, b, c]`, a Jump to `c` with `c`'s look-up held and then Play next `x` gave
  `[a, x, b, c]` (`expected:<[a, b, c, x]> but was:<[a, x, b, c]>`). On an idle deck, a Play of `a` with its look-up held and then
  Add to the end `b` found no current item, so the Add "started a run" and took over (`expected:<[https://sound/a]> but
  was:<[https://sound/b]>`).
- **`acceptLocked` now treats the item being looked up as current.** When `resolving` names an item that is not at
  `queue.currentIndex`, the index is moved to it (found by id, nearest the old place) before `placingRun` and before the
  "is something loaded" test, and an `ended` flag left from before the start no longer counts (`currentEnded = ended` only when no
  look-up runs). It is the same move `pausePlaying` already makes, so Pause, Play next, Add and Replace agree on what "current" is.
  Logged: `dewidebug <id>: <mode> arrived while <item> (#n) is being looked up, so that item is the place, not #m [playing=...]`.
- **`startGuarded` names the item whose start threw.** Its catch used the index the start began at, so a Next that passed over
  an unplayable `b` and then threw on `c` showed the problem on `b` (`expected:<c> but was:<b>`). `startAt` now records the index it
  last tried (`attemptedIndex`, reset at the start of every guarded start); the warning, the `COULD_NOT_PLAY` problem and the loading
  hold use it, and the warning still says where the start began.
- Tests: `TargetDeckLookupLockTest` (2 new) and `TargetDeckGuardedStartTest` (1 new), each seen red on the assertions above.
