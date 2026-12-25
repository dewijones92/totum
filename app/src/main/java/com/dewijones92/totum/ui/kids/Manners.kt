@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal enum class Manner { HOP, FLY, SWAY, DRIVE, LAUNCH, POP }

internal data class Pose(
    val x: Float = 0f,
    val y: Float = 0f,
    val tilt: Float = 0f,
    val wide: Float = 1f,
    val tall: Float = 1f,
)

private val HOPS = setOf(
    "🐸", "🐰", "🐑", "🐶", "🐱", "🦆", "🐔", "🐵", "🐷", "🐴", "🐮", "🐭", "🦊", "🦕", "🦖", "👶", "🚃",
)
private val FLIES = setOf("🐦", "🦋", "🐝", "🐉", "✈️", "🚁")
private val SWAYS = setOf("🐍", "🐟", "🐳", "🐘", "🦁", "🐯", "🐻", "⛵", "🍌", "🌋")
private val DRIVES = setOf("🚂", "🚗", "🚌", "🚚", "🚜", "🚲", "🚑")

internal fun mannerOf(drawn: String): Manner = when (drawn) {
    in HOPS -> Manner.HOP
    in FLIES -> Manner.FLY
    in SWAYS -> Manner.SWAY
    in DRIVES -> Manner.DRIVE
    "🚀" -> Manner.LAUNCH
    else -> Manner.POP
}

internal fun poseOf(manner: Manner, moved: Float, seconds: Float, seed: Int): Pose {
    val breath = sin(seconds * 1.6f + seed * 1.3f)
    if (moved >= 1f) return Pose(tilt = breath * 1.2f, wide = 1f - breath * 0.012f, tall = 1f + breath * 0.018f)
    val left = 1f - moved
    return when (manner) {
        Manner.HOP -> abs(turns(moved, 1.5f)).let { up ->
            Pose(y = -up * left * 0.45f, wide = 1f + (1f - up) * left * 0.14f, tall = 1f - (1f - up) * left * 0.16f)
        }
        Manner.FLY -> Pose(x = turns(moved, 1f) * 0.24f, y = -turns(moved, 0.5f) * 0.3f, tilt = turns(moved, 1f) * 14f)
        Manner.SWAY -> Pose(tilt = turns(moved, 2.5f) * left * 18f, y = -turns(moved, 0.5f) * 0.05f)
        Manner.DRIVE -> Pose(x = -turns(moved, 1f) * left * 0.55f, y = -abs(turns(moved, 6f)) * left * 0.03f)
        Manner.LAUNCH -> Pose(y = if (moved < 0.5f) -moved * moved * 7f else left * left * 7f)
        Manner.POP -> (turns(moved, 1.5f) * left * 0.35f).let { Pose(wide = 1f + it, tall = 1f + it) }
    }
}

private fun turns(moved: Float, times: Float): Float = sin(moved * times * 2f * PI.toFloat())
