package com.dewijones92.totum.kids

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

public data class Stirring(
    val turns: Float = 0f,
    val enough: Float = ENOUGH,
    private val last: Float? = null,
) {
    public val done: Boolean get() = turns >= enough
    public val share: Float get() = (turns / enough).coerceIn(0f, 1f)

    public fun to(at: Dot, middle: Dot): Stirring {
        val angle = atan2(at.y - middle.y, at.x - middle.x) / FULL_TURN
        if (last == null) return copy(last = angle)
        val moved = abs(angle - last).let { minOf(it, 1 - it) }
        return copy(turns = turns + moved, last = angle)
    }

    public fun lifted(): Stirring = copy(last = null)

    public companion object {
        public const val ENOUGH: Float = 3f
        private const val FULL_TURN = (2 * PI).toFloat()
    }
}
