package com.dewijones92.totum.kids

import kotlin.math.exp
import kotlin.math.sqrt

public data class Drive(
    val ride: Ride,
    val at: Float = 0f,
    val speed: Float = 0f,
    val met: Int = 0,
    val stood: Float = 0f,
    val called: Boolean = false,
    val goesOn: Boolean = false,
) {
    public val next: Met? get() = ride.meets.getOrNull(met)
    public val stands: Boolean get() = next?.let { it.what.stopsTheTrain && at >= it.at } == true
    public val waits: Boolean get() = stands && !called && stood >= LEAST_STAND
    public val arrived: Boolean get() = at >= ride.long
    private val halt: Float get() = next?.takeIf { it.what.stopsTheTrain }?.at ?: ride.long

    public fun touched(): Drive =
        if (stands) copy(called = true) else copy(speed = (speed + PUSH).coerceAtMost(FASTEST))

    public fun calledOn(): Drive = if (stands) copy(called = true) else copy(goesOn = true)

    public fun leapt(): Drive = when {
        stands -> answered()
        next?.let { at < it.at } == true -> copy(at = next?.at ?: at, stood = LEAST_STAND)
        next != null -> answered().leapt()
        else -> copy(at = ride.long)
    }

    public fun after(seconds: Float, held: Boolean): Drive {
        if (arrived) return this
        if (stands) return standing(seconds, held)
        val wanted = if (held || goesOn) CRUISE else SLOW
        val slows = speed > wanted
        val share = 1f - exp(-seconds / if (slows) ROLLS_OUT else PICKS_UP)
        val brakes = maxOf(sqrt(2f * BRAKE * (halt - at).coerceAtLeast(0f)), CREEP)
        val now = (speed + (wanted - speed) * share).coerceAtMost(brakes)
        val there = at + now * seconds
        if (there >= halt) return copy(at = halt, speed = 0f, stood = 0f, goesOn = false)
        val passed = next?.takeUnless { it.what.stopsTheTrain }?.let { there >= it.at } == true
        return copy(at = there, speed = now, met = if (passed) met + 1 else met, goesOn = goesOn && !passed)
    }

    private fun standing(seconds: Float, held: Boolean): Drive {
        val longer = stood + seconds
        val goes = if (called) longer >= LEAST_STAND else held && longer >= HOLDS_ON
        return if (goes) answered() else copy(stood = longer)
    }

    private fun answered() = copy(met = met + 1, stood = 0f, called = false, goesOn = false)

    public companion object {
        public const val CRUISE: Float = 0.3f
        public const val SLOW: Float = 0.12f
        internal const val FASTEST = 0.4f
        internal const val PUSH = 0.16f
        internal const val LEAST_STAND = 0.7f
        internal const val HOLDS_ON = 1.4f
        private const val ROLLS_OUT = 1.6f
        private const val PICKS_UP = 0.35f
        private const val BRAKE = 0.12f
        private const val CREEP = 0.05f
    }
}
