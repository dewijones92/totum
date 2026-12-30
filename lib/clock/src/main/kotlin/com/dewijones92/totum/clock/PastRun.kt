package com.dewijones92.totum.clock

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public sealed interface PastRun {
    public val key: String
    public val endedWallMs: Long

    @Serializable
    @SerialName("timer")
    public data class OfTimer(
        override val key: String,
        override val endedWallMs: Long,
        val face: Face,
        val lengthMs: Long,
        val how: EndedHow,
        val spareMs: Long = 0,
        val tally: Tally? = null,
        val readyId: String? = null,
    ) : PastRun

    @Serializable
    @SerialName("stopwatch")
    public data class OfStopwatch(
        override val key: String,
        override val endedWallMs: Long,
        val ranMs: Long,
        val laps: Int,
        val averageMs: Long? = null,
        val quickestMs: Long? = null,
        val slowestMs: Long? = null,
    ) : PastRun {
        internal fun isTheSameRunAs(other: PastRun): Boolean =
            other is OfStopwatch && copy(key = other.key, endedWallMs = other.endedWallMs) == other
    }
}

internal fun Stopwatch.asPastRun(now: Reading): PastRun.OfStopwatch? {
    if (state == StopwatchState.Idle) return null
    return PastRun.OfStopwatch(
        key = "stopwatch ${now.wallMs}",
        endedWallMs = now.wallMs,
        ranMs = ranMs(now),
        laps = laps.size,
        averageMs = lapFacts?.averageMs,
        quickestMs = lapFacts?.quickest?.lengthMs,
        slowestMs = lapFacts?.slowest?.lengthMs,
    )
}

internal fun List<PastRun>.with(run: PastRun): List<PastRun> =
    (listOf(run) + filterNot { it.key == run.key }).take(ClockMachine.MOST_PAST)

internal fun ClockMemory.rememberingEndsSince(before: ClockMemory): ClockMemory {
    val kept = timers.fold(past) { runs, timer ->
        val end = timer.state as? TimerState.Ended
        val wasOver = before.timer(timer.id)?.ended == true
        when {
            end != null && !wasOver -> runs.with(timer.asPastRun(end))
            end == null && wasOver && before.timer(timer.id)?.run == timer.run ->
                runs.filterNot { it.key == timer.runKey }
            else -> runs
        }
    }
    return if (kept == past) this else copy(past = kept)
}

private val ClockTimer.runKey: String get() = "$id $run"

private fun ClockTimer.asPastRun(end: TimerState.Ended) =
    PastRun.OfTimer(runKey, end.dueWallMs, face, lengthMs, end.how, end.spareMs, tally, readyId)
