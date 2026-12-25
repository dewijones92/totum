---
title: Exsurge et Disce — stand up and study
kind: feature
area: side-quest
status: built — awaiting a real day on Dewi's phone (the emulator has no step counter)
updated: 2026-12-25
---

# Exsurge et Disce ("rise up and learn")

**Ask (Dewi, 2026-10-01):** after 30 minutes of sitting, make him get up for five minutes and use
his language app, Loquax. Make the prompt really obvious, give it a voice and a face, and make
everything configurable. The backlog item, with the agreed design and the open ideas, is
[todos/exsurge-et-disce](../todos/exsurge-et-disce.md); the decisions are ADRs
[2](../adr/0002-exsurge-side-quest-module.md) to [8](../adr/0008-an-unproven-break-earns-no-laurel.md) and
[10](../adr/0010-break-length-is-chosen-at-the-summons.md), [15](../adr/0015-exsurge-banner-is-a-live-update.md),
[181](../adr/0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md) and
[222](../adr/0222-the-exsurge-clock-is-a-plain-timer-unless-the-step-aware-clock-is-switched-on.md).

## The clock is a plain timer by default (Dewi, 2026-12-08, [ADR 222](../adr/0222-the-exsurge-clock-is-a-plain-timer-unless-the-step-aware-clock-is-switched-on.md))

Finding 303: on a 15-minute clock, walking 100 steps restarted it and the chip became "🚶 0/5", which looked broken.
Dewi: *"just a plain timer, but maybe have an option to be not plain … the setting is remembered."* So a started clock now
counts down its sitting length and ends in a summons, and steps never restart it, change the banner, chip, ring, Surgius's
mood or the tile, or credit a steady walk. The switch **Let walking change the clock** (top of the Timing card, saved with the
other settings, off by default) brings back what the sections below describe as walking behaviour: the walk reset, the
"🚶 Walking · timer reset" banner and chip, and the five-steady-minutes credit. Everything marked *(step-aware clock)* below
applies only with the switch on. Steps while rising and on a break are unchanged in both modes. Every clock decision in the log
carries `clock=plain timer` or `clock=step-aware clock`, and the diagnostics block has `exsurge.clockMode`.

