@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

internal data class Shot(val unit: Float, val start: Float, val lift: Float) {
    fun wagonAt(nth: Int): Float = start + unit * (ENGINE_LENGTH + nth + 0.44f)

    fun toward(other: Shot, share: Float): Shot = Shot(
        unit = between(unit, other.unit, share),
        start = between(start, other.start, share),
        lift = between(lift, other.lift, share),
    )
}

internal class Rolling(
    val rest: Shot,
    val shot: () -> Shot = { rest },
    val by: () -> Float = { 0f },
    val sitsUp: Float = 0f,
    val gone: (wagon: Int) -> Boolean = { false },
)

internal data class Stage(val wide: Float, val high: Float, val tallest: Float) {
    private val raised = high * 0.24f

    fun whole(wagons: Int): Shot = wagonIn(wide, wagons, tallest).let { unit ->
        Shot(unit, middled(unit, wagons), unit * RAIL)
    }

    fun atRest(wagons: Int): Shot {
        val unit = wagonIn(wide, minOf(wagons, SEEN_AT_REST), tallest)
        val seen = minOf(wagons, (wide * WIDTH_SHARE / unit - ENGINE_LENGTH + 0.01f).toInt())
        return Shot(unit, middled(unit, seen), unit * RAIL)
    }

    fun arrived(wagons: Int): Shot = atRest(wagons).copy(lift = raised)

    fun close(wagons: Int): Shot {
        val unit = minOf(wide * WIDTH_SHARE / (ENGINE_LENGTH + 1.4f), high * 0.36f / TALL)
        return Shot(unit, maxOf(wide * 0.04f, middled(unit, wagons)), raised)
    }

    fun onTheBridge(wagons: Int): Shot = wagonIn(wide, wagons, high * 0.36f).let { unit ->
        Shot(unit, middled(unit, wagons), raised)
    }

    fun onTheWay(way: Float, wagons: Int): Shot {
        val drawnBack = eased((way - 0.42f) / 0.28f) * (1f - eased((way - 0.95f) / 0.24f))
        return whole(wagons)
            .toward(close(wagons), eased(way / 0.32f))
            .toward(onTheBridge(wagons), drawnBack)
            .toward(arrived(wagons), eased((way - Trip.WAY + 0.6f) / 0.6f))
    }

    private fun middled(unit: Float, wagons: Int) = (wide - unit * (wagons + ENGINE_LENGTH)) / 2
}

internal data class Spot(val x: Float, val foot: Float, val side: Float) {
    fun toward(other: Spot, share: Float): Spot = Spot(
        x = between(x, other.x, share),
        foot = between(foot, other.foot, share),
        side = between(side, other.side, share),
    )
}

internal class Field(private val stage: Stage, private val friends: Int, largest: Float) {
    val side = minOf(stage.wide * WIDTH_SHARE / friends, largest)
    private val sideways = stage.wide > stage.high

    fun small(nth: Int, train: Float): Spot =
        Spot(stage.wide / 2 + fromTheMiddle(nth) * side, stage.high - train, side)

    fun large(nth: Int): Spot {
        val large =
            if (sideways) minOf(stage.wide / 6.6f, stage.high * 0.3f) else minOf(stage.wide / 3.7f, stage.high * 0.15f)
        val apart = if (friends == 1) 0f else minOf(large * 1.2f, (stage.wide * 0.96f - large) / (friends - 1))
        val behind = if (sideways) 0.92f else 0.865f
        return Spot(
            x = stage.wide / 2 + fromTheMiddle(nth) * apart,
            foot = stage.high * if (inFront(nth)) 0.975f else behind,
            side = large,
        )
    }

    fun inFront(nth: Int): Boolean = nth % 2 == 1

    private fun fromTheMiddle(nth: Int) = nth - (friends - 1) / 2f
}

internal fun wagonIn(width: Float, wagons: Int, tallest: Float): Float =
    minOf(width * WIDTH_SHARE / (wagons + ENGINE_LENGTH), tallest / TALL)

private fun between(from: Float, to: Float, share: Float) = from + (to - from) * share

private fun eased(share: Float): Float = share.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

internal const val TALL = 1.7f
internal const val RAIL = 0.14f
internal const val ENGINE_LENGTH = 1.38f
private const val WIDTH_SHARE = 0.94f
private const val SEEN_AT_REST = 3
