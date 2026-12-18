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
  5, which banners, and that the look does not change are his; every other shape below is the builder's call.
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

- **`BannerVisibility`** (`ui/common/BannerVisibility.kt`) holds which messages have hidden, per banner tag, as snapshot
  state, so `ShellBanners` can read it. `BannerContent(title, lines, broken)` is the message; **hidden-ness is keyed on that
  whole value**, so:
  - the same message after a recomposition or a tab switch stays hidden (the state is one per shell, not per tab);
  - a changed message (a different line, a release gap that went from 31 to 32) is a new message and shows again for 5 s;
  - a banner that goes away and later comes back with the same words is shown again (its entry is forgotten when its content
    is `null`);
  - a warning that turns red shows and stays (`broken` is part of the key, and a broken banner is never hidden); one that
    turns back to a warning is a new message.
- **One coroutine per shown message, not a ticker.** `StatusBanner` runs `LaunchedEffect(banners, tag, content) {
  banners.watch(tag, content) }`: `watch` logs the appearance, `delay(5_000)`s once, then hides. A changed message restarts
  the effect (the old wait is cancelled); nothing runs while a banner is hidden or red. (The YouTube banner already had a 15 s
  loop that re-reads the clock to expire its own back-off, now in `politeBannerContent`; that is unchanged.)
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

`[banner]` lines, each with the banner's tag, `broken=`, the title and the lines (`dewidebug banner <tag>: <reason>
[broken=<b>] "<title>" <lines>`), one per decision, never per frame:

| Reason | When |
|---|---|
| `shown: a warning, it hides after 5 s` | a yellow message appears |
| `shown again: message changed, ...` | a different message replaces one that was up or hidden |
| `shown again: the banners left the screen before it hid, ...` | the shell came back before its 5 s ended |
| `hidden after 5 s` | the timer ended |
| `kept hidden: the same message already hid after 5 s` | the shell re-entered composition with a message that had hidden |
| `kept: broken, it stays up as long as the problem lasts` | a red banner appears |
| `gone: its problem ended ...` | the content went `null`, saying whether it had already hidden |

The state block's `vitals` carries `banner.<tag>` (the latest state in words, with the time) and the counters
`banner.warningsShown`, `banner.warningsHiddenAfterTimeout` and `banner.brokenShown`, through `Vitals` (the existing latest-value
and counter registry, read by reports and the Diagnostics screen), so a report whose ring has rotated past the lines can still
say whether a banner was showing or had hidden.

### Out of scope

`OutOfDateBanner` carries an install action (Download and install, Obtainium) and is red; it does not change.
`OperationsStrip` is the live progress strip of work the user started, not a status; it does not change. Neither is a
`StatusBanner`.

## Consequences

- **A warning is gone before it is read.** Five seconds is short for a line as long as the Pi one. It is Dewi's number and one
  constant (`WARNING_BANNER_VISIBLE_MS`); the logs and `banner.*` vitals are how a report shows it was on screen.
- **A message that keeps changing shows again each time.** The home banner's disk line is "Only N GB free on the Pi": each whole
  gigabyte it drops brings the banner back for 5 s. The Pi version line changes with the release gap. Content-keyed is what was
  asked for; if the disk line turns out to be noisy, round it or key on the problem's `key` instead (not done).
- **Two banners pad the status bar for about a third of a second.** While a hiding banner's exit animation runs it still
  has its padding, and the next one has already taken it. Not seen, reasoned from the code.
- **The shell below re-lays-out while a banner shrinks.** The banners are the `Scaffold` top bar, so its height, and the tab's
  content padding, change on each frame of the 5 s hide's exit. One short transition, not a loop, not measured.
- A test that waits on a yellow banner for longer than 5 s now finds it gone: there was none.
- Tests: `:app` `BannerVisibilityTest` (JVM, 11: the five seconds not a moment sooner, a broken banner never hidden, the same
  message stays hidden and starts no timer, a changed message returns, a banner that goes away and comes back, turning red and
  back, banners independent, a cancelled wait hides nothing and the next starts again, a stale timeout hides nothing, the log
  lines); instrumented `WarningBannersHideAfterFiveSecondsTest` (8, a paused clock: yellow gone after 5 s, red still there after
  30 s, a changed message back, the same message rebuilt stays hidden, gone and back, yellow turned red, a tab switch, the
  status-bar padding moving from the YouTube banner to the downloads banner). `DownloadRoomBannerTest` follows the new
  signature. Never compiled or run when written, so none was seen red: against `b8faa77f6` they do not compile, and ported to
  its API every case but the red-stays guard would fail at a "gone after 5 s" assertion, since the old banner never hides.
  Not covered: `PlayOnRow` taking the padding (it needs a Pi target, absent from the fake container), the look of the
  animation, and the state surviving picture-in-picture.