Batch-end additions: with the switch off the Timing card hides the four sliders that only mean something to the step-aware
clock (steps that reset it, steady-walk minutes, steady-walk pace, walk window); "Steps to rise" stays, as it belongs to
rising. Switching to the plain timer part-way through a sit counts from the **start of the sit**, not from the last walk:
a walk now also records `Sitting.sitStartedAt`, and the switch puts the clock back to it (a save from before this field keeps
the walk's clock).

## What it does

| Moment | What happens | Surgius says |
|---|---|---|
| Sitting (weekdays 09:00–18:00) | Sticky banner: "Next summons 14:32 · Sat 17 of 30 min". A plain timer (the default) counts down and steps never touch it. *(Step-aware clock)* walking 100+ steps in five minutes resets the clock, and the banner then says "🚶 Walking · timer reset 40 s ago" for two minutes. | — |
| Five steady minutes of walking *(step-aware clock)* | A finished break with no summons: a laurel, the day tally, a fresh sitting clock ([ADR 181](../adr/0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md)) | *Satis! Liber es!* |
| 30 minutes sat | Full-screen takeover (over the lock screen, or over any app with the overlay grant), vibration | *Exsurge, Dewi.* |
| Ignored 60s, then 120s | Called again, louder | *Exsurge! Exsurge!* · *Quo usque tandem, Dewi, sella abutere?* |
| Ignored 3 minutes | Missed: recorded, the clock restarts | — |
| Snooze (5, 10, 15 or 30 min, as often as you like) | Takeover hides, comes back | — |
| Skip | Recorded; Surgius looks wounded for the half hour | *Et tu, Dewi?* |
| GO | Unlock if needed; Loquax opens on Learn, scrolled to the current lesson and highlighting it (`/learn?locate=current`); Totum's playback pauses | *Alea iacta est!* |
| Just walk | The same break, with no language app (Dewi, 2026-10-01: *"I don't necessarily wanna do language learning when I get up"*); no unlock needed; recorded as not practised | *Alea iacta est!* |
| Continue Totum | Resume the current Totum item while taking the same walking break; unlock if needed and return to Totum, without opening the language app or restarting the item; recorded as not practised | *Alea iacta est!* |
| 20 steps | The break starts, for the length chosen on the takeover (5 minutes by default) | *Bene! Ambula, disce!* |
| 2 minutes left | — | *Duo minuta restant.* |
| Break over | A big vibration (the summons buzz three times, ~5 s, Dewi 2026-10-07); playback resumes (only if the break paused it); +1 laurel | *Satis! Liber es!* / *Veni, vidi, didici!* |
| Promotion | Every rank of the cursus honorum: Tiro, Legionarius (10), Centurio (50), Tribunus (150), Legatus (300), Consul (600), Imperator (1000) | *Salve! Gradum ascendisti!* |

- **Streak:** a day counts when every summons ended in a *credited* break. A snooze never breaks it;
  a skip, a miss or an unproven break does (GO pressed, but no steps within the rise timeout). A day
  with no summons neither extends nor breaks it. See [ADR 8](../adr/0008-an-unproven-break-earns-no-laurel.md).
- **Break length slider** (Dewi, 2026-10-06 as chips, 2026-11-20 as a slider): the takeover has a slider from 1 to 15
  minutes in 1-minute steps above GO, set to the last choice. Moving it writes the one Break length setting, so the stepper
  on the Exsurge screen shows the same number. GO, Just walk and Continue Totum fix that length on the break as it
  begins. Changing the setting later applies from the next break and never moves the one under way. It is the
  app's `SnappingSlider`, the same control as the settings. See [ADR 10](../adr/0010-break-length-is-chosen-at-the-summons.md)
  and [ADR 181](../adr/0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md).
- **The Exsurge screen shows everything the banner shows** (Dewi, 2026-10-06): a status card at
  the top with the banner's own title, detail line, progress bar and buttons. `BannerText` writes
  both texts, and `bannerActionsOf` (in `:lib:exsurge`) lists the buttons for both, so the page and
  the notification cannot disagree. The card updates every second while the screen is open. Its
  GO (while snoozed) opens the takeover's GO.
- **Every timing is a setting:** sitting limit, break length, steps to rise, walking threshold and
  window, the steady walk's minutes and steps a minute, snooze length, call-again interval (missed after three calls),
  rise timeout, the break cue's minutes before the end, and the pause length.
- **Always-present banner** (Dewi, 2026-10-05): stays visible when switched off, paused, or
  outside active hours. Off reads "Exsurge et Disce is off" and offers **Turn on**, **Summon now**
  and **Restart clock**. It stays quiet, re-posts after dismissal, and is restored at startup,
  reboot and APK update. Turning off posts the plain ongoing banner and
  removes the service notification; the step listener stops. Both use one builder, with separate
  notification IDs so delayed service callbacks cannot overwrite the idle banner (ADR 5).
- **On every lock screen** (Dewi, 2026-10-08): the banner is on an alerting-but-silent channel, so a Pixel
  shows it on the lock screen and always-on display on any Android; see [ADR 23](../adr/0023-pinned-notifications-alert-silently.md).
- **On the lock screen and in the status bar** (Dewi, 2026-10-07): on Android 16 QPR1+ the banner is a
  Live Update in every state, so it shows on the lock screen and the always-on display, with a status-bar
  chip: a countdown to the summons, the end of the break, a snooze or a pause, else GO!, the steps
  (7/20), Off or Zzz. Its text is public on the lock screen. Older Android is unchanged. The permissions
  checklist has a Live Update row on Android 16+. See [ADR 15](../adr/0015-exsurge-banner-is-a-live-update.md).
- **Off quick actions:** Turn on enables the regular schedule. Restart clock and Summon now
  start one manual reminder/break while leaving that schedule off, returning to Off after
  completion, Skip or Missed. The manual run survives process restart and snooze; changing its
  settings does not cancel it. Explicitly switching an enabled schedule off still cancels a
  live run and releases playback. Pause remains an action for the enabled schedule.
- **Pause 1 hour:** from the banner, once a day.
- **Restart clock** (banner, Exsurge screen) means "I've just sat down": the sitting limit starts
  again from now. Dewi's case, 2026-10-01: *"I go to sit and play piano for half an hour then I
  wanna get up"*. Outside active hours it arms a **one-off** summons after the sitting limit,
  which can be snoozed as usual, and then goes back to sleep. That holds from any state, including
  a second Restart in the evening and a pause that ran past 18:00. A one-off armed before 09:00
  becomes the ordinary clock once the day starts, so it goes quiet at 18:00 as usual. It ends a pause. **Mid-summons**
  (summoned, snoozed, or walking to the 20 steps) it ends that summons as a quiet skip (recorded,
  no "Et tu"). **Mid-break** it ends the break early as completed, without a vibration (Dewi, 2026-10-07: only a break whose time runs out buzzes). Dewi chose both on 2026-10-01,
  after his first report on 0.1.554 showed Restart clock being ignored at `rising#5/7` while the
  banner kept counting steps.
  Since 2026-11-04 it opens a picker first (one small lock-screen screen, `RestartClockActivity`, from
  both the banner and the Exsurge screen): a slider of the sitting length set to the usual one, so
  OK restarts it as before, or slide it (say to 20 min) for **this sitting only**; the next sitting
  is the usual length again. The banner, the countdown and the takeover's "Sitting: N min" use the
  chosen length ([ADR 117](../adr/0117-a-restarted-clock-can-run-for-its-own-length.md)). Dewi: *"I
  want a slider … to quickly change how much time in that particular instance"*.
  Since 2026-11-13 the **summons page has it too** (Dewi: *"when the Loquax triggers after 40 minutes … give me an
  option on that page to restart clock … the same as restart clock in the app"*): a "Restart clock" button under the
  snooze row opens the same `RestartClockDialog` (slider set to the usual length, 40 min on his phone) and calls the
  same `restartClock(...)`, which dispatches `RestartClock(minutes)` with the source `takeover`; the takeover then closes
  because the summons is over.
- **Settings history sources** (ADR 181): the Exsurge page writes a distinct source per control
  (`settings page: enabled switch`, `settings page: slider exsurge_settings_sitting`, ...), the summons sliders write
  `takeover slider: break length` and `takeover slider: snooze length`, and a change of `enabled` within two seconds of
  the previous one is noted in the history with the gap, the previous source and the state ("enabled flipped back 400 ms
  after the switch to true from ..."). On 16 November `enabled` flipped false, true, false six times, 0.35 to 0.72 s apart, from
  the page's switch, which can only be two touches; the phone's active days are empty, so the first touch
  showed "😴 Surgius sleeps · no active days set".
- **Settings history** (finding 160, [ADR 162](../adr/0162-exsurge-keeps-a-durable-history-of-its-settings-changes.md)):
  the last 20 settings changes are kept on the phone with their time, source and field diff, the loaded settings are
  logged at start-up, and a start-up that finds the stored settings different from the last write records that as a
  change from `start-up: found changed since the last write`. The history is in the diagnostics state block as
  `exsurge.settingsHistory`; this is what will say whether the 5 November overnight change ("Tuesday 06:00" to "no days,
  08:00") was an `updateSettings` caller or something else.
- **Walking is visible** *(step-aware clock only, [ADR 222](../adr/0222-the-exsurge-clock-is-a-plain-timer-unless-the-step-aware-clock-is-switched-on.md))* (Dewi, 2026-11-20; report 20261116T134953 had the countdown "stuck at 19 min" while he walked,
  because 100 steps in the 5-minute window restart the sitting clock, about every 65 to 135 s at his pace). For two minutes
  after such a reset the banner title reads "🚶 Walking · timer reset 40 s ago" with "Steady walk: 3 of 5 min for a
  laurel" under it, the hero ring shows the steady minutes with Surgius cheering, the Live Update chip reads "🚶 3/5"
  and the Quick Settings tile "🚶 Walking". `Sitting.walkedAt` carries when it happened and `BannerLine.Walking` is the one
  line every surface reads.
- **Five steady minutes of walking are a finished break** *(step-aware clock only)* ([ADR 181](../adr/0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md)):
  five back-to-back minutes from the first step of a stretch, each with at least 40 steps (Dewi walks at about 78 a
  minute; both numbers are settings on the Timing card), complete a break with no summons. It earns a laurel, counts in
  the day tally and the week (`completed`, `steps`, `minutesStanding`), says *Satis! Liber es!* with the short buzz and
  starts a fresh sitting clock. A slow minute or a gap with no steps starts the stretch again. It counts only from a
  sitting clock while the schedule is on: nothing in Off, Paused, Dormant or with a manual one-off clock, and a summons,
  rise or break in progress is never interrupted. Each decision is a `dewidebug exsurge steady walk` line, and the
  diagnostics block has `exsurge.steadyWalk`.
- **Summon now** outside active hours is a one-off too, so its snooze comes back rather than being
  dropped as "outside hours".
- **Steps arrive promptly while it matters.** The step counter is batched at 60 s while sitting, to
  spare the battery, and unbatched while rising or on a break. A batched report could hold back the
  20th step for up to a minute.
- **Continue Totum** (Dewi, 2026-10-06): the popup offers this alongside GO and Just walk.
  It explicitly resumes the current video or podcast at its existing position, even when paused,
  while keeping the walking proof, break timer and rewards. It uses the shared playback controller
  and never pauses playback for this break; a later manual pause remains paused when the break ends.
  Just walk still follows the playback-pause setting. Continue Totum also works for a disabled
  manual one-off, which returns to Off afterward.
- **The summons notification** carries GO, Snooze and Skip (Dewi, 2026-10-07; it was GO, Just walk and
  Snooze, with Skip only once snoozes ran out). Android shows three actions at most; the popup has all of
  them, including Just walk and Continue Totum. Its actions scroll on a small screen.
- **Snoozes are unlimited** and their length is chosen on the popup (Dewi, 2026-10-07 as chips, 2026-11-20 as a
  slider): a slider from 5 to 60 minutes in fives above the Snooze button, writing the one Snooze length setting like the
  break slider does, so the last choice is remembered; a length set by the stepper that is not a multiple of five gives a
  1-minute slider for that visit, so it always shows the number that will happen. The "Snoozes per summons" setting is
  gone, and the stepper goes up to 60 minutes.
- **Stats** count the breaks that included practice separately ("done: 3 (practised: 2)"). Walking
  without practice still earns the laurel; the laurel is for standing up.
- **Quick Settings tile:** turns it on and off, and shows "Next 14:32". A long-press opens the
  Exsurge screen.
- **Tapping the banner** opens the Exsurge screen (`ExsurgeActivity`, which hosts the same
  `ExsurgeSettingsScreen`), or the takeover while a summons is live. It opens in its own task, out of
  Recents. **Back goes into Totum** (Dewi, 2026-10-07, reversing 2026-10-01's "back to whatever was in
  front"): to the full player when an item is loaded, else Totum's main screen. Logged as `dewidebug
  exsurge back (…) -> …`, then `open-player request N -> full player on …` or `… dropped: nothing loaded`
  (the shell waits up to 3 s for the player connection). `ExsurgeBackTest` covers the loaded case, red
  then green; the nothing-loaded case was checked by hand on the emulator (no test can unload playback).
- **Surgius weeps while Exsurge is off or paused** (Dewi, 2026-10-14: *"if the excurge thing is off then I want
  the notification banner to be him crying"*): `Mood.WEEPING` (raised brows, closed eyes, cyan tears, a frown)
  on the Exsurge page hero and the banner, and the banner's small status-bar / lock-screen icon becomes the
  glyph 泣 ("weep"). Outside active hours he still sleeps. `moodOf` decides it; `ExsurgeSupportTest` pins it.
- **Settings → Exsurge et Disce:** the live status card (above), a stats card with Surgius in his
  current mood, every setting, and a permissions checklist with Grant buttons. After two refusals Android says no by itself and shows
  nothing, so Grant did nothing; since 2026-12-24 it opens Totum's page in the phone's settings then (`rememberAskOrOpenSettings`,
  also used by the Cast button and Kid TV's search for TVs). Logged as `[permissions] … opensSettings=…`.

**The screen stays awake** (Dewi, 2026-10-08: *"I don't want the brightness to go down"*) on the takeover and
on the Exsurge page, at the phone's normal brightness, through the kit's `KeepScreenAwake`; leaving the screen
lets it sleep again. Logged as `[reminders] … keeps the screen awake` / `… left`.

- **Hours that are over (2026-12-24):** a sitting or a snooze belongs to the run of active hours it happened in. If the phone was off
  when those hours ended, the next check starts a new clock instead of summoning (switched off at 17:50 on Friday, it used to summon
  on Monday for a sitting of 3,800 minutes, and an ignored summons broke the streak). A dropped snooze is not counted. The same goes
  for a one-off that fell due while the phone was off, once ordinary hours begin.

## Where it lives

- `lib/exsurge/` — the pure brain: `ExsurgeMachine` (one sealed state machine), `ExsurgeSettings`
  (active hours, validation; `isActiveAt`, `nextActiveStart` and `activeEndAfter` answer through the shared
  `WeeklyWindow` in `:lib:reminders`, the same per-day window the work-apps quiet hours use), `StepWindow`, `ExsurgeStats` (ranks, streak), `ExsurgeCodec`.
- `app/…/exsurge/` — `ExsurgeController` (the hub, with `ExsurgePorts`), `AndroidExsurgePorts`
  (alarms, voice, vibration, Loquax), `ExsurgeBannerService` (health foreground service, sticky
  banner, step counter), `TakeoverActivity`, `ExsurgeNotifications`, `ExsurgeActionReceiver`,
  `ExsurgeTileService`, `Surgius` (one painter for every face and icon), `ExsurgeStore`.
- `app/…/ui/settings/ExsurgeSettingsScreen.kt` — the settings; `app/…/exsurge/ExsurgeStatusCard.kt` —
  the banner's content on that screen.
- `core/playback/…/PlaybackInterruption.kt` and `PlaybackController.setPlaying` — the shared seam.
- `tools/exsurge/gen-voice.sh` — regenerates the Latin clips in `res/raw/exsurge_*.ogg`.

## Diagnostics

Every decision is logged under `dewidebug exsurge`, with its inputs: the event, where it came from,
the state before and after, the machine's notes ("sat 30m of 30m: summoning", "snooze refused: 2 of
2 used"), and the effects. A diagnostics report carries an `exsurge.*` block: state, next wake,
whether steps are available (and how many readings arrived), last event, today's tally, streak,
rank and the settings, plus `exsurge.liveUpdate.*`: whether Live Updates are allowed, what the banner
last asked for, and whether the posted banner is actually promoted.

## Verified

- ✅ **JVM:** 86 tests on the state machine and its support code, 23 on the controller, and 8 on
  `PlaybackInterruption`.
- ✅ **Original instrumented coverage, on `totum-api35`:** 8 of 8, at 1080×2400 and at 320×640. The small screen is
  CI's default, and it found Snooze and Skip cut off a non-scrolling takeover. Voice clips decode, the summons notification
  carries the full-screen intent and its GO/Snooze/Skip actions, the banner text, the destination
  launch, every face renders, and GO and Skip work from the real takeover.
- ✅ **On the emulator by hand (2026-10-01):**
  - The settings screen, a summons from the home screen taking over via the overlay grant, and
    the takeover all screenshotted and looked at.
  - The voice cues fired on exact alarms within 0.6 s of their deadlines ("Duo minuta restant",
    "Liber es!").
  - The banner showed "On break until 13:29" with Surgius counting. A swipe re-posted it
    (`REPOST`).
  - A reinstall mid-break kept the state, and `MY_PACKAGE_REPLACED` re-armed the alarm
    (`dumpsys alarm`).
  - Simulated steps took GO → rising → 21 steps → break.
  - The break paused a video meant to be playing.
- ⏳ **On Dewi's phone:** not yet. The step counter, Loquax opening on the current lesson (needs Loquax 0.14.2+), and audio focus
  with the banner service running can only be proven there.

- **Banner regression coverage:** `ExsurgeAndroidPortsTest` verifies the posted Off banner and
  its three actions. `ExsurgeBannerFlowTest` drives the actual PendingIntents, checks the service
  stops without losing the notification, and re-posts after dismissal and simulated boot/update events.
  Controller tests cover the complete Off manual run, snooze/persistence, steps, settings changes
  and missed/skip completion. On 2026-10-05 all 14 device tests passed at 1080×2400, including
  five rapid Restart/Summon/Skip cycles. The expanded Off notification was visually checked:
  Surgius, the Off title and all three action labels fit without clipping. The normal quality
  gate and the separate 104-test Exsurge JVM phase passed.

- **Continue Totum verification (2026-10-06):** the normal quality gate and the separate
  109-test Exsurge JVM phase passed. All 17 Exsurge device tests passed at 1080×2400 and 320×640.
  Real playback tests resume a paused podcast or continue an already-playing video without
  changing its item or restarting its position; a later manual pause is respected when cancelling
  the break. Unit tests cover step baseline, walking proof, completion, snooze, duplicate presses
  and a disabled one-off. The new popup button and caption were visually checked at both sizes;
  on the smaller screen the choices remain reachable by scrolling.

- **Status card and break-length verification (2026-10-06):** written red first, two machine tests
  failed against the old code: lengthening the setting mid-break moved the end from 09:05 to 09:10,
  and shortening it ended the break. 92 `:lib:exsurge` and 25 app JVM tests pass. The 21 Exsurge
  device tests pass at 1080×2400, and the takeover's 7 at 320×640. That includes
  `ExsurgeStatusCardTest`, which asserts that the card's text equals `BannerText` in the sitting,
  break and snoozed states and that it offers the banner's buttons, and a chip test (tap 10, Just
  walk, the break carries 10 and the setting reads 10). On the emulator, Summon now from the card
  summoned, 10 min was chosen, and Just walk gave "On break until 11:09" from 10:59. The page,
  the takeover and the small-screen takeover were screenshotted and looked at.

- **Sliders, walking and the steady walk (2026-11-20, [ADR 181](../adr/0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md)):**
  - ✅ **JVM:** 144 `:lib:exsurge` tests and 41 `:app` Exsurge tests pass with `-Ptotum.exsurgeTests` (run as their own
    command), with `:lib:exsurge:koverVerify`; the full gate (`detekt cpdCheck :cli:installDist lint
    compileDebugAndroidTestKotlin testDebugUnitTest test koverVerify`) is green. The tracker, machine and line tests were
    seen red against stubs first (for example "walking resets the sitting clock" expected `walkedAt` and got null;
    `SteadyWalkTest` "five minutes of steady walking completes a break" expected one completion and got none).
  - ✅ **Device, `totum-api35`:** the 26 Exsurge instrumented tests pass at 1080×2400. At 320×640@160 25 pass; the 26th,
    `ExsurgeAndroidPortsTest.theOffBannerStaysPostedWithAllThreeUsefulActions`, failed in 2 of 4 runs at that size (0 of 1 at 1080×2400) because the live app's
    own "Surgius sleeps" banner (same notification id) replaced the one the test had posted: a race in that test, not in this
    change, not confirmed against a build from before it.
  - ✅ **Looked at, on the emulator:** the takeover at 1080×2400 (break slider and snooze slider, the subtitle following the
    break length, a drag changing the saved setting and putting it back) and at 320×640@160 (the break slider; the snooze
    slider is below the fold there and was not seen, only exercised by `aChosenSnoozeLengthIsRememberedAndUsedByTheNextSnooze`).
  - ⚠️ **Not seen on a device:** the walking banner, hero and Live Update chip, and a simulated five-minute walk. The shared
    emulator's Room database was moved to schema 29 by another build part-way through, and this build (28) cannot downgrade
    it. `ExsurgeStatusCardTest` covers the walking title and countdown text.
  - ⏳ **On Dewi's phone:** not yet. Whether 40 steps a minute is the right bar for his walks, and how the walking line reads
    over a real day, need his phone's step counter (the emulator's is simulated).

- **Plain timer by default (2026-12-08, [ADR 222](../adr/0222-the-exsurge-clock-is-a-plain-timer-unless-the-step-aware-clock-is-switched-on.md)):**
  - ✅ **JVM:** `PlainTimerTest` (12) in `:lib:exsurge` and four new tests in `ExsurgeControllerTest`, written first. The lib
    test "steps do not reset the plain timer" failed with `expected: Sitting(since=09:00…) but was: Sitting(since=09:10…,
    walkedAt=…)`, and 8 of its 12 failed in all before the change; the controller tests failed against a controller forced to
    the step-aware clock. The step-aware tests (`ExsurgeMachineTest`, `SteadyWalkMachineTest`, `ExsurgeControllerTest`) now set the
    switch on explicitly.
  - ⏳ **On Dewi's phone:** not yet. His saved settings have no `stepAwareClock`, so the first build with this change is a
    plain timer there.

## Independent review (Opus 5.5, 2026-10-01)

No CRITICALs. Every IMPORTANT finding was turned into a test first and seen red, then fixed:
- an all-day window wedged the clock at midnight;
- enabled and state could disagree after a store failed to decode;
- an unproven break earned a laurel;
- laurels could fall once the history passed 5,000;
- the banner promised a summons that active hours would end first;
- several timings were hard-coded;
- the CI paths missed `Media3PlaybackController`, `libs.versions.toml` and `lib/common`, and the
  instrumented job had no zero-test guard.

Two SUSPECTED findings were fixed by design rather than by test:
- the banner lost when the service stops (the `REST` action);
- screen-off steps arriving after the tick (flush, then wait).

- **Live Update (2026-10-07):** two `:lib:exsurge` tests (written first, seen red) pin the chip for every
  banner state. On an Android 16 QPR1 emulator (`totum-api36`) the system set `PROMOTED_ONGOING` on the
  banner and the log showed `requested=true promotable=true appAllowed=true chip="Off" sdk=36.1`. ⏳ The
  lock screen and chip were not seen: that emulator image crashes System UI on screen read-back under
  WSL (`hasReadColorBufferDma`), with every GPU mode tried. First sight is on the phone.

## Known limits, seen on the emulator

- **Without the foreground service, the voice gets no audio focus** (`voice focus=0`): without the
  Physical activity grant the banner service does not run, and Android refuses focus to a
  background app. The clip still plays; it just does not duck other audio.
- **A stall rescue in flight used to override the break's pause.** That was a playback race, not
  Exsurge's, and is fixed (the first fix was not): see
  [stall-rescue-overrides-a-pause](../todos/stall-rescue-overrides-a-pause.md).
- **One unexplained ANR:** the first visit to the settings screen after a fresh install hung the
  main thread in continuous recomposition for about 50 s. It could not be reproduced after a
  force-stop, on the same build (main-thread CPU on that screen then measured 2 ticks in 4 s). If
  it recurs, take `debuggerd -j` of the main thread straight away.
- **The step baseline:** steps taken between GO and the next sensor report used to be missed. The
  last reading before GO is now the baseline (test written red first).

## Look (2026-10-14, ADR 34)

Roman and bold: the page opens on a hero (Surgius inside a laurel-gold countdown ring, "12:34 until you
rise", the rank badge, the actions as buttons); every setting sits in an icon card and every number is a
slider on the old steps; the takeover puts Surgius on a laurel medallion. See [ADR 34](../adr/0034-the-side-quests-look-roman-and-bold.md).

## Flat-phone nudge and off for today (2026-10-14, ADRs 37, 38)

While Exsurge is off, in its hours, a phone flat and still for a minute (setting, 1–15) gets one "Sat down?"
heads-up with **Turn on** and **Not today**, one short buzz, at most hourly (`FlatPhoneNudge`, verified on the
emulator with a faked accelerometer: posted after 60 s). ~~Off means off for today~~ (ADR 38, superseded 2026-10-22): off now **stays off** and
never summons; while off, one silent "🏛️ Exsurge is off" reminder with **Turn on** comes when active hours start
each day ([ADR 71](../adr/0071-exsurge-off-stays-off-and-reminds-once-a-day.md)).

When the phone's clock or time zone changes, the next start of active hours and the off reminder are worked out again from the
new clock (`clockMoved`, 2026-12-24). Before, both kept the old zone's nine o'clock until the next one after it.

**While Totum is pinned (2026-12-25).** Under the kid lock the takeover used to speak without coming to the screen, because Android refuses
every other task while an app is pinned. It now opens inside the pinned one, as the alarm does
([ADR 286](../adr/0286-what-rings-opens-inside-the-app-that-is-pinned.md)). Test: `ExsurgeTakeoverFlowTest` (1 new).
