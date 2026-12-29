package com.dewijones92.totum.clock

public sealed interface ClockEvent {
    public data class StartNew(
        val id: String,
        val face: Face,
        val lengthMs: Long,
        val readyId: String? = null,
        val askedBy: String? = null,
    ) : ClockEvent

    public data class Timer(val id: String, val ask: TimerAsk) : ClockEvent
    public data class Remove(val id: String) : ClockEvent
    public data class PutBack(val timer: ClockTimer) : ClockEvent
    public data class Quiet(val id: String) : ClockEvent
    public data object Look : ClockEvent
    public data class OnStopwatch(val ask: StopwatchAsk) : ClockEvent
    public data class PutBackStopwatch(val stopwatch: Stopwatch) : ClockEvent
    public sealed interface OnReady : ClockEvent
    public data class KeepReady(val ready: ReadyTimer, val place: Int? = null) : OnReady
    public data class MoveReady(val id: String, val toPlaceOf: String) : OnReady
    public data class DeleteReady(val id: String) : OnReady
    public data class Choose(val choices: ClockChoices) : ClockEvent
    public data class Restore(val kept: ClockKept) : ClockEvent
}

public sealed interface ClockEffect {
    public data class Sound(val timerId: String) : ClockEffect
    public data class Hush(val timerId: String) : ClockEffect
}

public data class ClockStep(
    val memory: ClockMemory,
    val note: String,
    val effects: List<ClockEffect> = emptyList(),
    val refused: Boolean = false,
)

public object ClockMachine {
    public const val MOST_TIMERS: Int = 20
    public const val MOST_READY: Int = 50
    private const val ENDED_KEPT_MS = 24 * TimerLengths.HOUR_MS

    public fun apply(memory: ClockMemory, event: ClockEvent, now: Reading): ClockStep = when (event) {
        is ClockEvent.StartNew -> start(memory, event, now)
        is ClockEvent.Timer -> onTimer(memory, event, now)
        is ClockEvent.Remove -> remove(memory, event.id)
        is ClockEvent.PutBack -> putBack(memory, event.timer, now)
        is ClockEvent.Quiet -> ClockStep(memory, "quiet ${event.id}", listOf(ClockEffect.Hush(event.id)))
        ClockEvent.Look -> look(memory, now)
        is ClockEvent.OnStopwatch -> ClockStep(
            memory.copy(stopwatch = memory.stopwatch.after(event.ask, now)),
            "stopwatch ${event.ask} at ${memory.stopwatch.ranMs(now)}ms",
        )
        is ClockEvent.PutBackStopwatch -> ClockStep(
            memory.copy(stopwatch = event.stopwatch.after(StopwatchAsk.LOOK, now)),
            "stopwatch put back",
        )
        is ClockEvent.OnReady -> onReady(memory, event)
        is ClockEvent.Choose -> event.choices.withinBounds().let { ClockStep(memory.copy(choices = it), "chose $it") }
        is ClockEvent.Restore -> restore(memory, event.kept)
    }

    private fun start(memory: ClockMemory, event: ClockEvent.StartNew, now: Reading): ClockStep {
        if (!TimerLengths.allowed(event.lengthMs)) return refuse(memory, "${event.lengthMs}ms is no length for a timer")
        if (memory.timer(event.id) != null) return refuse(memory, "there is a timer ${event.id} already")
        if (memory.timers.size >= MOST_TIMERS) return refuse(memory, "$MOST_TIMERS timers are there already")
        val timer = ClockTimer(
            event.id,
            event.face.tidied(),
            event.lengthMs,
            TimerState.Running(now, event.lengthMs, event.lengthMs),
            event.readyId,
            event.askedBy,
        )
        return ClockStep(
            memory.copy(
                timers = memory.timers + timer,
                recentLengthsMs = TimerLengths.used(memory.recentLengthsMs, event.lengthMs),
            ),
            "started ${event.id} for ${event.lengthMs}ms",
        )
    }

    private fun onTimer(memory: ClockMemory, event: ClockEvent.Timer, now: Reading): ClockStep {
        val before = memory.timer(event.id) ?: return refuse(memory, "no timer ${event.id}")
        val step = TimerMachine.apply(before, event.ask, now)
        val effect = when {
            step.sounds && step.timer.ended -> ClockEffect.Sound(event.id)
            before.ended && !step.timer.ended -> ClockEffect.Hush(event.id)
            else -> null
        }
        return ClockStep(memory.with(step.timer), "${event.id} ${step.note}", listOfNotNull(effect))
    }

