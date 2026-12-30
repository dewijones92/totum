package com.dewijones92.totum.clock

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
public data class ClockChoices(
    val keepScreenOn: Boolean = true,
    val dim: Boolean = false,
    val signHalfWay: Boolean = true,
    val signMinutesLeft: Int = 5,
    val endSoundSeconds: Int = 30,
) {
    public fun withinBounds(): ClockChoices = copy(
        signMinutesLeft = signMinutesLeft.coerceIn(SIGN_MINUTES),
        endSoundSeconds = endSoundSeconds.coerceIn(END_SOUND_SECONDS),
    )

    public companion object {
        public val SIGN_MINUTES: IntRange = 0..30
        public val END_SOUND_SECONDS: IntRange = 10..300
    }
}

@Serializable
public data class ClockMemory(
    val timers: List<ClockTimer> = emptyList(),
    val stopwatch: Stopwatch = Stopwatch(),
    val ready: List<ReadyTimer> = listOf(ReadyTimer.MEAL),
    val recentLengthsMs: List<Long> = emptyList(),
    val choices: ClockChoices = ClockChoices(),
    val past: List<PastRun> = emptyList(),
) {
    public fun timer(id: String): ClockTimer? = timers.firstOrNull { it.id == id }

    public fun readyTimer(id: String): ReadyTimer? = ready.firstOrNull { it.id == id }

    public fun going(readyId: String): ClockTimer? = timers.lastOrNull { it.readyId == readyId && !it.ended }

    public fun soonest(now: Reading): ClockTimer? = timers.filter { it.running }.minByOrNull { it.leftMs(now) }

    public fun wantsALookInMs(now: Reading): Long? = timers.mapNotNull { it.wantsALookInMs(now) }.minOrNull()

    public val mayPauseAll: Boolean get() = severalUp && timers.any { it.running }

    public val mayGoOnAll: Boolean
        get() = severalUp && timers.any { (it.state as? TimerState.Paused)?.withAll == true }

    private val severalUp: Boolean get() = timers.count { !it.ended } >= SEVERAL
}

@Serializable
public data class ClockKept(
    val ready: List<ReadyTimer>,
    val recentLengthsMs: List<Long> = emptyList(),
    val choices: ClockChoices = ClockChoices(),
)

public object ClockCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    public fun encode(memory: ClockMemory): String = json.encodeToString(ClockMemory.serializer(), memory)

    public fun decode(text: String): ClockMemory = json.decodeFromString(ClockMemory.serializer(), text)

    public fun encodeKept(memory: ClockMemory): String = json.encodeToString(
        ClockKept.serializer(),
        ClockKept(memory.ready, memory.recentLengthsMs, memory.choices),
    )

    public fun decodeKept(text: String): ClockKept = json.decodeFromString(ClockKept.serializer(), text)
}

private const val SEVERAL = 2
