---
title: A yellow banner hides itself after five seconds and a red one stays
kind: adr
status: accepted
updated: 2026-12-25
---

# 255. A yellow banner hides itself after five seconds and a red one stays

- Status: Accepted
- Date: 2026-12-18
- Extends: [ADR 51](0051-a-polite-youtube-client.md) (the YouTube back-off banner),
  [ADR 241](0241-automatic-downloads-pause-under-2-gb-free-the-weekly-tidy-frees-played-downloads-and-the-channel-freshen-works-in-slices.md)
  (the downloads-paused banner), [ADR 235](0235-the-pi-and-phone-say-when-they-drift-and-share-resume-pre-summaries-and-an-inbox.md)
  and [ADR 240](0240-one-seam-for-notification-and-intent-identity-one-for-feed-dates-validated-podcast-refreshes-and-a-pi-too-old-says-so.md)
  section 8 (the Pi version line on the home banner)
- Related: [ADR 61](0061-the-ui-does-no-work-per-playback-tick.md) (nothing animates unseen, no work per tick)
- Source: diagnostics report `20261218T123216-73fc5b58`, finding #336. Dewi's phone report said the yellow "🏠 Home server"
  banner (the Pi and the phone on releases far apart) sat across the top of every tab, and asked for it to hide after a
  few seconds, the same size otherwise. Asked which banners and how long, he decided: **"Yellow ones, 5 s"**. The number
  5, which banners, and that the look does not change are his. The orchestrator's calls on review: keying on which
  problems a banner shows rather than its words, a problem going away never bringing a hidden banner back, counting the
  5 s only while the banners are on screen, handing the status-bar padding over only once an exit has finished, counting
  a restart apart from a first show, and removing `Politeness.bannerUp()`; then, on a further review, writing the
  background cover from a lifecycle observer rather than recomposition, and timing the countdown with a monotonic clock.
  Counting the app being in the background as
  covered, beside the full player, the Shorts reel and a page over the shell, is the builder's call (the same unseen 5 s
  in another form); so is every other shape below.
  Since #90 only a Pi that is *behind* the phone raises the yellow line; a newer one leads to the red out-of-date banner,
  which never hides.
  It was numbered 251 until 2026-12-24, when ADR 251 (the player's padlock) had reached main first.

## Context

`StatusBanner` is the one banner under the shell's header. Three things used it through a thin wrapper each (`PoliteBanner`,
`DownloadRoomBanner`, `HomeProblemsBanner`), stacked by `ShellBanners` (`ui/common/PoliteBanner.kt`) on every tab: the
YouTube back-off banner, the "automatic downloads paused for room" banner and the home server banner. All three are yellow
(`tertiaryContainer`) unless `broken`, which only the home banner can be (a problem whose severity is `BROKEN`), and then
red (`errorContainer`). A yellow banner is a fact to know, not something broken, and it stayed up for as long as its cause
lasted, which for a Pi 31 releases behind is days.

## Decision

**Every yellow (warning, not broken) `StatusBanner` hides itself after it has been on screen for 5 seconds. A red one stays
up for as long as the problem lasts, as before. Size and look are unchanged.** One implementation, in the seam:

