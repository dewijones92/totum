@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Movement
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal class Way(val from: Dot, val to: Dot, val movement: Movement) {
    fun at(share: Float): Dot = when (movement) {
        Movement.TOUCH, Movement.LISTEN -> Dot(to.x, to.y + 0.1f * (1f - share))
        Movement.TURN -> {
            val angle = PI.toFloat() * (1f + 2f * share)
            val across = (to.x - from.x) / 2f
            Dot(from.x + across + across * cos(angle), from.y + across * 0.7f * sin(angle))
        }
        Movement.WIPE -> between(1f - abs(1f - 2f * share))
        Movement.DRAG, Movement.DRAW -> between(share)
    }

    private fun between(share: Float) = Dot(from.x + (to.x - from.x) * share, from.y + (to.y - from.y) * share)
}
