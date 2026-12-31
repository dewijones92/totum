---
title: Bedtime sleep timer — the sleep timer arms itself at night, and every sleep timer fades out
kind: feature
area: player
status: built 2026-11-06, Batch A (tests written 2026-11-07) — ships switched off; the fade is on (20 s) for every sleep timer
updated: 2026-12-31
---

# 🌙 Bedtime sleep timer

**Ask (Dewi, 2026-11-05):** after 22:00 the sleep timer stops at the end of the current item and fades out; the times
configurable. Decision: [ADR 133](../adr/0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md); backlog:
[todos/bedtime-sleep-timer](../todos/bedtime-sleep-timer.md).

## What it does

- **At bedtime the ordinary sleep timer arms itself.** When something starts playing during bedtime (or bedtime begins
  while something plays), Totum sets the player's "after this item" sleep timer, so the moon button shows it, the
  quiet-modes chip shows it, and the queue stops at the item's end as it already does for a timer you set by hand.
  Nothing arms it when a sleep timer is already set, when the kid lock is on, or for a live stream (it never ends).
  The wait for bedtime is worked out again each time something starts playing, because it stops counting while the phone sleeps
  (2026-12-24; before, something started at 21:40 on a phone that had slept all afternoon could play on past 22:00).
- **It fades out** (the curve and the Pi targets since [ADR 166](../adr/0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md): the ramp is steady in how loud it sounds, shared by the phone and the Pi, and a sleep timer set on a target's page fades that target; see [Pi plays everywhere](pi-plays-everywhere.md)). Over the last stretch of the last item, or of a countdown, the player's volume ramps to silence, then
  playback stops; the volume is back to full the moment the timer ends or is cancelled, so the next play is not silent.
  The fade applies to **every** sleep timer, not only the bedtime one (the coordinator's call; Dewi delegated it,
  2026-11-06), over its last 20 s by default, and is switched off by setting its length to 0.
  There is no ramp on a live stream or an item with no known length; those still stop. On a cast the fade moves the
  TV's own volume (from where it was, and put back after) when the device reports one; when it does not, the line
  `no fade: casting to <device>` is logged and playback still stops at the end of the item.
- **Cancelling it sticks for the night.** Tap the moon button to cancel the armed timer and nothing re-arms it until
  the next night (remembered across a restart, and when you change the hours or the nights: the night itself is kept, not
  only when it ended, and new hours that overlap it are the same night; 2026-12-25). That the cancel lasts until the night ends is the coordinator's call;
  Dewi delegated it, 2026-11-06. Only cancelling the timer bedtime armed counts: cancelling a timer you
  set yourself, after bedtime's own has fired or been replaced, does not turn bedtime off.
- It ships **off**.

## The page (Settings → 🌙 Bedtime sleep timer, or the last item in the sleep timer's menu)

| Card | What you can change |
|---|---|
| Status | one line (`💤 off`, `🌙 Bedtime starts at 22:00`, `🌙 It is bedtime until 06:00: what you play next will stop when it ends`, `😴 Stopping after this item, then fading out`, `🙅 Turned off for tonight`, `⚠️ Switched on, but no night is chosen, so it never starts`, `⚠️ Switched on, but it starts and ends at 22:00, so it never starts`), and the switch |
| When | **Bedtime starts** (default 22:00), **Bedtime ends** (default 06:00), and the **Nights** it applies to (all seven by default; Friday means Friday evening to Saturday morning) |
| Fade out | **Fade length**, 0 (off) to 60 s in 5 s steps, default 20 s |

## Where it lives

- `lib/reminders` — `BedtimeSettings` (nights, start, end, fade; `isBedtime`, `nextStart`, `runEnd`, `decide`, `status`),
  `BedtimeContext`, `BedtimeDecision`, `BedtimeStatus`, `BedtimeCodec`. Built from `WeeklyWindow`: a night that crosses
  midnight is the start-to-midnight window on its day plus a midnight-to-end window on the next.
- `core/playback` — `SleepTimer` (the fade, `cancellations`) and `PlaybackController.setFadeLevel` (the Media3
  controller sets the player's volume; the fake records the levels).
- `app/…/bedtime/` — `Bedtime` (the hub: settings, the arming rule, the night's cancel), `BedtimeScreen`,
  `BedtimeActivity`; `ui/player/SleepTimerControl` adds the menu entry; `di/AppContainer` wires `Bedtime` and gives
  `SleepTimer` the fade.

## Diagnostics

`[bedtime]` lines say each decision with its inputs: arming (item, position, duration, fade, when the night ends) and
every reason for not arming (counted: first of each reason and every tenth), the person's cancel, settings changes and
loading. `[sleep]` lines say when a fade begins, reaches silence and when the volume is restored, and when the timer
fires or is cancelled by the person. Reports carry `bedtime.enabled`, `.nights`, `.startMinute`, `.wakeMinute`,
`.fadeSeconds`, `.status`, `.armedRunEnd`, `.declinedRunEnd`, `.skips` and `.lastDecision`.

## Not verified yet

That a volume change made through the `MediaController` reaches the session's player and is audible as a fade (no phone
or device run in this build), and the Bedtime page on a screen.

## Tests (Batch A testing stretch, part A, 2026-11-07)

`BedtimeSettingsTest` (`:lib:reminders`, now 10: nights through midnight, chosen nights, equal times, every decision
branch and its reason, the status, clamping, the codec ignoring unknown keys, a night ending at its own morning, the
next start skipping an unchosen night, a declined night arming again the night after), `BedtimeHubTest` (`:app`, 13:
arms on play inside bedtime and not outside, a timer already armed, the kid lock, live, switched off, already playing
when bedtime starts, switching it on, cancel sticking for the night and the next night arming, the declined night
persisted and not re-armed by a restart, a stale decline forgotten, clamped saves, the status moving, the report),
`SleepTimerFadeTest` (`:core:playback`, 12: countdown fade holds then ramps down and ends silent and paused, fade 0, the
last seconds of an item, at speed, live and no length, cancel and moving off and restart restoring the volume, the TV
volume ramped from where it was and put back, a TV with no volume, who armed a cancelled timer), `BedtimeTest`. Seen
failing with the volume restore removed and the decline no longer saved.

Still owed: the audible fade on a phone, the Bedtime page, the page's status line moving at a boundary while open.

## End of chapter (2026-12-11, wave E pack I1, [ADR 236](../adr/0236-notification-actions-an-end-of-chapter-sleep-and-moments.md))

The sleep menu gains "end of chapter" when, and only when, the playing item has chapters (podcast or video alike). It stops
at the end of the chapter playing now through the same fade as every other sleep timer. The player's value reads
`SleepTimerState.AtEndOfChapter(title)`.

- `ChapterBoundaries` (`:core:domain`) holds the rule: a chapter ends where the next starts, the last ends with the item
  (so it re-uses stop-after-this-item). `SleepTimer.stopAtEndOfChapter` watches the position and asks `judge`: wait, fire
  (within `max(2000, speed * 1500)` ms of the boundary, because the position ticks every 500 ms), or retarget (the position
  jumped past, so the chapter now playing is the target; the fade resets and the volume is restored first).
- Logged (`dewidebug`): the chapter chosen with its title and start, the boundary in ms, each retarget, the firing with the
  position and slack, and a refusal when there are no chapters.
- Tests: `ChapterBoundariesTest`, `SleepTimerChapterTest` (seen failing with the new method returning false),
  `EndOfChapterSleepTest`.
- A Pi target's sleep timer does not offer it ([todo](../todos/chapter-sleep-on-targets.md)). Not heard on a device.

## A timer that ends while the stream buffers (2026-12-24, [ADR 133](../adr/0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md) amended)

It pauses what the player means to be playing, not only what is audibly moving, so a stream that is buffering when the timer
ends stays stopped. In a report: `[sleep] sleep timer done, <why>: pausing <item>` or `nothing was playing to pause`, with
the state it saw. Tests: `SleepTimerWhileBufferingTest`, and a rescue under way in `APauseDuringARescueSurvivesItTest`.

## A countdown that ends between two items (2026-12-25, [ADR 133](../adr/0133-bedtime-arms-the-sleep-timer-and-every-sleep-timer-fades.md) amended)

The next item used to play on with no timer. The timer now waits up to a minute, at 0:00, for what follows: an item that starts by itself is paused, one
you start yourself is left alone. That holds for "repeat this one" (auto-play on or off) and for the only item of a repeated queue or group too. In a report: `[sleep] … the countdown ended between two items`, then what it did. Tests: `SleepTimerBetweenItemsTest`,
`ASleepCountdownBetweenTwoItemsStopsTheNextTest`. Not heard on a phone.

## Goodnight farewell screen (2026-12-31)

When any sleep timer finishes naturally (countdown, end of current item/group, or end of chapter — never on manual cancel)
while Totum is in the foreground and the kid lock is off, a calm dark full-screen overlay (`SleepFarewellOverlay`, driven by
`SleepFarewell` collecting `SleepTimer.finished`) shows big readable letters (`🌙` + **Goodnight** / **👋 Goodbye**) with
`safeDrawingPadding()` and soft fade transitions.

- After ~4.5 seconds it dismisses cleanly, collapses any fullscreen player or Shorts reel, and clears `keepScreenOn` through
  `HoldScreen(keepOn = false)` so Android's normal screen timeout turns the screen off naturally (even while plugged in).
- Tapping anywhere, pressing Back, or starting playback dismisses the overlay immediately.
- Logged under `sleep` with `dewidebug`: shown, skipped (backgrounded or kid lock), dismissed (reason), and timed out.
- Tests: `SleepTimerTest`, `SleepFarewellTest` (JVM), `SleepFarewellOverlayTest` (instrumented, screenshot `sleep-timer-goodbye.png`).
