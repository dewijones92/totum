package com.dewijones92.totum.clock

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.ui.common.Padlock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class ClockController(
    private val store: ClockStore,
    private val ports: ClockPorts,
    val padlock: Padlock = Padlock(LOCK_TAG, kept = false) {},
    private val newId: () -> String = { UUID.randomUUID().toString().take(ID_LENGTH) },
) {
    private val lock = Any()
    private val memory = MutableStateFlow(store.load())
    private val soundingIds = MutableStateFlow<Set<String>>(emptySet())
    private var lastEnd = "none in this run"

    val view: StateFlow<ClockMemory> = memory.asStateFlow()
    val sounding: StateFlow<Set<String>> = soundingIds.asStateFlow()

    @Volatile
    var bigViewInFront: Boolean = false

    fun now(): Reading = ports.now()

    fun tell(event: ClockEvent, source: String): ClockStep =
        tell(event, source, passesThePadlock = event.goesOnWhileLocked)

    fun heldUnderThePadlock(timerId: String): ClockStep? = synchronized(lock) {
        val timer = memory.value.timer(timerId)?.takeUnless { it.ended } ?: return@synchronized null
        val ask = if (timer.running) TimerAsk.Pause else TimerAsk.GoOn
        tell(ClockEvent.Timer(timerId, ask), "a 3-second hold under the padlock", passesThePadlock = true)
    }

    private fun tell(event: ClockEvent, source: String, passesThePadlock: Boolean): ClockStep = synchronized(lock) {
        val now = ports.now()
        val step = if (padlock.locked.value && !passesThePadlock) {
            ClockStep(memory.value, "refused: the padlock is on", refused = true)
        } else {
            ClockMachine.apply(memory.value, event, now)
        }
        Diag.log(TAG, "dewidebug clock ${event.name} from $source: ${step.note}")
        if (step.memory != memory.value) store.save(step.memory)
        noteTheEnds(step, now)
        val news = newsBetween(memory.value, step.memory)
        memory.value = step.memory
        val before = soundingIds.value
        soundingIds.value = step.effects.fold(before) { ids, effect ->
            when (effect) {
                is ClockEffect.Sound -> ids + effect.timerId
                is ClockEffect.Hush -> ids - effect.timerId
                is ClockEffect.SoftSign -> ids
            }
        }
        if (soundingIds.value.isEmpty()) {
            step.effects.filterIsInstance<ClockEffect.SoftSign>().firstOrNull()?.let { ports.softSign(it.timerId) }
        }
        soundOrHush(before, step.effects.any { it is ClockEffect.Sound })
        ports.lookAgainAt(step.memory.wantsALookInMs(now)?.let { now.elapsedMs + it })
        ports.show(ClockScene(step.memory, now, soundingIds.value, padlock.locked.value))
        news.forEach(ports::tellOthers)
        step
    }

    fun start(
        face: Face,
        lengthMs: Long,
        source: String,
        readyId: String? = null,
        askedBy: String? = null,
        untilATime: Boolean = false,
    ): String? {
        val id = newId()
        val event = ClockEvent.StartNew(id, face, lengthMs, readyId, askedBy, untilATime)
        return id.takeUnless { tell(event, source).refused }
    }

    fun keepNewReady(face: Face, lengthMs: Long, source: String): ReadyTimer? {
        val ready = ReadyTimer(newId(), face, lengthMs)
        return ready.takeUnless { tell(ClockEvent.KeepReady(ready), source).refused }
    }

    fun quietAll(why: String) = synchronized(lock) {
        val before = soundingIds.value
        if (before.isEmpty()) return@synchronized
        Diag.log(TAG, "dewidebug clock quiet for $before: $why")
        soundingIds.value = emptySet()
        soundOrHush(before, anotherEnded = false)
        showAgain(why)
    }

    fun showAgain(why: String) = synchronized(lock) {
        Diag.log(TAG, "dewidebug clock shows its notifications again: $why")
        ports.show(ClockScene(memory.value, ports.now(), soundingIds.value, padlock.locked.value))
    }

    val diagnostics: Map<String, String>
        get() {
            val now = ports.now()
            val kept = memory.value
            return mapOf(
                "clock.timers" to kept.timers.joinToString(" | ") {
                    "${it.id} ${it.state.kind} left=${it.leftMs(now)}ms of ${it.fullMs}ms ready=${it.readyId} " +
                        "pausedFor=${it.pausedForMs(now)}ms goesOnIn=${it.goesOnInMs(now)}ms tally=${it.talliedAt(now)}"
                }.ifEmpty { "none" },
                "clock.stopwatch" to
                    "${kept.stopwatch.state.toString().substringBefore('(')} ran=${kept.stopwatch.ranMs(now)}ms " +
                    "laps=${kept.stopwatch.laps.size} overARestart=${kept.stopwatch.overARestart}",
                "clock.ready" to "${kept.ready.size} ready-made, ${kept.past.size} that ended lately",
                "clock.choices" to kept.choices.toString(),
                "clock.now" to "locked=${padlock.locked.value} sounding=${soundingIds.value} inFront=$bigViewInFront",
                "clock.lastEnd" to lastEnd,
            )
        }

    private fun noteTheEnds(step: ClockStep, now: Reading) {
        step.memory.timers.filter { it.ended && memory.value.timer(it.id)?.ended == false }.forEach { timer ->
            val end = timer.state as TimerState.Ended
            lastEnd = "${timer.id} ${end.how}, noticed ${end.lateMs}ms late at wall ${now.wallMs}"
            FirstUses.note(
                FirstUses.Feature.TIMER_ENDED,
                "length ${timer.lengthMs}ms, big view in front=$bigViewInFront",
                "${end.how}, ${end.lateMs}ms late",
            )
        }
    }

    private fun soundOrHush(before: Set<String>, anotherEnded: Boolean) {
        if (anotherEnded) {
            if (!ports.sound()) soundingIds.value = emptySet()
        } else if (before.isNotEmpty() && soundingIds.value.isEmpty()) {
            ports.hush()
        }
    }

    companion object {
        const val TAG = "clock"
        const val LOCK_TAG = "clocklock"
        private const val ID_LENGTH = 8
    }
}

private val TimerState.kind: String get() = toString().substringBefore('(')

private val ClockEvent.goesOnWhileLocked: Boolean
    get() = this is ClockEvent.Look || this is ClockEvent.Quiet || this is ClockEvent.Restore

private val ClockEvent.name: String
    get() = when (this) {
        is ClockEvent.StartNew -> "start"
        is ClockEvent.Timer -> "timer $ask"
        is ClockEvent.Remove -> "remove"
        is ClockEvent.PutBack -> "put back"
        is ClockEvent.Quiet -> "quiet"
        ClockEvent.Look -> "look"
        ClockEvent.PauseAll -> "pause all"
        ClockEvent.GoOnAll -> "go on all"
        ClockEvent.KeepStopwatch -> "keep the stopwatch's run"
        ClockEvent.EmptyPast -> "empty what ended lately"
        is ClockEvent.PutBackPast -> "put back what ended lately"
        is ClockEvent.OnStopwatch -> "stopwatch $ask"
        is ClockEvent.PutBackStopwatch -> "put the stopwatch back"
        is ClockEvent.KeepReady -> "keep a ready-made timer"
        is ClockEvent.MoveReady -> "move a ready-made timer"
        is ClockEvent.DeleteReady -> "delete a ready-made timer"
        is ClockEvent.Choose -> "choose"
        is ClockEvent.Restore -> "restore"
    }
