@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

internal class MangoBody {
    private val trunk = Ribbon(4)
    private val brush = Ribbon(7)
    private val arm = Ribbon(3)
    private val widths = FloatArray(4)
    private val tailWidths = FloatArray(TAIL_WIDE.size)

    fun tail(pen: Pen, bones: Bones, rig: Rig) {
        val coils = rig[Joint.COILS].coerceIn(0f, 1f)
        repeat(tailWidths.size) { tailWidths[it] = TAIL_WIDE[it] + (COIL_WIDE - TAIL_WIDE[it]) * coils }
        brush.along(bones.tail, tailWidths)
        brush.draw(pen, Paint.FUR)
        repeat(RUNS) { nth -> brush.draw(pen, Paint.TIP, alpha = 0.11f, from = 0.46f + nth * 0.033f) }
    }

    fun trunk(pen: Pen, bones: Bones, rig: Rig) {
        val lies = rig[Joint.LIES].coerceIn(0f, 1f)
        val stout = 2f - rig[Joint.TALL]
        repeat(widths.size) { widths[it] = (STANDS_WIDE[it] + (LIES_WIDE[it] - STANDS_WIDE[it]) * lies) * stout }
        val middleX = (bones.body.x(1) + bones.body.x(2)) / 2f
        val middleY = (bones.body.y(1) + bones.body.y(2)) / 2f
        trunk.along(bones.body, widths, middleX, middleY)
        pen.around(middleX, middleY, 0f) { trunk.draw(pen, Paint.HONEY, flat = 0.62f + 0.38f * lies) }
        trunk.along(bones.body, widths, middleX, middleY - 24f * lies)
        pen.around(middleX, middleY, 0f) {
            trunk.draw(pen, Paint.CREAM, thick = 0.7f - 0.28f * lies, flat = 0.55f + 0.45f * lies)
        }
    }

    fun feet(pen: Pen, bones: Bones, rig: Rig) {
        val lies = rig[Joint.LIES].coerceIn(0f, 1f)
        val kicks = (rig[Joint.LIFT] / 104f).coerceIn(0f, 1f) * 30f
        pen.foot(bones.feet.x(0), bones.feet.y(0), kicks + 170f * lies, if (lies > 0.5f) 1f else -1f)
        pen.foot(bones.feet.x(1), bones.feet.y(1), -kicks + 170f * lies, 1f)
    }

    fun arm(pen: Pen, bones: Chain, points: Boolean) {
        arm.along(bones, ARM_WIDE)
        arm.draw(pen, Paint.ARM)
        val turned = atan2(bones.y(2) - bones.y(1), bones.x(2) - bones.x(1)) * 180f / PI.toFloat() + 90f
        pen.around(bones.x(2), bones.y(2), turned) {
            if (points) {
                pen.from(2f, -10f)
                pen.to(2f, -36f)
                pen.stroke(Paint.ARM, 12f)
            }
            pen.oval(0f, -3f, 16f, 15f, Paint.ARM)
            for (side in FINGERS) {
                pen.from(side, -8f)
                pen.to(side, -14f)
                pen.stroke(Paint.TIP, 2.4f)
            }
        }
    }

    fun scarf(pen: Pen, bones: Bones, rig: Rig, tiny: Boolean) {
        val lies = rig[Joint.LIES].coerceIn(0f, 1f)
        val turned = rig[Joint.LEAN] * (1f - lies) + 42f * lies
        pen.around(bones.body.x(3), bones.body.y(3) + 7f, turned) {
            val blows = 158f + rig[Joint.SCARF] - turned * 0.6f
            for (nth in LEAVES downTo 0) {
                val way = (blows + nth * (5f + rig[Joint.SCARF] * 0.1f)) * PI.toFloat() / 180f
                val far = nth * 30f
                pen.leaf(-24f + cos(way) * far, sin(way) * far, blows + if (nth % 2 == 0) -20f else 24f, nth, tiny)
            }
            pen.shape(BAND, Paint.LEAF_DARK)
            pen.line(BAND_LIGHT, Paint.LEAF_LIGHT, 3f)
        }
    }
}

private fun Pen.foot(x: Float, y: Float, turned: Float, side: Float) = around(x, y, turned, wide = side) {
    shape(FOOT, Paint.ARM)
    for (toe in TOES) {
        from(toe, 6f)
        to(toe, 0f)
        stroke(Paint.TIP, 2.4f)
    }
}

private fun Pen.leaf(x: Float, y: Float, turned: Float, nth: Int, tiny: Boolean) = around(x, y, turned) {
    shape(LEAF, if (nth % 2 == 0) Paint.LEAF else Paint.LEAF_LIGHT)
    if (!tiny) {
        from(7f, 0f)
        to(50f, 0f)
        stroke(Paint.LEAF_DARK, 2.4f)
    }
}

private const val RUNS = 15
private const val COIL_WIDE = 5.5f
private const val LEAVES = 3
private val STANDS_WIDE = floatArrayOf(61f, 65f, 52f, 34f)
private val LIES_WIDE = floatArrayOf(45f, 56f, 48f, 32f)
private val TAIL_WIDE = floatArrayOf(24f, 33f, 38f, 39f, 37f, 31f, 21f)
private val ARM_WIDE = floatArrayOf(14f, 13.5f, 12f)
private val FINGERS = floatArrayOf(-5f, 5f)
private val TOES = floatArrayOf(10f, 24f)
private val FOOT = floatArrayOf(
    -24f, -13f, -8f, -23f, 10f, -17f, 34f, -14f, 36f, -3f, 36f, 7f, 24f, 7f, 10f, 9f, -4f, 7f, -28f, 8f, -28f, -4f,
    -28f, -10f, -24f, -13f,
)
private val LEAF = floatArrayOf(0f, 0f, 14f, -23f, 36f, -18f, 52f, -13f, 62f, 0f, 52f, 13f, 36f, 18f, 14f, 23f, 0f, 0f)
private val BAND = floatArrayOf(
    -42f, -12f, 0f, 8f, 42f, -12f, 50f, 0f, 38f, 10f, 0f, 26f, -38f, 10f, -50f, 0f, -42f, -12f,
)
private val BAND_LIGHT = floatArrayOf(-28f, 3f, 0f, 14f, 28f, 3f)
