package com.dewijones92.totum.exsurge

import com.dewijones92.totum.exsurge.ExsurgeEffect.Buzz
import com.dewijones92.totum.exsurge.ExsurgeEffect.HideTakeover
import com.dewijones92.totum.exsurge.ExsurgeEffect.OpenDestination
import com.dewijones92.totum.exsurge.ExsurgeEffect.PausePlayback
import com.dewijones92.totum.exsurge.ExsurgeEffect.Record
import com.dewijones92.totum.exsurge.ExsurgeEffect.ResumePlayback
import com.dewijones92.totum.exsurge.ExsurgeEffect.ShowTakeover
import com.dewijones92.totum.exsurge.ExsurgeEffect.Speak
import com.dewijones92.totum.exsurge.ExsurgeState.Dormant
import com.dewijones92.totum.exsurge.ExsurgeState.Off
import com.dewijones92.totum.exsurge.ExsurgeState.OnBreak
import com.dewijones92.totum.exsurge.ExsurgeState.Paused
import com.dewijones92.totum.exsurge.ExsurgeState.Rising
import com.dewijones92.totum.exsurge.ExsurgeState.Sitting
import com.dewijones92.totum.exsurge.ExsurgeState.Snoozed
import com.dewijones92.totum.exsurge.ExsurgeState.Summoned
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

public data class ExsurgeContext(
    val settings: ExsurgeSettings,
    val zone: ZoneId,
    val stepsAvailable: Boolean,
) {
    val stepsToRise: Int get() = if (stepsAvailable) settings.stepsToRise else 0
}

public data class Transition(
    val memory: ExsurgeMemory,
    val effects: List<ExsurgeEffect>,
    val notes: List<String>,
)

public object ExsurgeMachine {
    public const val MAX_CALLS: Int = 3
    private const val MAX_TICKS_PER_APPLY = 12

    public fun apply(memory: ExsurgeMemory, event: ExsurgeEvent, at: Instant, context: ExsurgeContext): Transition {
        val run = Run(memory, at, context)
        run.handle(event)
        repeat(MAX_TICKS_PER_APPLY) {
            val due = nextWake(run.memory.state, context)
            if (due == null || due.isAfter(at)) return run.result()
            run.handle(ExsurgeEvent.Tick)
        }
        run.note("tick loop stopped after $MAX_TICKS_PER_APPLY passes at state=${run.memory.state.label()}")
        return run.result()
    }

    public fun nextWake(state: ExsurgeState, context: ExsurgeContext): Instant? {
        val settings = context.settings
        return when (state) {
            Off -> null
            is Dormant -> state.resumesAt
            is Paused -> state.until
            is Sitting -> if (state.oneOff) {
                state.since + state.length(settings)
            } else {
                minOf(state.since + state.length(settings), hoursOverAt(state, context))
            }
            is Summoned -> {
                val missAt = state.waveStartedAt + settings.missAfter
                val canCallAgain = settings.escalate && state.call < MAX_CALLS
                if (canCallAgain) minOf(state.lastCallAt + settings.callInterval, missAt) else missAt
            }
            is Snoozed -> state.until
            is Rising -> state.since + settings.riseTimeout
            is OnBreak -> {
                val end = state.endsAt(settings)
                if (midCueDue(state, settings)) end - settings.midCueBeforeEnd else end
            }
        }
    }

    public fun canPause(memory: ExsurgeMemory, at: Instant, zone: ZoneId): Boolean =
        memory.state is Sitting && memory.pauseUsedOn != at.atZone(zone).toLocalDate()

    private fun hoursOverAt(state: Sitting, context: ExsurgeContext): Instant {
        val settings = context.settings
        if (settings.isActiveAt(state.since, context.zone)) return settings.activeEndAfter(state.since, context.zone)
        val due = state.since + state.length(settings)
        val hoursBegan = settings.nextActiveStart(state.since, context.zone) ?: return due
        return if (due.isBefore(hoursBegan)) due else settings.activeEndAfter(hoursBegan, context.zone)
    }