    private fun remove(memory: ClockMemory, id: String): ClockStep = ClockStep(
        memory.copy(timers = memory.timers.filterNot { it.id == id }),
        "removed $id",
        listOf(ClockEffect.Hush(id)),
    )

    private fun putBack(memory: ClockMemory, timer: ClockTimer, now: Reading): ClockStep {
        if (memory.timer(timer.id) != null) return refuse(memory, "${timer.id} is there already")
        return onTimer(
            memory.copy(timers = memory.timers + timer),
            ClockEvent.Timer(timer.id, TimerAsk.Look),
            now,
        ).let { it.copy(note = "put back: ${it.note}") }
    }

    private fun look(memory: ClockMemory, now: Reading): ClockStep {
        val steps = memory.timers.map { it to TimerMachine.apply(it, TimerAsk.Look, now) }
        val kept = steps.map { it.second.timer }
            .filterNot { (it.state as? TimerState.Ended)?.let { end -> end.sinceMs(now) > ENDED_KEPT_MS } == true }
        val changed = steps.filter { (before, step) -> before != step.timer }
        return ClockStep(
            memory.copy(timers = kept, stopwatch = memory.stopwatch.after(StopwatchAsk.LOOK, now)),
            changed.joinToString("; ") { (_, step) -> "${step.timer.id} ${step.note}" }.ifEmpty { "nothing changed" },
            steps.filter { it.second.sounds }.map { ClockEffect.Sound(it.second.timer.id) },
        )
    }

    private fun onReady(memory: ClockMemory, event: ClockEvent.OnReady): ClockStep = when (event) {
        is ClockEvent.KeepReady -> keepReady(memory, event)
        is ClockEvent.MoveReady -> memory.withReady(memory.ready.moved(event.id, event.toPlaceOf), "moved ${event.id}")
        is ClockEvent.DeleteReady ->
            memory.withReady(memory.ready.filterNot { it.id == event.id }, "deleted ${event.id}")
    }

    private fun keepReady(memory: ClockMemory, event: ClockEvent.KeepReady): ClockStep {
        val ready = event.ready.copy(face = event.ready.face.tidied())
        val known = memory.ready.any { it.id == ready.id }
        return when {
            !TimerLengths.allowed(ready.lengthMs) -> refuse(memory, "${ready.lengthMs}ms is no length for a timer")
            known -> memory.withReady(memory.ready.map { if (it.id == ready.id) ready else it }, "changed ${ready.id}")
            memory.ready.size >= MOST_READY -> refuse(memory, "$MOST_READY ready-made timers are there already")
            else -> {
                val place = (event.place ?: memory.ready.size).coerceIn(0, memory.ready.size)
                memory.withReady(memory.ready.take(place) + ready + memory.ready.drop(place), "made ${ready.id}")
            }
        }
    }

    private fun restore(memory: ClockMemory, kept: ClockKept): ClockStep {
        val phone = memory.ready.map { mine ->
            if (mine == ReadyTimer.MEAL) kept.ready.firstOrNull { it.id == mine.id } ?: mine else mine
        }
        val added = kept.ready.filter { saved ->
            phone.none { it.id == saved.id } && TimerLengths.allowed(saved.lengthMs)
        }
        return ClockStep(
            memory.copy(
                ready = (phone + added).take(MOST_READY),
                recentLengthsMs = memory.recentLengthsMs.ifEmpty { kept.recentLengthsMs.filter(TimerLengths::allowed) },
                choices = if (memory.choices == ClockChoices()) kept.choices.withinBounds() else memory.choices,
            ),
            "restored ${added.size} ready-made timer(s)",
        )
    }

    private fun refuse(memory: ClockMemory, why: String) = ClockStep(memory, "refused: $why", refused = true)
}

private fun ClockMemory.with(timer: ClockTimer): ClockMemory =
    copy(timers = timers.map { if (it.id == timer.id) timer else it })

private fun ClockMemory.withReady(ready: List<ReadyTimer>, note: String): ClockStep =
    ClockStep(copy(ready = ready), "ready-made: $note")

private fun List<ReadyTimer>.moved(id: String, toPlaceOf: String): List<ReadyTimer> {
    val from = indexOfFirst { it.id == id }
    val to = indexOfFirst { it.id == toPlaceOf }
    if (from < 0 || to < 0 || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
