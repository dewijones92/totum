---
title: A yellow banner hides itself after five seconds and a red one stays
kind: adr
status: accepted
updated: 2026-12-18
---

# 251. A yellow banner hides itself after five seconds and a red one stays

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
  5, which banners, and that the look does not change are his; keying on which problem a banner shows rather than its
  words is the orchestrator's call on review; every other shape below is the builder's call.
  The ADR number is 251 because 250 is held by an unmerged branch (`feat/pi-updates-itself`).

## Context

`StatusBanner` is the one banner under the shell's header. Three things used it through a thin wrapper each (`PoliteBanner`,
`DownloadRoomBanner`, `HomeProblemsBanner`), stacked by `ShellBanners` (`ui/common/PoliteBanner.kt`) on every tab: the
YouTube back-off banner, the "automatic downloads paused for room" banner and the home server banner. All three are yellow
(`tertiaryContainer`) unless `broken`, which only the home banner can be (a problem whose severity is `BROKEN`), and then
red (`errorContainer`). A yellow banner is a fact to know, not something broken, and it stayed up for as long as its cause
lasted, which for a Pi 31 releases behind is days.

## Decision

**Every yellow (warning, not broken) `StatusBanner` hides itself 5 seconds after it appears. A red one stays up for as long
as the problem lasts, as before. Size and look are unchanged.** One implementation, in the seam:

- **`BannerVisibility`** (`ui/common/BannerVisibility.kt`) holds which problems have hidden, per banner tag, as snapshot
  state, so `ShellBanners` can read it. `BannerContent(identity, title, lines, broken)` is the message, and **hidden-ness is
  keyed on its `identity`, which problem it is, not on its words** (see "What counts as the same banner" below), so:
  - the same problem after a recomposition or a tab switch stays hidden (the state is one per shell, not per tab);
  - the same problem in new words (a number ticking inside it: the free space in the downloads banner, "Only N GB free",
    "N releases apart") stays hidden if it had hidden, and if it is still up its text updates at once and it hides 5 s after
    it first appeared, not 5 s after the new words;
  - a different problem (a new home problem key, a severity change, the YouTube banner changing kind) shows again for 5 s;
  - a banner that goes away and later comes back is shown again (its entry is forgotten when its content is `null`);
  - a warning that turns red shows and stays (`broken` is part of the comparison, and a broken banner is never hidden); one
    that turns back to a warning is a different problem and shows again.
- **One coroutine per shown problem, not a ticker.** `StatusBanner` runs two effects:
  `LaunchedEffect(banners, tag, content?.identity, content?.broken) { banners.watch(tag, content) }`, which logs the
  appearance, `delay(5_000)`s once, then hides; and `LaunchedEffect(banners, tag, content) { banners.reworded(tag, it) }`,
  which only records and logs new words for the same problem and starts no timer. A different problem restarts the first
  effect (the old wait is cancelled); new words restart only the second. Nothing runs while a banner is hidden or red. (The
  YouTube banner already had a 15 s loop that re-reads the clock to expire its own back-off, now in `politeBannerContent`;
  that is unchanged.)
- **Log times come from the existing log-time formatter.** `BannerVisibility` takes `formatTime` in its constructor,
  defaulting to `Breadcrumbs.formatTime` (`:lib:common`, `HH:mm:ss.SSS`, the one the crash report and the Diagnostics screen
  print log lines with), so a test can pin it; there is no second formatter.
- **The status-bar padding follows what is up.** `ShellBanners` now builds each banner's `BannerContent` once
  (`politeBannerContent`, `downloadRoomBannerContent`, `homeProblemsBannerContent`) and hands it to `StatusBanner` and to
  `banners.isUp(tag, content)`; the three wrapper composables are gone, since each only named a tag. "Is the banner above me
  up" is `isUp`, so when the first yellow banner hides, the next one
  down, then `PlayOnRow`, then the screen, takes the status-bar padding. This also ends a small mismatch: the YouTube banner's
  padding used `Politeness.bannerUp()`, read outside Compose state, while the banner itself read the clock every 15 s; both now
  read the one content. (`bannerUp()` stays in `:core:video` for its own test; the app no longer calls it.)