    private fun midCueDue(state: OnBreak, settings: ExsurgeSettings): Boolean =
        settings.midBreakCue && !state.midCueSpoken && state.length(settings) > settings.midCueBeforeEnd

    @Suppress("TooManyFunctions")
    private class Run(var memory: ExsurgeMemory, val at: Instant, val context: ExsurgeContext) {
        private val effects = mutableListOf<ExsurgeEffect>()
        private val notes = mutableListOf<String>()
        private val settings = context.settings

        fun result() = Transition(memory, effects.toList(), notes.toList())

        fun note(text: String) {
            notes += text
        }

        fun handle(event: ExsurgeEvent) {
            if (event != ExsurgeEvent.SettingsChanged) healEnabled()
            settleOneOff()
            settleWalked()
            val before = memory.state
            when (event) {
                ExsurgeEvent.Tick -> tick()
                ExsurgeEvent.SettingsChanged -> settingsChanged()
                ExsurgeEvent.TurnOff -> turnOff()
                ExsurgeEvent.SummonNow -> summonNow()
                ExsurgeEvent.Go, ExsurgeEvent.JustWalk, ExsurgeEvent.ContinueTotum -> go(event)
                is ExsurgeEvent.RestartClock -> restartClock(event.minutes)
                ExsurgeEvent.Snooze -> snooze()
                ExsurgeEvent.Skip -> skip()
                ExsurgeEvent.Walked -> walked()
                is ExsurgeEvent.SteadyWalk -> steadyWalk(event)
                ExsurgeEvent.PauseHour -> pauseHour()
                is ExsurgeEvent.StepsCounted -> steps(event.total)
            }
            noteStateChange(event, before)
        }

        private fun noteStateChange(event: ExsurgeEvent, before: ExsurgeState) {
            if (memory.state.label() != before.label()) {
                note("${event.label()}: ${before.label()} -> ${memory.state.label()}")
            }
        }

        private fun become(state: ExsurgeState) {
            memory = memory.copy(state = state)
        }

        private fun emit(vararg effect: ExsurgeEffect) {
            effects += effect
        }

        private fun active() = settings.enabled && settings.isActiveAt(at, context.zone)

        private fun arrive(after: OutcomeKind? = null) {
            if (!settings.enabled) {
                become(Off)
                note("one-off finished: regular schedule is off")
            } else if (active()) {
                become(Sitting(at, after))
            } else {
                become(Dormant(settings.nextActiveStart(at, context.zone)))
                val resumesAt = (memory.state as Dormant).resumesAt ?: "never"
                note("outside active hours (${describeHours()}), dormant until $resumesAt")
            }
        }

        private fun describeHours(): String {
            val days = settings.activeDays.sorted().joinToString(",") { it.getDisplayName(TextStyle.SHORT, Locale.UK) }
            return "days=$days ${clockText(settings.startMinuteOfDay)}-${clockText(settings.endMinuteOfDay)}"
        }

        private fun tick() {
            when (val state = memory.state) {
                Off -> Unit
                is Dormant -> if (state.resumesAt != null && !at.isBefore(state.resumesAt) || active()) arrive()
                is Paused -> if (!at.isBefore(state.until)) arrive()
                is Sitting -> tickSitting(state)
                is Summoned -> tickSummoned(state)
                is Snoozed -> tickSnoozed(state)
                is Rising -> if (!at.isBefore(state.since + settings.riseTimeout)) {
                    note(
                        "no ${context.stepsToRise} steps within ${settings.riseTimeoutMinutes}m " +
                            "(counted ${state.steps}); " +
                            "starting the break anyway, unproven",
                    )
                    startBreak(state.summons, state.baselineSteps, state.steps, proven = false, required = true)
                }
                is OnBreak -> tickBreak(state)
            }
        }

