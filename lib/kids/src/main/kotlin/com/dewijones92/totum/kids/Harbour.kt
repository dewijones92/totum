@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.random.Random

public object Harbour {
    public val SHAPES: List<Passenger.Ours> = listOf(
        "circle" to "circle",
        "square" to "square",
        "triangle" to "triangle",
        "❤️" to "heart",
        "⭐" to "star",
    ).map { (drawn, word) -> Passenger.Ours(drawn, WordId(word)) }

    public val BOATS: List<Passenger.Ours> =
        listOf("red", "yellow", "green", "blue").map { Passenger.Ours("boat $it", WordId(it)) }

    public fun bridge(step: Step, random: Random): Sorting {
        val shapes = SHAPES.indices.take((3 + step.ordinal / 2).coerceAtMost(SHAPES.size)).shuffled(random)
        return Sorting(shapes.mapIndexed { gap, shape -> Piece(shape, goesTo = gap) }).mixed(random)
    }

    public fun boats(step: Step, random: Random): Sorting {
        val each = if (step < Step.FOURTH) 1 else 2
        val colours = if (step == Step.FIRST || each > 1) 3 else BOATS.size
        val boats = BOATS.indices.take(colours).flatMap { colour -> List(each) { Piece(colour) } }
        return Sorting(boats.shuffled(random)).mixed(random)
    }

    public fun mud(step: Step): Int = (3 + step.ordinal / 2).coerceAtMost(5)

    public fun tower(step: Step, random: Random): Sorting {
        val blocks = (3 + step.ordinal / 2).coerceAtMost(5)
        return Sorting(List(blocks) { Piece(it, goesTo = 0) }, inOrder = true).mixed(random)
    }
}