- **`BannerVisibility`** (`ui/common/BannerVisibility.kt`) holds, per banner tag, the set of problems that hid, as snapshot
  state, so `ShellBanners` can read it. `BannerContent(identity, title, lines, broken)` is the message, and **hidden-ness is
  keyed on its `identity`, the set of problems it shows, not on its words** (see "What counts as the same banner" below),
  so:
  - the same problems after a recomposition or a tab switch stay hidden (the state is one per shell, not per tab);
  - the same problem in new words (a number ticking inside it: the free space in the downloads banner, "Only N GB free",
    or the Pi's version) stays hidden if it had hidden, and if it is still up its text updates at once and it hides 5 s on
    screen after it first appeared, not 5 s after the new words;
  - a problem going away keeps a hidden banner hidden, and so does that problem coming back, as long as it was in the set
    that hid; only a problem that was not in that set, a kind change of the YouTube banner, a YouTube problem renewed
    after its end, or turning red shows it again;
  - a banner that goes away entirely and later comes back is shown again (its entry is forgotten when its content is
    `null`);
  - a warning that turns red shows and stays (a broken banner is never hidden); one that turns back to a warning shows
    again.
- **The 5 s count only while the banners are on screen.** `StatusBanner` reads whether it is covered from the shell's one
  "is the shell covered" state, `LocalAnimationsHidden` (ADR 61), which `AppShell` now sets when the full player, the
  Shorts reel **or a page over the shell** (`ShellOverlays`: a channel, podcast or playlist opened from a row, an opaque
  full-size surface over the scaffold) is open; before this change it left the page out, so the equaliser also stops
  dancing under a page now. The app being in the background (its lifecycle below `STARTED`) counts as covered too. The
  countdown pauses while covered and resumes with what was left; a banner that appears while covered is "not yet seen"
  and its 5 s start when it is first on screen. A banner can still hide while covered when its 5 s end at the moment it is
  covered.
- **The cover is one `StateFlow` with two writers.** The player, reel or page part changes through composition while the
  app is visible, so a `SideEffect` writes it after each recomposition. The background part is written by a
  `LifecycleEventObserver` (`followLifecycle`, added in a `DisposableEffect`) on each lifecycle event, **not** through
  recomposition. The reason is reasoned from the Compose source, not observed: the window's recomposer appears to pause
  once the app drops below `STARTED` (ADR 61: frame-bound work stops in the background), while the countdown's
  `withTimeoutOrNull` is not frame-bound, so a background state read through recomposition (the first cut on review)
  would likely never have been written and the banner would have hidden unseen. The design does not depend on that
  reading: the observer writes the cover whether or not the recomposer pauses. A phone report proves it in the wild: a
  `countdown paused: covered, N ms of its 5 s left` line with `covered=app-in-background` in a banner's log. No emulator
  check was made, because no debug hook raises a banner. Both writers go through one function,
  `bannerCoverOf(shellCovered, lifecycleState)`: covered by the shell wins, then the background, else not covered.
- **Three effects, no ticker.** `StatusBanner` runs `LaunchedEffect(banners, tag, content?.identity, content?.broken,
  banners.ends[tag]) { banners.watch(tag, content, cover) }`, which logs the appearance, waits with `withTimeoutOrNull`
  for the time left or for a cover (whichever comes first), then hides; `LaunchedEffect(banners, tag, content) { banners.reworded(tag, it)
  }`, which only records and logs new words for the same problems and starts no timer; and the exit watcher, a
  `snapshotFlow` over the banner's `MutableTransitionState` that calls `exitFinished` once an exit is idle. Covering
  pauses the countdown without restarting the first effect. A different set of problems restarts the first effect (the
  old wait is cancelled); new words restart only the second. **What runs while a banner is hidden or red:** the first
  effect has returned (a hidden banner's wait ended; a red one never starts one); the exit watcher stays suspended in
  its collector and wakes only when the transition changes (twice per exit or re-show); the rewording effect runs once
  per new content, records it and returns; and the cover's `SideEffect` (once per recomposition of the banner) and its
  lifecycle observer (once per lifecycle event) each write one value. No timer, no frame callback, nothing per playback
  tick. (The YouTube banner reads the clock to expire its own back-off, in `politeBannerContent`: it wakes at the
  earliest pending end, below in "When a YouTube slow-down or back-off ends", and not at all when none is pending.)
- **Two clocks, one for each job.** The countdown measures time on screen with a monotonic clock (`elapsedClock`,
  defaulting to `SystemClock.elapsedRealtime`), so the wall clock jumping forward (a time-zone or network time change)
  does not hide a banner early. The wall clock (`wallClock`, `System.currentTimeMillis`) only stamps the times in log
  lines and the `banner.<tag>` state, through the existing log-time formatter: `BannerVisibility` takes `formatTime` in
  its constructor, defaulting to `Breadcrumbs.formatTime` (`:lib:common`, `HH:mm:ss.SSS`, the one the crash report and
  the Diagnostics screen print log lines with), so a test can pin it; there is no second formatter.
- **The status-bar padding follows what holds the top.** `ShellBanners` builds each banner's `BannerContent` once
  (`politeBannerContent`, `downloadRoomBannerContent`, `homeProblemsBannerContent`) and hands it to `StatusBanner` and to
  `banners.holdsTheTop(tag, content)`; the three wrapper composables are gone, since each only named a tag. A banner holds
  the top while it is up **and while its exit is still running**: `hideAfterTimeout` marks it leaving in the same write
  that hides it, and `StatusBanner` calls `exitFinished` when its `MutableTransitionState` is idle and gone (read through
  `snapshotFlow`, which changes twice per exit, not per frame). So when the first yellow banner hides, the next one down,
  then `PlayOnRow`, then the screen, takes the status-bar padding only once the first has finished shrinking, and the
  content below does not jump while two banners pad the status bar. The banner's own visibility reads `isUp`, the padding
  reads `holdsTheTop`, and both rest on the one hidden state. This also ends a small mismatch: the YouTube banner's padding
  used `Politeness.bannerUp()`, read outside Compose state, while the banner itself read the clock every 15 s; both now read
  the one content, and `bannerUp()` is gone (its test now checks `Politeness.quiet`, which ready-ahead still uses).
  **Amended 2026-12-25:** when nothing holds the top, `ShellBanners` itself keeps the height of the status bar, not the
  screen's Scaffold. The device row was drawn under the status bar after the Material3 1.5.0 update: the Scaffold used to
  treat a top bar of height 0 as no top bar and kept the distance itself, and now does so only when the slot emits
  nothing. The minimum adds nothing to a banner, which pads the status bar inside its own height.
- **Motion** is the repo's usual banner/filter motion (`ListFilter`): `AnimatedVisibility` with `expandVertically() +
  fadeIn()` and `shrinkVertically() + fadeOut()`. **The enter animation plays only when a hidden banner shows again** (a new
  problem): a banner's first appearance, and its return after the shell left the screen, start fully shown with no
  animation, as before this change. While the shell is covered (`LocalAnimationsHidden`, ADR 61) both are `None`: nothing
  animates unseen. A banner that simply ends (its content becomes `null`) leaves at once, as before.

### What counts as the same banner

Keying on the exact words (the first cut of this change) brought a hidden banner back whenever a number inside it moved:
the downloads banner's title carries the free space, which is re-read every minute; the Pi's disk problem says "Only N GB
free"; the Pi version line said how many releases apart (it gives no count since #90). Each would have shown the banner again for 5 s with nothing new to
know. On review, before it shipped, the orchestrator settled it: **key on which problems it shows, not its wording**, and
then, on a second review, **a problem going away must not bring a hidden banner back**. Each builder gives its content a
`BannerIdentity`, a set of problem names:

| Banner | Identity | So a hidden banner shows again for |
|---|---|---|
| Home server (`homeProblemsBannerIdentity`) | the set of its `HomeProblem.key`s | a key that was not in the set that hid (a stalled download finishing, or a filing note clearing, keeps the Pi version line hidden) |
| Downloads paused for room | `paused-for-space`, a constant | nothing: only the banner going away and coming back |
| YouTube back-off | `slow-down@<since>`, `bot-signed-in@<until>` or `bot-signed-out@<until>`: the kind and its generation (below) | a change of kind (a 429 slow-down, a "not a bot" back-off signed in or signed out), or a new generation: one renewed after its end |

A severity worsening shows it too: `HomeSeverity` has two values, so a worse severity is `BROKEN`, which makes the banner
red, and a red banner is never hidden; that is why the identity carries the keys alone. The set that hid is kept until the
banner goes away entirely, so a problem that clears and comes back within that time stays hidden.

**An end in the background counts too** (2026-12-24, found by the review of #73). The banners' content is collected with
the lifecycle, so it stops being read while the app is in the background, and a room pause or a home problem that ended
and came back there looked as if it had never ended. `RecordRoomAndHomeEnds` therefore collects those two sources without
the lifecycle and records each end (`gone`); `BannerVisibility.ends` counts them, and a new count starts the banner's watch
again, so it shows for its own 5 s on return. The YouTube banner needs none of this: its generation (below) covers it.

The words still update live: while a banner is up its text changes at once, and while it is hidden the new words are kept
for the next time it shows and for the log.

### When a YouTube slow-down or back-off ends

**A YouTube slow-down ends when its `untilMs` passes, and a bot back-off when its `until` passes.** That is the end of
the problem, as a home problem clearing is: the content becomes `null`, `gone` is recorded, and a fresh 429 or bot check
after it shows the banner again for 5 s. A renewal before the end (a 429 during a slow-down, which moves `untilMs` on)
is the same problem continuing and stays hidden.

The first cut sampled the clock every 15 s, so the outcome depended on timing (found by CodeRabbit on its re-review of
#73, comment 4980692139; the fix below is the orchestrator's choice): a slow-down that ended and was renewed by a new
429 inside one 15 s gap never made the content `null`, so the problem never ended and the renewed warning stayed
hidden, while the same renewal with a sample in the gap showed it. Now `politeBannerContent` reads the wall clock
through `Politeness.now` (`System.currentTimeMillis` by default, injected by tests) and its effect, restarted whenever
the slow-down or the back-off changes, sleeps until the earliest pending end, re-reads the clock there and returns once
nothing is pending. The 15 s is kept only as a cap on one sleep (`WALL_CLOCK_CHECK_MS`) while an end is pending,
because the two clocks differ: the ends are wall-clock times, while `delay` runs on a clock that stops while the phone
sleeps, so one long sleep could wake well after the end; the cap bounds that to 15 s of awake time. Nothing else needs
the refresh: the banner's words show the end as a fixed `HH:mm` and change only when the value does.

**A renewal after the end is a new problem even if nobody saw the end** (CodeRabbit, comment 4982759864; the
generation is the orchestrator's suggested shape). The wake-up above cannot see an end that falls while the phone
sleeps: if a renewal arrives before the delayed wake-up, the content never becomes `null` and the banner would stay
hidden. So each problem carries a generation, set by the producer that already decides whether a renewal continues a
problem, and the generation is part of the identity (`politeIdentity(kind, generation)`), so a new generation is not in
the set that hid and the banner shows again:

- **Slow-down:** `SlowDown.sinceMs`. `PoliteGate.tooManyRequests` already asks whether the slow-down it is renewing is
  still running (its `untilMs` after now, on the gate's clock at the 429): if it is, the renewal keeps its `sinceMs`
  (the same problem, the level not raised); if it had ended, the new one starts at now (a new problem, the level
  raised). One rule, in the producer; the banner only reads the result.
- **Bot back-off:** its `until`. `BotBackOff.refused` sets `until` only when no back-off is running (a bot check during
  one is logged "not escalated" and leaves `until` as it was: it cannot be renewed before its end), so each `until` is
  one back-off and serves as its generation.

Both producers log the decision with the values compared: `renewed before expiry: same problem (the slow-down since T1
was due to end at T2, after now T3)` / `renewed after expiry: new problem (the last slow-down ended at T2, at or before
now T3)` / `a new problem: no slow-down before it` on the 429's warning line, and the same three for the bot back-off on
its lines. `polite.slowDown` in the report's diagnostics carries `since` beside `until`.

Each end is logged when it is noticed, with the reason and how late: `dewidebug banner polite-banner: the YouTube
slow-down ended: its end time T passed (noticed at T2, N ms after; it was for HTTP 429 on <call>), so its problem ends
here and a renewed one shows again` (or `the anonymous YouTube bot back-off ended`, `it was for a bot check`), followed by
`BannerVisibility`'s `gone: its problem ended ...` line.

### What "reopened" means

The state is `remember`ed once in `AppShell`, **above** its picture-in-picture early return, and passed down to
`ShellBanners`. So:

- **Shown again:** a new process, or the activity recreated from scratch (the composition and its `remember` are gone).
  `MainActivity` handles orientation and size changes itself (`configChanges`), so a rotation is not a recreation.
- **Not shown again:** bringing the app back from the background (the same composition, nothing was reset), and, for a
  banner that had hidden, entering and leaving picture-in-picture (the shell renders `FloatingVideo` alone for a while,
  but the state sits above that return and survives it; one that had not hidden yet gets a fresh 5 s, below).

**Picture-in-picture.** While the app is a floating window, `AppShell` returns early and `ShellBanners`, with each
banner's effects, leaves composition. Two things follow (the second found by CodeRabbit on review of #73):

- **The countdown does not run.** It is not paused and resumed as under a cover: it is cancelled with `ShellBanners`,
  so a banner never hides while the floating window is up. On return the banner's effect starts again: one that had
  hidden stays hidden, and one that had not gets a fresh 5 s, logged as `shown again: the banners left the screen
  before it hid` and counted in `banner.warningsRestarted`.
- **A problem that ends during it is still recorded.** The picture-in-picture branch of `AppShell` composes
  `ShellBannerEndsInPictureInPicture` beside `FloatingVideo`. It builds the three contents through the same
  `shellBannerContents` that `ShellBanners` uses (the one source; the two are never composed at once, so the problem
  set is never computed twice), and calls `gone(tag, inPictureInPicture = true)` when one becomes `null`. So a hidden
  warning whose problem ends and comes back during picture-in-picture shows again on return, as it would on screen,
  while one whose problem lasted throughout stays hidden. It records ends only: a problem appearing during
  picture-in-picture is first watched when the shell is back.

**Why this and not once per install, or per process:** Dewi asked for it to come back "when the app is reopened", which is a
fresh start of the screen, and a warning he has not looked at for a day is worth five seconds again. Not on every return from
the background: a phone that is picked up and put down all day would show the same five seconds of yellow each time, which is
the nag he is asking us to remove.

### What is logged (the rule: a report must tell that Dewi saw a warning even though it hid)

`[banner]` lines, each with the banner's tag, its problems, `broken=`, the title and the lines (`dewidebug banner <tag>:
<reason> [problems=<a+b> broken=<b> covered=<c>] "<title>" <lines>`), one per decision, never per frame. `covered=` is on
the shown, hidden, paused and resumed lines: `no`, `player-or-page` or `app-in-background`.

| Reason | When |
|---|---|
| `shown: a warning, it hides after 5 s on screen` | a yellow banner appears |
| `shown again: a new problem (was <a+b> broken=<b>), ...` | a problem not in the last set, or back from red |
| `shown: a problem went away while it showed (was <a+b>), its 5 s on screen start again` | fewer problems while up |
| `shown again: the banners left the screen before it hid, ...` | the shell came back before its 5 s ended |
| `first on screen: its 5 s start now` | it appeared while covered and is now uncovered |
| `countdown paused: covered, N ms of its 5 s left` | the shell was covered while it counted |
| `countdown resumes: on screen again, N ms of its 5 s left` | uncovered after a pause |
| `hidden after 5 s on screen` | the countdown ended (with the latest words) |
| `kept hidden: the same problems already hid after 5 s` | the shell re-entered composition with problems that had hidden |
| `kept hidden: no new problem (the set that hid was <a+b>)` | a problem went away, or came back, after it hid |
| `kept hidden: same problem, new wording (rewording N since it showed)` | the words changed while it was hidden |
| `same problem, new wording while covered (rewording N): not yet seen, its 5 s wait` | the words changed before it was first on screen; the state keeps "not yet seen" and `covered=` |
| `same problem, new wording while covered (rewording N): its countdown stays paused` | the words changed while its countdown was paused; the state keeps the pause and `covered=` |
| `same problem, new wording while up (rewording N): the text updates, its 5 s go on` | the words changed while it was up |
| `same problem, new wording (rewording N), stays up: broken` | a red banner's words changed |
| `kept: broken, it stays up as long as the problem lasts` | a red banner appears |
| `gone: its problem ended ...` | the content went `null`, saying whether it had already hidden and whether it was during picture-in-picture |
| `the YouTube slow-down ended: ...` / `the anonymous YouTube bot back-off ended: ...` | its end time passed, logged before the `gone` line with how late it was noticed |

A rewording can come once a minute (the free space), so it is counted, not logged every time: the first rewording since
the banner showed is logged, then every 20th, each line carrying its running number; every rewording also updates
`banner.<tag>` and adds to `banner.rewordings`. The state block's `vitals` carries `banner.<tag>` (the latest state in words,
with the time; "shown at T but covered: not yet seen" for a banner that appeared under the player and has not been on
screen) and the counters `banner.warningsShown` (a first show or a new problem), `banner.warningsRestarted` (the shell came
back before it hid, as after a picture-in-picture round trip; counted apart so one warning is not counted twice),
`banner.warningsHiddenAfterTimeout`, `banner.brokenShown` and `banner.rewordings`, through `Vitals` (the existing
latest-value and counter registry, read by reports and the Diagnostics screen), so a report whose ring has rotated past the
lines can still say whether a banner was showing or had hidden.

### Out of scope

`OutOfDateBanner` carries an install action (Download and install, Obtainium) and is red; it does not change.
`OperationsStrip` is the live progress strip of work the user started, not a status; it does not change. Neither is a
`StatusBanner`.

## Consequences

- **A warning is gone before it is read.** Five seconds is short for a line as long as the Pi one. It is Dewi's number and one
  constant (`WARNING_BANNER_VISIBLE_MS`); the logs and `banner.*` vitals are how a report shows it was on screen.
- **A worse number does not bring a warning back.** Free space falling from 1.4 GB to 0.4 GB, or the Pi falling further
  behind, keeps a hidden banner hidden: only a new problem, turning red or a new launch shows it again. A problem that
  gets bad enough is expected to turn `BROKEN` (red, never hidden); a warning whose number matters more as it grows would need
  its own threshold key, not done.
- **A problem going away while a banner is still up gives it a fresh 5 s.** The first effect is keyed on the set of
  problems, so a smaller set restarts it; it is logged as such. Keeping the time already spent would need the countdown to
  outlive its effect; not done, since it only lengthens a banner that is already on screen.
- **A covered banner waits for as long as it is covered.** A 429 during a long video shows its 5 s when the player is
  closed, however long after. If the back-off has ended by then, the banner has gone and nothing shows.
- **The shell below re-lays-out while a banner shrinks.** The banners are the `Scaffold` top bar, so its height, and the tab's
  content padding, change on each frame of the 5 s hide's exit. One short transition, not a loop, not measured.
- **A hidden banner showing again can still jump once.** The padding handover waits for an exit, not for an enter: when
  a hidden banner above another shows again (a new problem), it holds the top at once, so the banner below drops its
  status-bar padding in that frame while the re-shown one is still expanding. Rare (it needs a lower banner up while the
  upper one is hidden, then a new problem in the upper one) and one jump, not a loop; left as a known consequence, not
  fixed.
- A test that waits on a yellow banner for longer than 5 s now finds it gone: there was none.
- Tests: `:app` `BannerVisibilityTest` (JVM, 34, virtual time with injected clocks: the five seconds not a moment
  sooner; a broken banner never hidden; a warning appearing while covered is not yet seen and starts its 5 s when on
  screen; covering pauses and uncovering resumes with what was left; the app in the background pauses too; the app's
  lifecycle stopping writes `BACKGROUND` through `followLifecycle` with nothing composed, pausing the countdown until it
  starts again; a player over the shell outranks the background, and a removed observer writes nothing; the wall clock
  jumping an hour forward does not eat into the 5 s; a rewording before it was first on screen keeps "not yet seen"
  and its cover, and one while its countdown is paused keeps the pause and its cover; a problem ending during
  picture-in-picture is gone, so its return shows again; the same problems stay hidden and start no timer; a number
  changing inside a problem after it hid keeps it hidden; the same problem watched again in new words stays hidden; a
  problem going away after it hid keeps it hidden, and so does its coming back, while a key outside the set that hid
  shows it; a problem going away while up restarts the 5 s; a rewording while up keeps the first 5 s; a new key
  returns; a rewording for a different problem changes nothing; the home identity is its keys, red is the broken flag;
  gone and back; red and back; banners independent; a polite kind change returns; holding the top until the exit
  finishes; no content; a cancelled wait hides nothing; a restart counted apart from a first show; a stale timeout hides
  nothing; the log lines; the injected log-time formatter; rewordings counted).
  `BannerVisibilityTest` also has a polite problem of a new generation showing again while the same generation stays
  hidden (33 in all), and `:lib:common` `PoliteGateTest` a 429 before the slow-down ends keeping its `sinceMs` and one
  after it ends, with no success between, starting a new one (`BotBackOffTest` already pins `until` unchanged during
  a back-off and new after it).
  Instrumented `WarningBannersHideAfterFiveSecondsTest` (24, a paused clock: a slow-down that ends and is renewed 1 s
  later, inside the old 15 s gap, shows again; one renewed before its end stays hidden past the old end; a bot back-off
  that ends and comes back 1 s later shows again; a bot check during a bot back-off keeps it hidden (`BotBackOff` does
  not move `until` during a back-off, so this is the only renewal before its end there is); a slow-down, and a bot
  back-off, that end in a simulated deep sleep (the wall clock moved past the end without the main clock, so the
  wake-up has not fired) and are renewed before the wake-up show again; the six drive `Politeness`, the gate and the
  back-off from the test's main clock plus that sleep offset; yellow gone after 5 s; red there after 30 s;
  a new problem back; a number changing stays hidden; the room banner's free space changing after it hid stays hidden;
  its new free space shown while up and still gone 5 s after it appeared; the same message rebuilt as a new equal list,
  with a composition count proving it was rebuilt, stays hidden; a problem going away stays hidden; a banner appearing
  under the player gets its 5 s once uncovered; covering pauses and uncovering resumes; partway through an exit only the
  exiting banner pads the status bar; gone and back; yellow turned red; `AppShell` itself, where a tab switch and a
  picture-in-picture round trip leave a hidden warning hidden, which fails if the state lived in `StatusBanner` or
  `ShellBanners`; a hidden room warning whose problem ends and returns during picture-in-picture shown again on return,
  beside the YouTube one whose problem lasted staying hidden; the padding moving to the downloads banner; a reworded
  hidden YouTube banner leaving it there). `DownloadRoomBannerTest` follows the new signature. The orchestrator ran
  them green at `ace193cf9`: 32 JVM and 19 instrumented on the emulator (the 17 in this class and the 2 in
  `DownloadRoomBannerTest`), before the four expiry tests were added. The orchestrator ran those at `125dd70c2`: 23
  instrumented green, and the two that end and come back red against the 15 s sampling (the two renewals before the
  end pass on it, which never got them wrong). The two deep-sleep tests and the generation tests are written to be red
  against `2f90fa544` (one identity per kind, so a renewal the wake-up did not see stays hidden) and are not yet run. Seen red against the code they change: 2 lifecycle tests, under a no-op lifecycle
  observer (at `081993adb`), and the picture-in-picture test, against `f53e37637`'s app code; the rest were not run
  against the old code. The lifecycle test proves the observer writes the background with no
  composition at all, which the `SideEffect`-only first cut could not do (it had nothing outside composition to call);
  it does not prove that the real window recomposer pauses on a phone, nor drive a real activity to `CREATED`. No
  instrumented test was added for it: whether the Compose test rule's recomposer pauses on stop as the window's does
  was not checked, and if it does not, such a test would pass with the first cut too. Not covered: `PlayOnRow` taking
  the padding (it needs a Pi target, absent from the fake container) and the look of the animation.