        private fun tickSitting(state: Sitting) {
            val sat = Duration.between(state.since, at)
            when {
                !active() && !state.oneOff -> {
                    note("active hours over after sitting ${sat.toMinutes()}m; no summons")
                    arrive()
                }
                !state.oneOff && !at.isBefore(hoursOverAt(state, context)) -> {
                    note("sitting for ${sat.toMinutes()}m, but the hours it began in are over: a new clock")
                    arrive()
                }
                sat >= state.length(settings) -> {
                    note(
                        "sat ${sat.toMinutes()}m of ${state.limitMinutes(settings)}m: summoning (${settings.clockMode})"
                    )
                    summon(Summons(memory.nextSummonsId, at, oneOff = state.oneOff, satMinutes = state.minutes))
                    memory = memory.copy(nextSummonsId = memory.nextSummonsId + 1)
                }
            }
        }

        private fun restartClock(asked: Int?) {
            val minutes = asked?.coerceIn(ExsurgeSettings.SITTING_RANGE)?.takeIf { it != settings.sittingMinutes }
            note(
                "restart clock asked for ${asked ?: "the default"}m: " +
                    "this sitting ${minutes ?: settings.sittingMinutes}m (${settings.clockMode})"
            )
            when (val state = memory.state) {
                Off, is Sitting, is Paused, is Dormant -> {
                    note("clock restarted by hand (was ${state.label()})")
                    sitDownNow(null, minutes)
                }
                is Summoned -> abandonForSitting(state.summons, resume = false, minutes)
                is Snoozed -> abandonForSitting(state.summons, resume = false, minutes)
                is Rising -> abandonForSitting(state.summons, resume = true, minutes)
                is OnBreak -> {
                    note(
                        "clock restarted mid-break: ended early with ${state.steps} steps, proven=${state.stepsProven}"
                    )
                    completeBreak(state, buzz = false)
                    sitDownNow(OutcomeKind.COMPLETED, minutes)
                }
            }
        }

        private fun summon(summons: Summons) {
            become(Summoned(summons, call = 1, waveStartedAt = at, lastCallAt = at))
            emit(ShowTakeover(summons.id, 1), Speak(Cue.SUMMON), Buzz(Haptic.SUMMONS))
        }

        private fun tickSummoned(state: Summoned) {
            when {
                !at.isBefore(state.waveStartedAt + settings.missAfter) -> {
                    note("summons #${state.summons.id} unanswered after ${state.call} call(s): missed")
                    emit(HideTakeover, Record(outcome(state.summons, OutcomeKind.MISSED)))
                    arrive(OutcomeKind.MISSED)
                }
                settings.escalate && state.call < MAX_CALLS &&
                    !at.isBefore(state.lastCallAt + settings.callInterval) -> {
                    val call = state.call + 1
                    become(state.copy(call = call, lastCallAt = at))
                    val cue = if (call >= MAX_CALLS) Cue.SUMMON_ORATION else Cue.SUMMON_LOUDER
                    emit(ShowTakeover(state.summons.id, call), Speak(cue), Buzz(Haptic.SUMMONS))
                }
            }
        }

        private fun tickSnoozed(state: Snoozed) {
            if (at.isBefore(state.until)) return
            val summons = state.summons
            when {
                summons.oneOff || active() && at.isBefore(settings.activeEndAfter(state.until, context.zone)) -> {
                    note("snooze over: summons #${summons.id} again (snoozes used ${summons.snoozes})")
                    summon(summons)
                }
                active() -> {
                    note("snooze ended at ${state.until}, in hours now over: #${summons.id} dropped, not counted")
                    arrive()
                }
                else -> {
                    note("snooze ended outside active hours: summons #${summons.id} dropped, not counted")
                    arrive()
                }
            }
        }

        private fun tickBreak(state: OnBreak) {
            val end = state.endsAt(settings)
            if (!at.isBefore(end)) {
                note("break done: ${state.steps} steps, proven=${state.stepsProven}")
                completeBreak(state, buzz = true)
                arrive(OutcomeKind.COMPLETED)
            } else if (midCueDue(state, settings) && !at.isBefore(end - settings.midCueBeforeEnd)) {
                become(state.copy(midCueSpoken = true))
                emit(Speak(Cue.TWO_MINUTES))
            }
        }

