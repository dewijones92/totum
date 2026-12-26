---
title: The treat button puts a chosen film or playlist on a TV for a while, and the Pi ends it
kind: adr
status: accepted
updated: 2026-12-24
---

# 196. The treat button puts a chosen film or playlist on a TV for a while, and the Pi ends it

- Status: Accepted
- Date: 2026-11-27

## Context

Dewi, 2026-11-27: "[Tin Stork] on the TV for 15 minutes, then off", one tap, with the choices configurable. It builds
on three things that already exist: Kid TV ([ADR 148](0148-kid-tv-is-kid-mode-on-the-tv-and-a-pinned-playlist.md)), which
casts a pinned playlist to a TV from the phone; the sleep timer and its fade on the Pi's targets
([ADR 166](0166-the-sleep-timer-fades-by-how-loud-it-sounds-on-the-phone-and-on-a-target.md), `DeckSleep`); and device
power ([ADR 177](0177-a-device-says-how-it-comes-on-and-goes-off-lg-over-webos-kodi-started-over-adb.md)), which can switch
the LG off over webOS. The point of the feature is that it ends by itself, so the ending cannot depend on the phone.

## Decision

- **The TV is a Pi target, and the Pi ends the treat.** The button sends the content to the chosen target
  (`TargetsRepository.playOnly`, a `REPLACE`, never falling back to the phone: a treat that cannot reach the TV says
  so, it does not play a film on the phone) and then arms the target's own timer (`TargetAction.SLEEP`,
  `AFTER_TIME`). The timer runs in `DeckSleep` on the Pi, so a locked phone, a killed app or a dead battery cannot leave
  the TV running. Kid TV's phone-cast route is unchanged and remains the way to use a TV the Pi does not know.
- **What plays is a pin the app can send whole:** a pinned playlist (not a music one) or a pinned single item (a film
  from Jellyfin, a video). A pin is the existing way to name something in this app, and the kinds that need the phone to
  resolve them (radio, shuffle-all) are not offered.
