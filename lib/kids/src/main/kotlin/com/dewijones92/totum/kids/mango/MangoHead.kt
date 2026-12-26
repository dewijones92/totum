@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

internal fun Pen.head(rig: Rig, tiny: Boolean, tuft: Boolean) {
    around(-60f, -42f, rig[Joint.LEFT_EAR]) {
        oval(0f, 0f, 20f, 20f, Paint.FUR)
        oval(1f, 2f, 11f, 12f, Paint.CREAM)
    }
    around(46f, -48f, rig[Joint.RIGHT_EAR]) {
        shape(FLOPS, Paint.FUR)
        shape(FLOPS_INSIDE, Paint.CREAM)
    }
    if (tuft) around(0f, -48f, rig[Joint.HEAD] * -0.25f) { shape(TUFT, Paint.HONEY) }
    shape(FACE, Paint.HONEY)
    shape(MUZZLE, Paint.CREAM)
    oval(-58f, 19f, 12f, 8f, Paint.BLUSH, 0.55f)
    oval(58f, 19f, 12f, 8f, Paint.BLUSH, 0.55f)
    eye(-28f, rig, cheeky = true)
    eye(28f, rig, cheeky = false)
    brow(-29f, rig, slant = 1f)
    brow(29f, rig, slant = -1f)
    whiskers(-1f, if (tiny) 4f else 2.8f)
    whiskers(1f, if (tiny) 4f else 2.8f)
    around(0f, 19f, 0f) { mouth(rig, teeth = !tiny) }
    shape(NOSE, Paint.INK)
    oval(-7f, -1f, 6f, 3f, Paint.WHITE, 0.6f)
}

private fun Pen.eye(x: Float, rig: Rig, cheeky: Boolean) {
    val lids = rig[Joint.LIDS]
    if (lids < SHUT) return shutEye(x, laughs = rig[Joint.JAW] > 0.45f)
    val wide = 19.5f * (0.9f + 0.1f * lids)
    val high = 23.5f * lids
    val pupil = wide * if (lids > 1.1f) 0.46f else 0.68f
    around(x, -17f, 0f, wide = 1f, high = high / 23.5f) {
        oval(0f, 0f, wide + 2.6f, 26f, Paint.TIP)
        oval(0f, 0f, wide, 23.5f, Paint.WHITE)
        val toX = rig[Joint.LOOK_X].coerceIn(-1f, 1f) * (wide - pupil) * 0.85f
        val toY = rig[Joint.LOOK_Y].coerceIn(-1f, 1f) * (23.5f - pupil * 1.15f) * 0.85f
        oval(toX, toY, pupil, pupil * 1.15f, Paint.INK)
        oval(toX - pupil * 0.3f, toY - pupil * 0.46f, pupil * 0.37f, pupil * 0.41f, Paint.WHITE)
        oval(toX + pupil * 0.36f, toY + pupil * 0.34f, pupil * 0.17f, pupil * 0.17f, Paint.WHITE)
        val lid = rig[Joint.CHEEK].coerceIn(0f, 1f)
        if (cheeky && lid > 0.12f) {
            lid(wide + 3f, edge = -26f + 14f * lid)
        }
    }
}

private fun Pen.lid(wide: Float, edge: Float) {
    val half = asin(-edge / LID_HIGH)
    from(-cos(half) * wide, edge)
    for (nth in 1..LID_STEPS) {
        val turned = half + (PI.toFloat() - 2 * half) * nth / LID_STEPS
        to(-cos(turned) * wide, -sin(turned) * LID_HIGH)
    }
    fill(Paint.HONEY)
    from(-cos(half) * wide, edge)
    bend(0f, edge + 5f, cos(half) * wide, edge)
    stroke(Paint.TIP, 2.4f)
}

private fun Pen.shutEye(x: Float, laughs: Boolean) {
    val up = if (laughs) -1f else 1f
    from(x - 18f, -14f - 5f * up)
    bend(x, -14f + 19f * up, x + 18f, -14f - 5f * up)
    stroke(Paint.INK, 6f)
}

private fun Pen.brow(x: Float, rig: Rig, slant: Float) {
    val up = rig[Joint.BROWS]
    val cheek = rig[Joint.CHEEK].coerceIn(0f, 1f)
    val turned = slant * (-7f - 6f * up + 15f * cheek)
    around(x, -49f - 9f * up + (if (slant > 0f) 2f else -5f) * cheek, turned) {
        from(-15f, 2f)
        bend(0f, -7f, 15f, 2f)
        stroke(Paint.BROW, 6.5f)
    }
}