        private fun completeBreak(state: OnBreak, buzz: Boolean) {
            note(if (buzz) "break over: release buzz" else "break ended by hand: no buzz")
            emit(Speak(Cue.FREE))
            if (buzz) emit(Buzz(Haptic.RELEASE))
            emit(
                ResumePlayback,
                Record(
                    outcome(state.summons, OutcomeKind.COMPLETED, state.startedAt, state.steps, state.stepsProven)
                        .copy(stepsRequired = state.stepsRequired),
                ),
            )
        }

        private fun sitDownNow(after: OutcomeKind?, minutes: Int? = null) {
            val oneOff = !active()
            if (oneOff) {
                note(
                    "sat down outside active hours: one summons in ${minutes ?: settings.sittingMinutes}m, " +
                        "then back to sleep"
                )
            }
            become(Sitting(at, after, oneOff = oneOff, minutes = minutes))
        }

        private fun settleOneOff() {
            val state = memory.state
            if (state is Sitting && state.oneOff && active()) {
                note("active hours began: the one-off clock becomes the ordinary one")
                become(state.copy(oneOff = false))
            }
        }

        private fun abandonForSitting(summons: Summons, resume: Boolean, minutes: Int?) {
            note("clock restarted mid-summons #${summons.id}: counted as a skip")
            emit(HideTakeover)
            if (resume) emit(ResumePlayback)
            emit(Record(outcome(summons, OutcomeKind.SKIPPED)))
            sitDownNow(OutcomeKind.SKIPPED, minutes)
        }

        private fun healEnabled() {
            val state = memory.state
            if (settings.enabled == (state != Off) || !settings.enabled && state.isOneOff()) return
            note("healing: settings say enabled=${settings.enabled} but the state was ${state.label()}")
            settingsChanged()
        }

        private fun settingsChanged() {
            val state = memory.state
            when {
                !settings.enabled && state != Off && !state.isOneOff() -> turnOff()
                settings.enabled && state == Off -> arrive()
                state is Dormant || state is Sitting && !active() && !state.oneOff -> arrive()
            }
        }

        private fun turnOff() {
            val state = memory.state
            note("turned off at state=${state.label()}")
            if (state is Summoned || state is Snoozed) emit(HideTakeover)
            if (state is Rising || state is OnBreak) emit(ResumePlayback)
            become(Off)
        }

        private fun summonNow() {
            when (val state = memory.state) {
                Off, is Sitting, is Dormant, is Paused -> {
                    note("summon requested by hand (inside active hours=${active()})")
                    summon(Summons(memory.nextSummonsId, at, oneOff = !active()))
                    memory = memory.copy(nextSummonsId = memory.nextSummonsId + 1)
                }
                is Snoozed -> summon(state.summons)
                else -> note("summon-now ignored at state=${state.label()}")
            }
        }

        private fun go(event: ExsurgeEvent) {
            val practise = event == ExsurgeEvent.Go
            val summons = when (val state = memory.state) {
                is Summoned -> state.summons
                is Snoozed -> state.summons
                else -> return note("GO ignored at state=${state.label()}")
            }.copy(practise = practise, breakMinutes = settings.breakMinutes)
            note("${event.label()}: break length fixed at ${settings.breakMinutes}m")
            emit(HideTakeover, Speak(Cue.GO))
            if (practise) emit(OpenDestination) else note("just walking: ${settings.destinationPackage} not opened")
            if (event == ExsurgeEvent.ContinueTotum) {
                emit(ExsurgeEffect.ContinueTotum)
                note("continue Totum: resume the current item during the walking break")
            } else if (settings.pausePlayback) {
                emit(PausePlayback)
            }
            if (context.stepsToRise == 0) {
                note(
                    "GO: no steps required (setting=${settings.stepsToRise}, sensor=${context.stepsAvailable}); " +
                        "break starts now",
                )
                startBreak(summons, null, 0, proven = false, required = false)
            } else {
                become(Rising(summons, since = at))
            }
        }

