---
title: "Switch off when the timer ends" is kept per target, shows the armed timer, and a tick changes that timer
kind: adr
status: accepted
updated: 2026-12-17
---

# 246. "Switch off when the timer ends" is kept per target, shows the armed timer, and a tick changes that timer

- Status: Accepted
- Date: 2026-12-17
- Amends: [ADR 177](0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md) (the sleep
  timer's switch off, a checkbox under the timer, off by default),
  [ADR 229](0229-one-player-for-every-destination-the-device-is-a-colour-and-a-line.md) (the box sits in
  the player's destination strip)
- Builds on: [ADR 166](0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md) (a target's sleep
  timer lives on the Pi's `TargetDeck`, `TargetSleepAsk` in, `TargetState.sleep` out)

## Context

Dewi, report 20261213T162338 on v0.1.1079: *"the 'stop and switch off tv after 15 mins' doesn't persist when I restart
app"*. Three causes, read from the code and that report:

1. The box in the player's strip was `rememberSaveable(id) { mutableStateOf(false) }` in `rememberTargetPlayer`: it lived
   only as long as the screen's saved state, so a restart showed it unticked, and it never read the Pi's
   `TargetSleep.switchesOff`. While a timer set to switch off was armed, the box could say the opposite of what the Pi
   would do (only the separate "⏻ … will be switched off when the timer ends" line told the truth).
2. A tick only fed the NEXT sleep ask. Ticking while a timer was armed changed nothing on the Pi: in the report the timer
   was armed at 16:16:49 with `switchOff=false`, and the tick after it was lost.
3. Nothing logged a tick, and the strip's line that printed the box's value only ran on some recompositions, so the report
   could not say when or whether the box was ticked.

## Decision

- **While a timer is armed on the target** (`TargetState.sleep` present and not `OFF`), the box **shows the Pi's
  `sleep.switchesOff`**. One pure rule, `switchOffBox(sleep, saved)` in `:core:data` (`SwitchOffWhenTimerEnds.kt`), answers
  the box's value and its source (`PI_TIMER` or `SAVED_PREFERENCE`).
- **A tick shows at once, before the Pi reports it.** The phone reads the Pi about every 2 s, so a tick during a timer
  looked as if it had not taken for up to that long. A tick that sends an update holds a `PendingSwitchOff` (target id,
  value, time); `switchOffBox(state, saved, pending, nowMs)` shows it with a third source, `PENDING_TICK`, until the Pi's
  `sleep.switchesOff` matches it (`the Pi confirmed switchOff=… after Nms`), the timer goes (the saved choice shows), or
  6 s pass (`SWITCH_OFF_CONFIRM_MS`). On the timeout the box falls back to the Pi's value and the phone warns: `the Pi did
  not confirm the switch off within 6 s; showing what it reports [ticked=… piSwitchesOff=… waited=…]`. The end of the wait
  is returned as `SwitchOffBox.pendingEnded`, so the screen only clears the hold and logs it; the strip's existing log line
  records every change of source. A tick that sends nothing (no timer, or items it cannot name) holds nothing.
- **A tick while a timer is armed updates that timer on the Pi.** `switchOffTick(state, switchOff)` (`:core:data`) builds
  the update: `TargetSleepAsk(kind, …, switchOff, onlySwitchOff = true)`. It goes through the one sleep seam,
  `TargetsRepository.sleep` (the one the countdown, after-items and cancel use, with its `sleep timer … chosen on the phone,
  sent to the Pi` line, which now carries `onlySwitchOff=`), by `TargetDeck.changeSleepSwitchOff(id, update)`; the method
  takes a `SwitchOffTick.UpdateTimer`, so only an update `switchOffTick` built can reach it, never a hand-made ask through
  the generic `act`.
  - **A new Pi** (`TargetDeck.armSleep`) sees `onlySwitchOff` and calls `DeckSleep.switchOffWhenItEnds`, which changes only
    the armed timer's switch off (now a `@Volatile var` on `Armed`) and logs `was -> now`; the countdown's deadline, the
    items, the fade (even one already running), the title, `stop` and `treat` are untouched, and the ids the ask carries are
    ignored. With no timer armed (it ended between the read and the tick) it arms nothing and logs that.
  - **Any deploy order works.** `onlySwitchOff` is optional, defaults to false and is left off the wire while false
    (`@EncodeDefault(NEVER)`, the `TargetControl.playingId` precedent), so every other ask is byte-for-byte as before. An
    **old Pi** ignores the unknown key (`TargetsJson` has `ignoreUnknownKeys` on every deployed Pi) and reads a full ask, so
    the update is built to be a correct full ask: `AFTER_TIME` with the seconds left (rounded up, at least 1), the fade
    length and the title the Pi reported; `AFTER_ITEMS` with the item ids rebuilt from the phone's copy of the queue,
    `itemsLeft` entries from the one playing (the Pi computes `itemsLeft` the same way, from the playing item to the last
    armed id). An old Pi re-arms from that. No version check is needed.
  - **What an old Pi loses in that fallback**, and only there: the timer's `stop` and `treat` flags (not in `TargetSleep`,
    so the phone cannot send them back; a treat timer re-armed this way pauses at its end instead of stopping, and loses
    the "film ended first" path), a fade already running starts again from where the volume is, and the deadline can move by
    under a second.
  - **An after-items timer the phone cannot name** (nothing playing, or fewer entries in the phone's copy than `itemsLeft`)
    sends nothing, **is not saved**, and the user is told why: `TargetDeck.switchOffNotChanged(id, refusal)` puts `⚠️ The
    switch off wasn't changed: this phone can't name the items <device>'s timer counts yet. The timer stands as it was`
    (`target_switch_off_not_changed`, through `TargetWords`) in the targets' own message line, `TargetsRepository.problem`,
    which the strip shows right under the box (the line a failed target control already uses), and warns
    `<id>: the switch off was not changed on the Pi and not saved on this phone: <why>; the user is told "…"`. The box then
    shows the Pi's timer again. Saving it there was the first version and repeated the original symptom: the box
    "took", the timer did not change, and the box went back silently when the Pi's state came in.
- **The tick is also saved on the phone, per target, armed or not** (except the case just above). `AppPreferences.Settings.switchOffTargets` (the target
  ids whose box is ticked) with `setSwitchOffWhenTimerEnds(targetId, enabled)`, through the existing settings seam
  (`SharedPrefsAppPreferences`, key `switch_off_targets`, logged by its `change` line; `InMemoryAppPreferences` for tests).
  While no timer is armed the box shows it, it survives a restart, and the next timer set from the player (a countdown,
  after this item, the end of the group) sends it. Saving on an armed tick too was Claude's call: otherwise a tick made
  during a timer would vanish when that timer ended, the same "it did not stick" complaint. A timer set from the player sends
  what the box shows (`box.checked && canSwitchOff`), so while one is armed a replacement keeps the armed timer's choice.
- It reaches a backup (`switchOffTargets`, a newline list, like `quietGroups`: target ids name the home's devices, the same on
  any phone signed in to that Pi), the diagnostics state block (`settings.switchOffWhenTimerEnds`) and the instrumented
  tests' settings put-back (`FoundSettings`).
- **Logged** (`dewidebug`): every tick, `SwitchOffChoice.tick`: `<id>: switch off when the timer ends <old> -> <new>, ticked
  on the phone [shownFrom= timerArmed= timer= remainingMs= itemsLeft= piSwitchesOff=]: <why>; saved on this phone for the
  next timer; sent to the Pi: SLEEP AFTER_TIME onlySwitchOff=true switchOff= seconds= fade= items= title=` (or `nothing`,
  or `NOT saved on this phone and nothing sent to the Pi, …` when it cannot name the items);
  the box each time its value, source or visibility changes: `<id>: the switch-off-when-the-timer-ends box shows ticked=
  from the timer armed on the Pi|the choice saved on this phone [shown= timer= piSwitchesOff=]`; on the Pi,
  `sleep timer on <label>: switch off when it ends <was> -> <now>, asked from the phone; the <kind> timer, its fade (…) and
  its title are kept`, or `… but no timer is armed …; nothing armed, nothing changed`.

## Siblings

- **The treat sheet** keeps its own end choice (`TreatEnd`: switch off, pause, stop) in the treat's own saved choice
  (`TreatChoice`); it does not read this box, and this box does not change it. While a treat timer is armed, the box shows the treat
  timer's switch off and a tick changes it on the Pi like any armed timer (on an old Pi, see the fallback above).
- **End of the group** and **after this item** go through the same `switchesOff` as the countdown, so they send the box's
  value.
- **The phone's own sleep timer** has no switch off (the phone is not a device Totum switches off), so there is nothing to
  keep.

## Consequences

- The box tells the truth while a timer runs and is the same after a restart. Ticking it during a timer does what it says.
- The "⏻ … will be switched off when the timer ends" line stays: it is the Pi's state in words, and now agrees with the box.
- Tests (each written against the new API, so on the old code they do not compile, the strongest red there is; the
  behaviour each pins was absent): `SwitchOffWhenTimerEndsTest` (`:core:data`, 13: the box's value and source, the update
  ask for an armed countdown and after-items timer, the unnameable case, and the wire omitting the flag; then the pending
  tick: shown at once as `PENDING_TICK` up to 5 999 ms, ended by the Pi confirming it, by a 6 s timeout with the plain
  warning, by the timer going or a tick on another target, and nothing waiting is the plain rule; red on the code before
  it because there was no pending source),
  `SwitchOffChoiceTest` (`:app` JVM, 6: what a tick saves and sends; after the local review the countdown update is
  asserted through `changeSleepSwitchOff` with nothing through `act`, and an unnameable tick is not saved, sends nothing,
  is told, and leaves an earlier saved choice as it was, both red against the first version, which saved it and told
  nobody), `TargetsRepositoryTest` (+2: the update reaches the Pi as the sleep control it was asked for; the unnameable
  case sends nothing and puts the words in `problem`), `PreferenceBackupTest` (+1),
  `SwitchOffWhenTimerEndsPreferenceTest` (instrumented, 4: the box after a restart, from real SharedPreferences),
  `TargetDeckPowerOffTest` (`:cli`, +5: a tick keeps the deadline and switches off at it, an untick leaves the TV on, no timer
  arms nothing, an after-items update ignores its ids, and an old Pi re-arms the same countdown from the phone's own update).
- Not confirmed on the real LG: a tick during a timer reaching the Pi and the TV switching off at the original time.