private fun Pen.whiskers(side: Float, thick: Float) {
    for (nth in -1..1) {
        from(side * 60f, 22f + nth * 7f)
        bend(side * 84f, 16f + nth * 11f, side * 106f, 19f + nth * 17f)
        stroke(Paint.TIP, thick)
    }
}

private fun Pen.mouth(rig: Rig, teeth: Boolean) {
    val open = rig[Joint.JAW].coerceIn(0f, 1.3f)
    val round = rig[Joint.ROUND_MOUTH].coerceIn(0f, 1f)
    if (open < 0.12f) return smile(rig[Joint.TONGUE])
    val wide = 37f - 21f * round
    val deep = 9f + 30f * open
    val top = 9f - 24f * round
    from(-wide, 0f)
    bend(0f, top, wide, 0f)
    bend(wide * 1.02f, deep, 0f, deep)
    bend(-wide * 1.02f, deep, -wide, 0f)
    fill(Paint.MOUTH)
    if (teeth && round < 0.4f && open > 0.4f) {
        from(-wide * 0.86f, 1.5f)
        bend(0f, top, wide * 0.86f, 1.5f)
        bend(wide * 0.6f, 11f, 0f, 13f)
        bend(-wide * 0.6f, 11f, -wide * 0.86f, 1.5f)
        fill(Paint.WHITE)
    }
    oval(0f, deep * 0.79f, wide * 0.5f, deep * 0.19f, Paint.TONGUE)
    if (round < 0.4f) {
        corner(-wide, -1f)
        corner(wide, 1f)
    }
}

private fun Pen.corner(x: Float, side: Float) {
    from(x + 5f * side, -4f)
    bend(x + 3f * side, 2f, x - 2f * side, 1f)
    stroke(Paint.INK, 4f)
}

private fun Pen.smile(tongue: Float) {
    if (tongue > 0.3f) oval(15f, 13f, 6.5f, 8f * tongue, Paint.TONGUE)
    from(-24f, 3f)
    bend(-12f, 17f, 0f, 4f)
    bend(12f, 17f, 24f, 3f)
    stroke(Paint.INK, 4.4f)
}

internal fun Pen.pebble(x: Float, y: Float, turned: Float) = around(x, y, turned) {
    oval(0f, 0f, 17f, 14f, Paint.PEBBLE)
    oval(-5f, -5f, 6f, 3f, Paint.PEBBLE_LIGHT)
    line(PEBBLE_SMILE, Paint.PEBBLE_DARK, 2.4f)
}

private const val SHUT = 0.28f
private const val LID_HIGH = 27f
private const val LID_STEPS = 10
private val PEBBLE_SMILE = floatArrayOf(-7f, 4f, 0f, 10f, 7f, 4f)
private val FACE = floatArrayOf(
    0f, -60f, 46f, -61f, 64f, -34f, 72f, -20f, 76f, -4f, 85f, 0f, 94f, 6f, 87f, 10f, 80f, 14f, 85f, 21f, 90f, 28f,
    81f, 30f, 73f, 30f, 54f, 58f, 0f, 58f, -54f, 58f, -73f, 30f, -81f, 30f, -90f, 28f, -85f, 21f, -80f, 14f,
    -87f, 10f, -94f, 6f, -85f, 0f, -76f, -4f, -72f, -20f, -64f, -34f, -46f, -61f, 0f, -60f,
)
private val MUZZLE = floatArrayOf(
    -67f, 26f, -60f, 0f, -28f, 5f, -14f, -6f, 0f, -4f, 14f, -6f, 28f, 5f, 60f, 0f, 67f, 26f, 52f, 57f, 0f, 57f,
    -52f, 57f, -67f, 26f,
)
private val NOSE = floatArrayOf(
    -20f, 1f, -18f, -8f, 0f, -8f, 18f, -8f, 20f, 1f, 18f, 13f, 0f, 19f, -18f, 13f, -20f, 1f,
)
private val TUFT = floatArrayOf(
    -30f, 2f, -46f, -46f, -4f, -66f, -14f, -44f, 0f, -34f, 20f, -64f, 60f, -54f, 40f, -44f, 40f, -30f, 58f, -38f,
    68f, -22f, 48f, -16f, 36f, 6f, 0f, 14f, -30f, 2f,
)
private val FLOPS = floatArrayOf(
    -10f, 6f, 2f, -20f, 26f, -17f, 56f, -8f, 56f, 26f, 54f, 40f, 42f, 39f, 33f, 17f, 8f, 16f, 0f, 14f, -10f, 6f,
)
private val FLOPS_INSIDE = floatArrayOf(6f, 2f, 34f, 0f, 44f, 30f, 52f, 26f, 49f, 14f, 40f, -10f, 6f, 2f)