        private fun startBreak(summons: Summons, baseline: Long?, steps: Int, proven: Boolean, required: Boolean) {
            become(
                OnBreak(
                    summons,
                    at,
                    baselineSteps = baseline,
                    steps = steps,
                    stepsProven = proven,
                    stepsRequired = required,
                ),
            )
        }

        private fun snooze() {
            val state = memory.state as? Summoned ?: return note("snooze ignored at state=${memory.state.label()}")
            val summons = state.summons.copy(snoozes = state.summons.snoozes + 1)
            note("snooze ${summons.snoozes} for ${settings.snoozeMinutes}m (no limit)")
            become(Snoozed(summons, until = at + settings.snooze))
            emit(HideTakeover)
        }

        private fun skip() {
            val summons = when (val state = memory.state) {
                is Summoned -> state.summons
                is Snoozed -> state.summons
                else -> return note("skip ignored at state=${memory.state.label()}")
            }
            emit(HideTakeover, Speak(Cue.SKIPPED), Record(outcome(summons, OutcomeKind.SKIPPED)))
            arrive(OutcomeKind.SKIPPED)
        }

        private fun settleWalked() {
            val state = memory.state
            if (state is Sitting && state.walkedAt != null && !settings.stepAwareClock) {
                val start = state.sitStartedAt ?: state.since
                note(
                    "walk record dropped: the clock is a ${settings.clockMode} now, counting from the start of the " +
                        "sit again [walkedAt=${state.walkedAt} sitStartedAt=${state.sitStartedAt} " +
                        "clockWas=${state.since} clockNow=$start]"
                )
                become(state.copy(since = start, walkedAt = null, sitStartedAt = null))
            }
        }

        private fun walked() {
            val state = memory.state as? Sitting ?: return
            val sat = Duration.between(state.since, at).toMinutes()
            if (!settings.stepAwareClock) {
                note(
                    "walked ${settings.walkResetSteps}+ steps after sitting ${sat}m: " +
                        "clock not reset (${settings.clockMode}: steps never change it)"
                )
                return
            }
            note("walked ${settings.walkResetSteps}+ steps after sitting ${sat}m: clock reset (${settings.clockMode})")
            become(state.copy(since = at, walkedAt = at, sitStartedAt = state.sitStartedAt ?: state.since))
        }

        private fun steadyWalk(event: ExsurgeEvent.SteadyWalk) {
            val state = memory.state
            if (!settings.stepAwareClock) {
                return note(
                    "steady walk ignored (${settings.clockMode}: steps never change it; " +
                        "${event.steps} steps since ${event.startedAt}, state=${state.label()})"
                )
            }
            if (state !is Sitting || !settings.enabled) {
                return note(
                    "steady walk ignored at state=${state.label()} (schedule on=${settings.enabled}, " +
                        "${event.steps} steps since ${event.startedAt})"
                )
            }
            val id = memory.nextSummonsId
            memory = memory.copy(nextSummonsId = id + 1)
            note(
                "steady walk of ${settings.steadyWalkMinutes}m since ${event.startedAt} " +
                    "(${event.steps} steps, at least ${settings.steadyWalkStepsPerMinute} a minute): " +
                    "counted as finished break #$id after sitting ${Duration.between(state.since, at).toMinutes()}m"
            )
            emit(
                Speak(Cue.FREE),
                Buzz(Haptic.STEPS_ACCEPTED),
                Record(
                    BreakOutcome(
                        summonsId = id,
                        summonedAt = event.startedAt,
                        resolvedAt = at,
                        kind = OutcomeKind.COMPLETED,
                        snoozes = 0,
                        breakStartedAt = event.startedAt,
                        steps = event.steps,
                        stepsProven = true,
                        stepsRequired = true,
                        practised = false,
                    ),
                ),
            )
            arrive(OutcomeKind.COMPLETED)
        }