- **Motion** is the repo's usual banner/filter motion (`ListFilter`): `AnimatedVisibility` with `expandVertically() +
  fadeIn()` and `shrinkVertically() + fadeOut()`. Over the full player or the Shorts reel (`LocalAnimationsHidden`, ADR 61)
  it is `None`: nothing animates unseen, and the hide still happens. A banner that simply ends (its content becomes `null`)
  leaves at once, as before.

### What counts as the same banner

Keying on the exact words (the first cut of this change) brought a hidden banner back whenever a number inside it moved:
the downloads banner's title carries the free space, which is re-read every minute; the Pi's disk problem says "Only N GB
free"; the Pi version line says how many releases apart. Each would have shown the banner again for 5 s with nothing new to
know. On review, before it shipped, the orchestrator settled it: **key on which problem it is, not its wording.** Each
builder gives its content a `BannerIdentity`:

| Banner | Identity | So a new 5 s comes from |
|---|---|---|
| Home server (`homeProblemsBannerIdentity`) | `home:` + the sorted set of each problem's `HomeProblem.key=severity` | a problem key appearing or going, or a severity changing |
| Downloads paused for room | `room:paused-for-space`, a constant | only the banner going away and coming back |
| YouTube back-off | `polite:slow-down`, `polite:bot-signed-in` or `polite:bot-signed-out` | a change of kind (a 429 slow-down, a "not a bot" back-off signed in or signed out) |

The words still update live: while a banner is up its text changes at once, and while it is hidden the new words are kept
for the next time it shows and for the log. `broken` is compared beside the identity (the home identity already carries the
severities), so a red banner can never inherit a hidden state.

### What "reopened" means

The state is `remember`ed once in `AppShell`, **above** its picture-in-picture early return, and passed down to
`ShellBanners`. So:

- **Shown again:** a new process, or the activity recreated from scratch (the composition and its `remember` are gone).
  `MainActivity` handles orientation and size changes itself (`configChanges`), so a rotation is not a recreation.
- **Not shown again:** bringing the app back from the background (the same composition, nothing was reset), and entering and
  leaving picture-in-picture (the shell renders `FloatingVideo` alone for a while, but the state sits above that return and
  survives it).

**Why this and not once per install, or per process:** Dewi asked for it to come back "when the app is reopened", which is a
fresh start of the screen, and a warning he has not looked at for a day is worth five seconds again. Not on every return from
the background: a phone that is picked up and put down all day would show the same five seconds of yellow each time, which is
the nag he is asking us to remove.

### What is logged (the rule: a report must tell that Dewi saw a warning even though it hid)

`[banner]` lines, each with the banner's tag, its identity, `broken=`, the title and the lines (`dewidebug banner <tag>:
<reason> [identity=<id> broken=<b>] "<title>" <lines>`), one per decision, never per frame:

| Reason | When |
|---|---|
| `shown: a warning, it hides after 5 s` | a yellow banner appears |
| `shown again: a different problem (was <id> broken=<b>), ...` | a different problem replaces one that was up or hidden |
| `shown again: the banners left the screen before it hid, ...` | the shell came back before its 5 s ended |
| `hidden after 5 s` | the timer ended (with the latest words) |
| `kept hidden: the same problem already hid after 5 s` | the shell re-entered composition with a problem that had hidden |
| `kept hidden: same problem, new wording (rewording N since it showed)` | the words changed while it was hidden |
| `same problem, new wording while up (rewording N): the text updates, its 5 s go on` | the words changed while it was up |
| `same problem, new wording (rewording N), stays up: broken` | a red banner's words changed |
| `kept: broken, it stays up as long as the problem lasts` | a red banner appears |
| `gone: its problem ended ...` | the content went `null`, saying whether it had already hidden |

A rewording can come once a minute (the free space), so it is counted, not logged every time: the first rewording since
the banner showed is logged, then every 20th, each line carrying its running number; every rewording also updates
`banner.<tag>` and adds to `banner.rewordings`. The state block's `vitals` carries `banner.<tag>` (the latest state in words,
with the time) and the counters `banner.warningsShown`, `banner.warningsHiddenAfterTimeout`, `banner.brokenShown` and
`banner.rewordings`, through `Vitals` (the existing latest-value and counter registry, read by reports and the Diagnostics
screen), so a report whose ring has rotated past the lines can still say whether a banner was showing or had hidden.

### Out of scope

`OutOfDateBanner` carries an install action (Download and install, Obtainium) and is red; it does not change.
`OperationsStrip` is the live progress strip of work the user started, not a status; it does not change. Neither is a
`StatusBanner`.

## Consequences

- **A warning is gone before it is read.** Five seconds is short for a line as long as the Pi one. It is Dewi's number and one
  constant (`WARNING_BANNER_VISIBLE_MS`); the logs and `banner.*` vitals are how a report shows it was on screen.
- **A worse number does not bring a warning back.** Free space falling from 1.4 GB to 0.4 GB, or the Pi falling further
  behind, keeps a hidden banner hidden: only a new problem, a severity change or a new launch shows it again. A problem that
  gets bad enough is expected to turn `BROKEN` (red, never hidden); a warning whose number matters more as it grows would need
  its own threshold key, not done.
- **Two banners pad the status bar for about a third of a second.** While a hiding banner's exit animation runs it still
  has its padding, and the next one has already taken it. Not seen, reasoned from the code.
- **The shell below re-lays-out while a banner shrinks.** The banners are the `Scaffold` top bar, so its height, and the tab's
  content padding, change on each frame of the 5 s hide's exit. One short transition, not a loop, not measured.
- A test that waits on a yellow banner for longer than 5 s now finds it gone: there was none.
- Tests: `:app` `BannerVisibilityTest` (JVM, 19: the five seconds not a moment sooner, no content is not up, a broken
  banner never hidden, the same problem stays hidden and starts no timer, a number changing inside it after it hid keeps
  it hidden, the same problem watched again in new words stays hidden, a rewording while up keeps the first five
  seconds, a new problem key returns, a rewording for a different problem changes nothing, the home identity (keys and
  severities, not words or order), a banner that goes away and comes back, turning red and back, banners independent, a
  polite banner changing kind returns, a cancelled wait hides nothing and the next starts again, a stale timeout hides
  nothing, the log lines, the injected log-time formatter in the vitals, rewordings counted and logged on the first and
  every 20th); instrumented
  `WarningBannersHideAfterFiveSecondsTest` (12, a paused clock: yellow gone after 5 s, red still there after 30 s, a new
  problem back, a number changing in the same problem stays hidden, the room banner's free space changing after it hid stays
  hidden, the room banner's new free space shown while up and still gone 5 s after it appeared, the same message rebuilt
  stays hidden, gone and back, yellow turned red, a tab switch, the status-bar padding moving from the YouTube banner to the
  downloads banner, a reworded hidden YouTube banner leaving the padding with the downloads banner). `DownloadRoomBannerTest`
  follows the new signature. Never run when written (no Gradle, no emulator): the orchestrator runs them. Against `5aca4fd85`
  (the first cut, which did not compile: `Diag.formatTime` does not exist) the new ones do not compile either
  (`BannerIdentity`, `reworded`, `homeProblemsBannerIdentity`), and their assertions describe what that cut got wrong: it
  keyed on the words, so each "stays hidden" case would show the banner again and the "still gone 5 s after it appeared" case
  would restart its 5 s at the rewording. Not covered: `PlayOnRow` taking the padding (it needs a Pi target, absent from the
  fake container), the look of the animation, and the state surviving picture-in-picture.
