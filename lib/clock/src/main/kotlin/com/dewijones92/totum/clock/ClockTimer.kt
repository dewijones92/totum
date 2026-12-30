package com.dewijones92.totum.clock

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public data class Face(val name: String = "", val emoji: String = NO_EMOJI) {

    public fun tidied(): Face = Face(
        name = name.trim().replace(SPACES, " ").take(MAX_NAME),
        emoji = emoji.trim().take(MAX_EMOJI).ifEmpty { NO_EMOJI },
    )

    public companion object {
        public const val NO_EMOJI: String = "⏳"
        public const val MAX_NAME: Int = 60
        private const val MAX_EMOJI = 16
        private val SPACES = Regex("\\s+")
    }
}

@Serializable
public data class ReadyTimer(val id: String, val face: Face, val lengthMs: Long) {

    public companion object {
        public const val MEAL_ID: String = "meal"
        public val MEAL: ReadyTimer = ReadyTimer(MEAL_ID, Face("Meal", "🍽️"), 20 * TimerLengths.MINUTE_MS)
    }
}

public enum class EndedHow { ON_TIME, LATE, PHONE_WAS_OFF, EARLY }

@Serializable
public data class Tally(val ranMs: Long = 0, val pausedMs: Long = 0)

@Serializable
public sealed interface TimerState {

    @Serializable
    @SerialName("running")
    public data class Running(val mark: Reading, val leftMs: Long, val fullMs: Long) : TimerState

    @Serializable
    @SerialName("paused")
    public data class Paused(
        val leftMs: Long,
        val fullMs: Long,
        val since: Reading? = null,
        val goOnAfterMs: Long? = null,
        val withAll: Boolean = false,
    ) : TimerState

    @Serializable
    @SerialName("ended")
    public data class Ended(
        val noticed: Reading,
        val lateMs: Long,
        val how: EndedHow,
        val spareMs: Long = 0,
    ) : TimerState {
        public val dueWallMs: Long get() = noticed.wallMs - lateMs

        public fun sinceMs(now: Reading): Long = now.since(noticed) + lateMs
    }
}

@Serializable
public data class ClockTimer(
    val id: String,
    val face: Face,
    val lengthMs: Long,
    val state: TimerState,
    val readyId: String? = null,
    val askedBy: String? = null,
    val tally: Tally? = null,
    val run: Int = 0,
) {
    public val running: Boolean get() = state is TimerState.Running

    public val ended: Boolean get() = state is TimerState.Ended

    public fun leftMs(now: Reading): Long = when (state) {
        is TimerState.Running -> (state.leftMs - now.since(state.mark)).coerceAtLeast(0)
        is TimerState.Paused -> state.leftMs
        is TimerState.Ended -> 0
    }

    public fun endedAgoMs(now: Reading): Long? = (state as? TimerState.Ended)?.sinceMs(now)

    public fun pausedForMs(now: Reading): Long? = (state as? TimerState.Paused)?.since?.let(now::since)

    public fun goesOnInMs(now: Reading): Long? {
        val after = (state as? TimerState.Paused)?.goOnAfterMs ?: return null
        return (after - (pausedForMs(now) ?: 0)).coerceAtLeast(0)
    }

    public fun endsAtWallMs(now: Reading): Long {
        val exactly = now.wallMs + (goesOnInMs(now) ?: 0) + leftMs(now)
        return (exactly + TimerLengths.SECOND_MS / 2) / TimerLengths.SECOND_MS * TimerLengths.SECOND_MS
    }

    public fun wantsALookInMs(now: Reading): Long? = if (running) leftMs(now) else goesOnInMs(now)

    public fun talliedAt(now: Reading): Tally? = tally?.let {
        when (state) {
            is TimerState.Running ->
                it.copy(ranMs = it.ranMs + now.since(state.mark).coerceAtMost(state.leftMs))
            is TimerState.Paused -> it.copy(pausedMs = it.pausedMs + (pausedForMs(now) ?: 0))
            is TimerState.Ended -> it
        }
    }

    public fun fraction(now: Reading): Float = when (state) {
        is TimerState.Running -> leftMs(now).toFloat() / state.fullMs
        is TimerState.Paused -> state.leftMs.toFloat() / state.fullMs
        is TimerState.Ended -> 0f
    }

    public val fullMs: Long
        get() = when (state) {
            is TimerState.Running -> state.fullMs
            is TimerState.Paused -> state.fullMs
            is TimerState.Ended -> lengthMs
        }
}
