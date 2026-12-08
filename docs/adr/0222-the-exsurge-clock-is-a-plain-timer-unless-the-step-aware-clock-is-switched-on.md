---
title: The Exsurge clock is a plain timer unless the step-aware clock is switched on
kind: adr
status: accepted
updated: 2026-12-08
---

# 222. The Exsurge clock is a plain timer unless the step-aware clock is switched on

- Status: Accepted
- Date: 2026-12-08

## Context

Report 20261207T153308-728a744d (finding 303): Dewi restarted the clock for 15 minutes from the banner at 15:28:20, walked,
and 100 steps in the 5-minute window dispatched `Walked`, which restarted the clock (`walked 100+ steps after sitting 1m:
clock reset`) and turned the Live Update chip into `🚶 0/5`. It looked broken to him: he had asked for a 15-minute timer and the
chip stopped counting down. The behaviour is the one [ADR 181](0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md)
made visible and added to: a walk restarts the sitting clock, the banner says "🚶 Walking · timer reset", and five steady minutes
of walking are a finished break.

Dewi, 8 December 2026: *"just a plain timer, but maybe have an option to be not plain … the setting is remembered."*

## Decision

- **A plain timer is the default.** A started clock counts down its sitting length and ends in a summons. Steps do not restart it,
  do not change what the banner says, and do not credit a break.
- **One setting switches the old behaviour back on:** `ExsurgeSettings.stepAwareClock` (default `false`), the switch "Let walking
  change the clock" at the top of the Timing card on the Exsurge page. Its summary is the value, emoji-led
  ([ADR 43](0043-every-state-string-starts-with-an-emoji.md)): "⏱️ Plain timer: …" or "🚶 Step-aware clock: walking N steps in
  M minutes restarts the sitting clock, and K steady minutes of walking count as a finished break".
- **"Step-aware" is the whole of what steps did to the clock before this**, so the switch covers all of it: the walk reset
  (`ExsurgeEvent.Walked`), the steady walk that counts as a finished break (`ExsurgeEvent.SteadyWalk`, ADR 181) and the
  walking banner, chip, ring, mood and tile built from `Sitting.walkedAt`. Steps while rising and on a break (the 20 steps to
  start, the break's step count) are not the clock and are unchanged in both modes.
- **It is remembered** with the other settings: it is one more field in the same JSON the settings codec saves
  (`ExsurgeStore`), so it survives a restart, and a build older than this one reads a missing field as `false`.
  Every change of it is in the settings history as `stepAwareClock false -> true` with its source
  (`settings page: switch exsurge_settings_step_aware`).

### One brain, and where each surface reads it

- **The machine decides** (`ExsurgeMachine`): `walked()` and `steadyWalk()` return with a note when the clock is plain, and a
  `settleWalked()` pass at the start of every event drops a leftover `walkedAt` when the mode is plain (a state saved by a
  step-aware build, or a switch made mid-walk). So the state itself never says "walking" on a plain timer. **A plain timer
  counts from the start of the sit** (amendment, 2026-12-08): a step-aware walk moves `Sitting.since` to the walk, so it first
  writes the sit's real start to `Sitting.sitStartedAt` (kept across several walks), and `settleWalked` puts `since` back to it
  when the mode goes plain mid-sit. Before, only `walkedAt` was cleared and a switch made after a walk left the clock running
  from the walk, so a "plain" timer was still reset by steps. A `Sitting` saved before `sitStartedAt` existed has no original
  start and keeps the walk's clock. The note carries `walkedAt`, `sitStartedAt`, `clockWas` and `clockNow`.
- **The view reads the mode too** (`bannerLineOf` takes it from the context, `moodOf` has a required `stepAware` parameter),
  because the first view after an upgrade is built from the loaded state before any event runs. Banner, Exsurge page card,
  Live Update chip, ring, mood, notification and Quick Settings tile all derive from that one `BannerLine`, so they cannot
  disagree about the mode.
- **The controller does not feed steps to the clock** when it is plain (`onStepCounter` in the Sitting state): no `Walked`
  dispatch, no steady-walk tracking. A switch of mode starts the step window and any steady walk again.

### Logging (the report must say which mode a decision was made in)

- Every `dewidebug exsurge <event> from=… state=… clock=<mode>` line carries the mode, and the machine's notes name it where
  the mode decided something: `sat 15m of 15m: summoning (plain timer)`, `restart clock asked for 15m: this sitting 15m (plain
  timer)`, `walked 100+ steps after sitting 1m: clock not reset (plain timer: steps never change it)`, `steady walk ignored
  (plain timer: …)`, `walk record dropped: the clock is a plain timer now`.
- A plain timer does not log every reading. `dewidebug exsurge steps ignored by the plain timer: N steps in the last 5m would
  reset a step-aware clock at 100` is logged on the first reading that would have reset a step-aware clock, then every 50th, with
  the count so far, so a report can say how often steps would have restarted the clock without the clock being touched.
- `dewidebug exsurge clock mode changed from … to … (from=…, state=…)` on a switch; the `steps reading#` line and the
  diagnostics block (`exsurge.clockMode`, `exsurge.steadyWalk … tracked=`) carry the mode.

## Consequences

- Dewi's phone changes behaviour on update: its saved settings have no `stepAwareClock`, so it becomes a plain timer. Walks no
  longer restart the clock, earn a steady-walk laurel or show 🚶. He can turn the old behaviour back on in one switch.
- The steady-walk laurel ([ADR 181](0181-exsurge-lengths-are-sliders-a-walk-says-so-and-steady-walking-counts.md)) is now off by
  default: it is part of the step-aware clock. Claude's reading of "steps do not reset or change it"; if he wants the steady-walk
  credit to survive on a plain timer it is a separate switch, not built.
- The four sliders only a step-aware clock reads (steps that reset the clock, walking window, steady-walk minutes, steady-walk
  steps a minute) are hidden on a plain timer (`StepperSpec.stepAwareOnly`, `timingSteppers(stepAwareClock)` in
  `ExsurgeSettingsScreen`), and shown again with the switch; the values are kept either way. The first version showed them on a
  plain timer where they did nothing (batch-end review). "Steps to start a break" (`stepsToRise`) stays in both modes: it
  belongs to rising from the chair, not to the clock.
- ADR 181's "walking is visible" and "five steady minutes" sections describe the step-aware clock only.

## Tests

Batch-end additions: `PlainTimerTest` (switching to plain mid-sit counts from the start of the sit, the summons is due at the
start plus its length, two walks still remember the first start, an old save keeps the walk's clock) and
`ExsurgeTimingSettingsTest` (`:app`: a plain timer shows none of the four step-only sliders and every other one; the
step-aware clock shows all).

`PlainTimerTest` (`:lib:exsurge`, opt-in phase): steps do not reset the plain timer (red first: expected the clock still at its
start, got a clock restarted ten minutes in), steady walk ignored, a stale walk dropped, the banner, mood, chip and ring never say
walking, the mode in the notes, the codec round trip and an older save reading as plain, the settings diff.
`ExsurgeControllerTest` (`:app`): a plain timer counts down and summons on time with 100+ and 140 steps in the window; steady
walking earns nothing; the mode is remembered by a new controller and appears in the history; switching to plain after a walk
puts the sitting banner back at once (red first against a controller that forces the step-aware clock).
`ExsurgeStatusCardTest.aPlainTimerNeverSaysWalkingAndKeepsItsCountdown` (instrumented).
