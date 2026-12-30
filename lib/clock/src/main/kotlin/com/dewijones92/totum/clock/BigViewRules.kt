package com.dewijones92.totum.clock

public enum class DiscPhase { PLENTY, UNDER_HALF, NEARLY_OVER }

public fun discPhase(fraction: Float): DiscPhase = when {
    fraction > HALF -> DiscPhase.PLENTY
    fraction > QUARTER -> DiscPhase.UNDER_HALF
    else -> DiscPhase.NEARLY_OVER
}

public fun discStepMs(fullMs: Long, animations: Boolean): Long =
    if (animations) (fullMs / DISC_STEPS).coerceIn(QUICKEST_STEP_MS, TimerLengths.SECOND_MS) else TimerLengths.SECOND_MS

public sealed interface Sign {
    public data object HalfWay : Sign
    public data class MinutesLeft(val minutes: Int) : Sign
}

public fun signBetween(fullMs: Long, beforeMs: Long, nowMs: Long, choices: ClockChoices): Sign? {
    val minutes = choices.signMinutesLeft.takeIf { it > 0 && fullMs - it.minutesMs >= APART_MS }
    val half = (fullMs / 2).takeIf { choices.signHalfWay && it >= APART_MS }
        ?.takeUnless { minutes != null && it - minutes.minutesMs in -APART_MS..APART_MS }
    fun passed(at: Long) = at in nowMs until beforeMs
    return when {
        nowMs <= 0 -> null
        minutes != null && passed(minutes.minutesMs) -> Sign.MinutesLeft(minutes)
        half != null && passed(half) -> Sign.HalfWay
        else -> null
    }
}

public data class ScreenAsk(val on: Boolean, val reason: String)

public fun screenAsk(chosen: Boolean, locked: Boolean, settledForMs: Long?): ScreenAsk = when {
    settledForMs != null && settledForMs >= LETS_GO_AFTER_MS -> ScreenAsk(false, "nothing has moved for ten minutes")
    locked -> ScreenAsk(true, "the padlock is on")
    chosen -> ScreenAsk(true, "the light bulb is on")
    else -> ScreenAsk(false, "the light bulb is off")
}

public data class Drift(val x: Int, val y: Int)

public fun driftAt(wallMs: Long): Drift = DRIFTS[Math.floorMod(wallMs / TimerLengths.MINUTE_MS, DRIFTS.size)]

public const val LETS_GO_AFTER_MS: Long = 10 * TimerLengths.MINUTE_MS

private val Int.minutesMs: Long get() = this * TimerLengths.MINUTE_MS

private val DRIFTS = listOf(
    Drift(0, 0),
    Drift(1, 0),
    Drift(1, 1),
    Drift(0, 1),
    Drift(-1, 1),
    Drift(-1, 0),
    Drift(-1, -1),
    Drift(0, -1),
    Drift(1, -1),
)
private const val APART_MS = TimerLengths.MINUTE_MS
private const val HALF = 0.5f
private const val QUARTER = 0.25f
private const val DISC_STEPS = 720
private const val QUICKEST_STEP_MS = 50L
