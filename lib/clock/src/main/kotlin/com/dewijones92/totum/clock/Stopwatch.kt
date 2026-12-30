package com.dewijones92.totum.clock

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

public enum class StopwatchAsk { START, PAUSE, LAP, RESET, LOOK }

@Serializable
public sealed interface StopwatchState {

    @Serializable
    @SerialName("idle")
    public data object Idle : StopwatchState

    @Serializable
    @SerialName("running")
    public data class Running(val mark: Reading, val ranMs: Long) : StopwatchState

    @Serializable
    @SerialName("paused")
    public data class Paused(val ranMs: Long) : StopwatchState
}

@Serializable
public data class Stopwatch(
    val state: StopwatchState = StopwatchState.Idle,
    val lapEndsMs: List<Long> = emptyList(),
    val overARestart: Boolean = false,
) {
    public val running: Boolean get() = state is StopwatchState.Running

    public val mayLap: Boolean get() = running && lapEndsMs.size < MOST_LAPS

    public fun ranMs(now: Reading): Long = when (state) {
        StopwatchState.Idle -> 0
        is StopwatchState.Running -> state.ranMs + now.since(state.mark)
        is StopwatchState.Paused -> state.ranMs
    }

    public val laps: List<Lap>
        get() = lapEndsMs.mapIndexed { i, end -> Lap(i + 1, end - (lapEndsMs.getOrNull(i - 1) ?: 0), end) }

    public fun after(ask: StopwatchAsk, now: Reading): Stopwatch = when (ask) {
        StopwatchAsk.START -> if (running) this else copy(state = StopwatchState.Running(now, ranMs(now)))
        StopwatchAsk.PAUSE -> if (running) copy(state = StopwatchState.Paused(ranMs(now))) else this
        StopwatchAsk.LAP -> if (mayLap) copy(lapEndsMs = lapEndsMs + ranMs(now)) else this
        StopwatchAsk.RESET -> Stopwatch()
        StopwatchAsk.LOOK -> looked(now)
    }

    private fun looked(now: Reading): Stopwatch {
        val mark = (state as? StopwatchState.Running)?.mark ?: return this
        val restarted = !now.sameBoot(mark)
        if (!restarted && now.wallMovedSince(mark) == 0L) return this
        return copy(state = StopwatchState.Running(now, ranMs(now)), overARestart = overARestart || restarted)
    }

    public companion object {
        public const val MOST_LAPS: Int = 500
    }
}

public data class Lap(val number: Int, val lengthMs: Long, val endMs: Long)
