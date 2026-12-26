@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids.mango

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

public fun Treasure.draw(pen: Pen): Unit = when (wears) {
    Wears.ON_THE_HEAD -> pen.around(0f, 84f, 0f) { pen.onTheHead(this) }
    Wears.OVER_THE_EYES -> pen.around(0f, 17f, 0f) { pen.overTheEyes(this) }
    Wears.IN_THE_HAND -> if (this == Treasure.TINY_GUITAR) pen.guitar(-20f, 10f) else pen.spoon(0f, 26f)
}

internal val Treasure.coversTheTuft: Boolean get() = this == Treasure.BAKERS_HAT || this == Treasure.STRAW_HAT

internal fun Pen.onTheHead(hat: Treasure?) = when (hat) {
    Treasure.DRIVERS_CAP -> driversCap()
    Treasure.BAKERS_HAT -> bakersHat()
    Treasure.CROWN -> crown()
    Treasure.STRAW_HAT -> strawHat()
    else -> Unit
}

internal fun Pen.overTheEyes(glasses: Treasure?) = when (glasses) {
    Treasure.GOGGLES -> glasses(Paint.GLASS, 0.34f, Paint.STRAW_DARK, thick = 10f)
    Treasure.SUNGLASSES -> glasses(Paint.INK, 0.72f, Paint.RED, thick = 6f)
    else -> Unit
}

internal fun Pen.inTheHand(held: Treasure?, hand: Chain) {
    if (held == Treasure.WOODEN_SPOON) spoon(hand.x(2), hand.y(2))
}

private fun Pen.spoon(x: Float, y: Float) = around(x, y, 14f) {
    from(0f, 26f)
    to(0f, -44f)
    stroke(Paint.STRAW_DARK, 8f)
    oval(0f, -58f, 15f, 20f, Paint.STRAW_DARK)
    oval(0f, -58f, 9f, 13f, Paint.STRAW)
}

internal fun Pen.onTheTummy(held: Treasure?, body: Chain, lies: Float) {
    if (held == Treasure.TINY_GUITAR && lies < 0.5f) guitar(body.x(1), body.y(1) + 4f)
}

private fun Pen.guitar(x: Float, y: Float) = around(x, y, -28f) {
    from(20f, 0f)
    to(92f, 0f)
    stroke(Paint.STRAW_DARK, 11f)
    oval(-24f, 0f, 32f, 29f, Paint.RED)
    oval(14f, 0f, 24f, 22f, Paint.RED)
    oval(4f, 0f, 11f, 11f, Paint.INK)
    for (string in -1..1) {
        from(-36f, string * 3f)
        to(98f, string * 2f)
        stroke(Paint.WHITE, 1.2f)
    }
    oval(98f, 0f, 12f, 9f, Paint.STRAW_DARK)
}

private fun Pen.driversCap() = around(0f, -48f, -5f) {
    shape(CAP, Paint.CLOTH)
    shape(CAP_BAND, Paint.CLOTH_DARK)
    shape(CAP_PEAK, Paint.INK)
    oval(0f, -24f, 9f, 9f, Paint.GOLD)
}

private fun Pen.bakersHat() = around(0f, -52f, -6f) {
    puffs(EDGE_OF_THE_HAT, Paint.STRAW_DARK)
    shape(BAKER_BAND, Paint.WHITE)
    stroke(Paint.STRAW_DARK, EDGE_OF_THE_HAT * 2)
    puffs(0f, Paint.WHITE)
    shape(BAKER_BAND, Paint.WHITE)
    line(BAKER_FOLD, Paint.STRAW_DARK, 3.5f)
}

private fun Pen.puffs(more: Float, paint: Paint) {
    oval(-34f, -46f, 30f + more, 27f + more, paint)
    oval(34f, -46f, 30f + more, 27f + more, paint)
    oval(0f, -58f, 36f + more, 32f + more, paint)
}

private fun Pen.crown() = around(0f, -50f, 7f) {
    from(-46f, 6f)
    CROWN_TOPS.forEach { (x, y) -> to(x, y) }
    to(46f, 6f)
    bend(0f, -8f, -46f, 6f)
    fill(Paint.GOLD)
    CROWN_TOPS.filterIndexed { nth, _ -> nth % 2 == 0 }.forEach { (x, y) -> oval(x, y, 6f, 6f, Paint.RED) }
}

private fun Pen.strawHat() = around(0f, -46f, -6f) {
    oval(0f, 0f, 96f, 15f, Paint.STRAW_DARK)
    shape(STRAW_DOME, Paint.STRAW)
    line(STRAW_RIBBON, Paint.RED, 10f)
}

private fun Pen.glasses(lens: Paint, alpha: Float, rim: Paint, thick: Float) {
    for (side in SIDEWAYS) {
        from(side * 54f, -20f)
        to(side * 76f, -21f)
        stroke(rim, thick)
    }
    for (x in EYES) {
        oval(x, -17f, 25f, 25f, lens, alpha)
        oval(x - 9f, -27f, 6f, 4f, Paint.WHITE, 0.7f)
        ring(x, -17f, 25f, rim, thick)
    }
}

private fun Pen.ring(x: Float, y: Float, far: Float, rim: Paint, thick: Float) {
    from(x + far, y)
    repeat(SIDES) { nth ->
        val half = (nth * 2 + 1) * PI.toFloat() / SIDES
        val whole = (nth * 2 + 2) * PI.toFloat() / SIDES
        val out = far / cos(PI.toFloat() / SIDES)
        bend(x + cos(half) * out, y + sin(half) * out, x + cos(whole) * far, y + sin(whole) * far)
    }
    stroke(rim, thick)
}

private const val SIDES = 8
private val SIDEWAYS = floatArrayOf(-1f, 1f)
private val EYES = floatArrayOf(-28f, 28f)
private val CROWN_TOPS = listOf(-54f to -44f, -28f to -20f, 0f to -56f, 28f to -20f, 54f to -44f)
private val CAP = floatArrayOf(
    -62f, 8f, -70f, -30f, -28f, -42f, 6f, -52f, 40f, -40f, 66f, -28f, 58f, 8f, 0f, -8f, -62f, 8f,
)
private val CAP_BAND = floatArrayOf(
    -62f, 10f, 0f, -10f, 58f, 10f, 60f, -4f, 58f, -8f, 0f, -26f, -62f, -8f, -66f, 0f, -62f, 10f,
)
private val CAP_PEAK = floatArrayOf(4f, -2f, 58f, -4f, 92f, 14f, 60f, 24f, 8f, 10f, 0f, 4f, 4f, -2f)
private const val EDGE_OF_THE_HAT = 3f
private val BAKER_BAND = floatArrayOf(
    -48f, -40f, 0f, -30f, 48f, -40f, 50f, -10f, 46f, 6f, 0f, -8f, -46f, 6f, -50f, -10f, -48f, -40f,
)
private val BAKER_FOLD = floatArrayOf(-46f, -8f, 0f, -22f, 46f, -8f)
private val STRAW_DOME = floatArrayOf(-50f, -2f, -48f, -52f, 0f, -52f, 48f, -52f, 50f, -2f, 0f, 10f, -50f, -2f)
private val STRAW_RIBBON = floatArrayOf(-49f, -10f, 0f, 2f, 49f, -10f)
