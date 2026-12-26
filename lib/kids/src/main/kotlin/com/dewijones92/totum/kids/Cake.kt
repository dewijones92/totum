package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable

@Serializable
public data class Dot(val x: Float, val y: Float) {
    internal fun near(other: Dot): Boolean = within(CLOSEST, other)

    internal fun within(reach: Float, other: Dot): Boolean {
        val across = x - other.x
        val down = y - other.y
        return across * across + down * down < reach * reach
    }

    private companion object {
        const val CLOSEST = 0.012f
    }
}

@Serializable
public data class Line(val colour: WordId, val dots: List<Dot>)

@Serializable
public data class Topping(val drawn: String, val at: Dot)

@Serializable
public data class Cake(
    val layers: Int = 0,
    val lines: List<Line> = emptyList(),
    val toppings: List<Topping> = emptyList(),
    val candles: Int = 0,
) {
    public val baked: Boolean get() = layers > 0

    private val room: Int get() = MOST_DOTS - lines.sumOf { it.dots.size }

    public fun begin(colour: WordId, at: Dot): Cake =
        if (room > 0) copy(lines = lines + Line(colour, listOf(at))) else this

    public fun draw(to: Dot): Cake {
        val line = lines.lastOrNull() ?: return this
        if (room <= 0 || to.near(line.dots.last())) return this
        return copy(lines = lines.dropLast(1) + line.copy(dots = line.dots + to))
    }

    public fun with(topping: Topping): Cake = copy(toppings = (toppings + topping).takeLast(MOST_TOPPINGS))

    public companion object {
        public const val MOST_DOTS: Int = 3_000
        public const val MOST_TOPPINGS: Int = 40
    }
}