        private fun pauseHour() {
            val today = at.atZone(context.zone).toLocalDate()
            when {
                !settings.enabled -> note("pause ignored: the regular schedule is off")
                memory.state !is Sitting -> note("pause ignored at state=${memory.state.label()}")
                !canPause(memory, at, context.zone) -> note("pause refused: already used today")
                else -> {
                    memory = memory.copy(pauseUsedOn = today)
                    become(Paused(at + settings.pauseLength))
                }
            }
        }

        private fun steps(total: Long) {
            when (val state = memory.state) {
                is Rising -> {
                    val (baseline, counted) = count(state.baselineSteps, state.steps, total)
                    if (counted >= context.stepsToRise) {
                        note("risen: $counted steps (needed ${context.stepsToRise})")
                        emit(Speak(Cue.RISEN), Buzz(Haptic.STEPS_ACCEPTED))
                        startBreak(state.summons, baseline, counted, proven = true, required = true)
                    } else {
                        become(state.copy(baselineSteps = baseline, steps = counted))
                    }
                }
                is OnBreak -> {
                    val (baseline, counted) = count(state.baselineSteps, state.steps, total)
                    become(state.copy(baselineSteps = baseline, steps = counted))
                }
                else -> Unit
            }
        }

        private fun count(baseline: Long?, counted: Int, total: Long): Pair<Long, Int> = when {
            baseline == null -> total - counted to counted
            total < baseline -> {
                note("step counter went backwards ($baseline -> $total): rebasing")
                total - counted to counted
            }
            else -> baseline to (total - baseline).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }

        private fun outcome(
            summons: Summons,
            kind: OutcomeKind,
            breakStartedAt: Instant? = null,
            steps: Int = 0,
            proven: Boolean = false,
        ) = BreakOutcome(
            summons.id,
            summons.firstCalledAt,
            at,
            kind,
            summons.snoozes,
            breakStartedAt,
            steps,
            proven,
            practised = summons.practise,
        )
    }
}

public fun ExsurgeState.label(): String = when (this) {
    ExsurgeState.Off -> "off"
    is Dormant -> "dormant"
    is Paused -> "paused"
    is Sitting -> if (oneOff) "sitting/oneOff" else "sitting"
    is Summoned -> "summoned#${summons.id}/call$call${summons.walkOnly()}"
    is Snoozed -> "snoozed#${summons.id}${summons.walkOnly()}"
    is Rising -> "rising#${summons.id}/$steps${summons.walkOnly()}"
    is OnBreak -> "onBreak#${summons.id}${summons.walkOnly()}"
}

private fun Summons.walkOnly(): String = if (practise) "" else "/walk"

@Suppress("CyclomaticComplexMethod")
private fun ExsurgeEvent.label(): String = when (this) {
    ExsurgeEvent.Tick -> "tick"
    ExsurgeEvent.SettingsChanged -> "settingsChanged"
    ExsurgeEvent.TurnOff -> "turnOff"
    ExsurgeEvent.SummonNow -> "summonNow"
    ExsurgeEvent.Go -> "go"
    ExsurgeEvent.JustWalk -> "justWalk"
    ExsurgeEvent.ContinueTotum -> "continueTotum"
    is ExsurgeEvent.RestartClock -> "restartClock(${minutes ?: "usual"})"
    ExsurgeEvent.Snooze -> "snooze"
    ExsurgeEvent.Skip -> "skip"
    ExsurgeEvent.Walked -> "walked"
    is ExsurgeEvent.SteadyWalk -> "steadyWalk($steps)"
    ExsurgeEvent.PauseHour -> "pauseHour"
    is ExsurgeEvent.StepsCounted -> "steps($total)"
}

private fun ExsurgeState.isOneOff(): Boolean = when (this) {
    is Sitting -> oneOff
    is Summoned -> summons.oneOff
    is Snoozed -> summons.oneOff
    is Rising -> summons.oneOff
    is OnBreak -> summons.oneOff
    Off, is Dormant, is Paused -> false
}