- **Saved defaults and a one-off.** `TreatChoice` holds the TV, the pin, the minutes (5 to 90 in fives, default 15),
  the end and whether to fade (default on, the Bedtime page's fade length). It lives in its own preferences file and the
  Drive backup (`treat.v1`). Tapping the Library tile starts with the defaults at once; a long press or the gear opens a
  sheet whose changes apply to "Start now" for that once, and are kept only by "Save as default".
- **Three ways to end** (`TreatEnd`): switch the TV off (the default; pause, restore the volume, then `switchOff`), pause,
  or stop (pause, restore the volume, stop and hand the target back). Stop is a new flag on the ask
  (`TargetSleepAsk.stop`, default off, so an older phone or Pi is unaffected) with a matching `DeckSleep` step.
- **A TV that cannot be switched off falls back to stop**, decided from the state the Pi reports (`canSwitchOff`)
  when the treat starts, so the Pi is only ever asked for what it can do. It is said once, in the toast that comes with
  the treat starting and in the status line, and logged with the inputs.
- **Fail closed.** If the timer cannot be set after the TV has started playing, the TV is stopped and the failure says so:
  playing with no end is the one outcome this feature must not have. If the Pi refuses the play, nothing is stopped on
  it (what is playing there is somebody else's).
- **While it runs:** a progress-strip entry ("🧸 Tin Stork on LG TV", "⏳ 12 min left, then it switches off", **Stop**;
  `OperationKind.TREAT` and a free-text `Operation.detail`, which any operation can now set) and a silent notification
  that counts down by itself (`setChronometerCountDown`, timed out a minute after the end), so it cannot go stale if the
  app is killed. Stop (strip or tile) cancels the timer and stops the TV; it does not switch it off, because that is
  the timer's job. If the treat's timer has gone from the Pi early (the content ended and the deck released it),
  the strip entry ends instead of counting down time that is not running.
- **It survives the app closing.** The running treat is saved (`TreatRunning`); at the next start the app watches the
  Pi's timer again (`Treat.resume`, called with the other start-up work) or clears it if its time has passed.
- **One more way in:** an app-icon shortcut (`com.dewijones92.totum.TREAT`, handled in `MainActivity` like Ask) taps the
  button; not set up, it says so.

## Consequences

- A film shorter than the time still ends with the chosen end action. The treat's timer carries a flag
  (`TargetSleepAsk.treat`, set only by the treat button); when the last item ends before the countdown does, the deck
  takes that timer (`DeckSleep.takeTreat`, which also puts a faded volume back), hands the target back and, when the end is
  "switch off" and the TV can be switched off, switches it off. Hand-set sleep timers have no flag and keep ADR 166's
  behaviour: they end with the playback they were set for. An earlier item ending changes nothing, and a failed last item
  counts as an end. "Pause" has nothing left to pause at that point, so it only hands the target back, as stop does.
- The LG must be paired for webOS (`totum webos-pair`, the orchestrator's job) for "switch off" to be possible;
  until then the button falls back to stop and says so.
- Only TVs and Chromecasts the Pi lists are offered. Away from home the Pi is not reachable and the button says so.
- Not run against a real TV in this change.

## Tests

`TreatRulesTest` (defaults, the plan for the defaults and for an override, the fall back, clamping, the codec, which pins
and targets are offered), `TreatTest` (a tap with nothing chosen, a tap with the defaults and the exact timer request,
a one-off that leaves the defaults alone, saved defaults, the fall back and its status, a timer that cannot be set, a TV
that refuses, a TV the Pi does not list, the strip entry and Stop, stopping from the tile, time up, an early end, a
restart), `TargetDeckStopTimerTest` (the Pi's stop step: pause, stop, hand back; and that without the flag it only
pauses), `TargetDeckTreatEndsEarlyTest` (a film that ends before the timer: switch off, stop, a TV that cannot be switched
off, the first of two parts ending, and a hand-set timer that must not switch off).

## Amended 2026-12-24: the timer goes with the play, so no lost message leaves the TV running

**What was wrong.** The phone sent the play, waited up to two minutes for the start, set the timer and only then saved that a treat
was running. If Wi-Fi dropped, the answer to the play was lost or the app was killed anywhere in between, the Pi had no timer and
the phone had no memory of the treat, so the TV played on with no end: the one outcome this feature must not have. Stop
was no safer: it cancelled the timer first and stopped second, so a stop lost half way also left the TV with no end.

**Decision.**

- **The play carries its own timer.** `TargetQueueRequest.sleep` (the `TargetSleepAsk` that already existed) goes in the same
  request. `TargetDeck.accept` arms it under the same lock that accepts the queue, before anything plays. The field is left out
  of a request that has none, an older Pi ignores it, and an older phone does not send it.
- **The phone still sets the timer once the TV has started**, as before. That gives the treat its full minutes however slowly the
  TV woke, and it is what an older Pi depends on. If that call fails but the Pi already reported the timer that went with the play, the
  treat goes on with it. A timer longer than the one asked for is somebody else's and does not count.
- **The treat is saved before it is sent** (`TreatRunning` with `timerSet = false`, the timer request and the item ids) and
  confirmed once the timer is known to be set.
- **No clear answer is not a no.** A play whose answer is lost (no HTTP code, or a 5xx) is looked for on the Pi three times, five seconds
  apart. If it is there, the treat carries on. If it is not known, the tile says "⚠️ No clear answer … Still looking" and the phone looks
  every 30 seconds, also after a restart, until an hour past the treat's end. When it finds the treat playing it
  believes the Pi's timer, or sets one for the time left (one second if the time is over), or stops it if that is refused. The same
  looking covers a timer that could not be set on a TV that could not be stopped, and a start called off before the TV was
  known to have taken it, which is then stopped rather than timed, and only if it is the treat that is playing.
- **A new start settles the treat still looked for before it sends anything** (found in review). The phone remembers one treat, so a second
  start used to forget the first. The first now gets its timer, or is stopped if Stop was asked; if neither can be done the new
  start is not sent and the first is still looked for. Stopping the second before it is sent stops the first.
- **A treat that never started takes its timer with it** (found in review). The Pi keeps the timer through a failed start, so the phone
  takes it off once it finds the treat not playing *and* the Pi saying why. A treat somebody paused keeps it, also when an earlier item
  of it was skipped: a problem counts only if it is about the item the TV stands at.
- **The looking is on the progress strip**, as every wait is: the treat's own row with "🔎 Checking whether it is playing" and **Stop**. When the treat
  is found the same row counts down its minutes, so there is never a second one. Stop looks once more, stops the TV if it is the treat that is
  playing, and then gives up; if the home server does not answer that one look, nothing is sent, because the TV may be playing
  somebody else's film. Starting the treat again takes over: the looking ends first, and its row says "🔁 starting it again"
  (`OperationEnd.Replaced`), not that something was stopped.
- **Nothing in a start clears the timer that came with the play.** A start that could not reach the TV, one that threw, and the second try
  after the audio output failed all keep it, and it ends whichever start plays.
- **"Playing" means an item that was sent is the current one, or is about to start.** Anything else on the TV is left alone.
- **Stop comes before cancelling the timer** (`TargetsRepository.endPlayback`). Stopping releases the timer on the Pi anyway, and if
  the stop is lost the timer is still there to end it.

**Limits.** With an older Pi and an app that is killed and never opened again, nothing can set the timer; updating the Pi closes that. The hour is a
trade-off: the phone cannot tell a treat that never got its timer from the same film started again by hand later on, so it does
not act on one long after the treat's end.

**Tests.** `TreatTest` (the timer goes with the play and the treat is saved first; a lost answer; found later with the time that is
left; something else playing; a timer already held; a longer one that is not the treat's; neither timer nor stop getting
through; a start called off out of reach; a restart before the timer was set, with and without the Pi's timer, after its time and
an hour after it; an older saved record; the looking's row becoming the treat's, stopped from the strip, and taken over by a new start), `TargetDeckTreatEndsEarlyTest` (the timer is set before anything plays and ends it with no
word from the phone; a refused queue sets none; it outlives a failed start and a retry; a paused treat is still ended by it), `TargetQueueRequestWireTest` (the field, and its absence), `TargetsRepositoryTest` (it is sent; a
lost stop cancels no timer).
