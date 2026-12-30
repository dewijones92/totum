@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.random.Random

public enum class BonePart(public val drawn: String) {
    RIBS("ribs"),
    LEGS("legs"),
    TAIL("tail"),
    NECK("neck"),
    SKULL("skull"),
}

public object Valley {
    public const val DINOSAURS: Int = 3
    public val FOOD: List<Passenger.Ours> = listOf(
        "🍎" to "apple",
        "🍌" to "banana",
        "🍇" to "grapes",
        "🍅" to "tomato",
        "🍃" to "leaf",
        "🥕" to "carrot",
    ).map { (drawn, word) -> Passenger.Ours(drawn, WordId(word)) }

    public fun digging(step: Step): Int = (3 + step.ordinal / 2).coerceAtMost(BonePart.entries.size)

    public fun bones(step: Step, random: Random): Sorting {
        val missing = BonePart.entries.takeLast((3 + step.ordinal / 2).coerceAtMost(BonePart.entries.size))
        return Sorting(missing.map { Piece(it.ordinal) }).mixed(random)
    }

    public fun meal(step: Step, random: Random): Sorting {
        val food = FOOD.indices.shuffled(random)
        val wanted = food.take(DINOSAURS).mapIndexed { eats, kind -> Piece(kind, goesTo = eats) }
        val others = food.drop(DINOSAURS).take((step.ordinal + 1) / 2).map { Piece(it, goesTo = null) }
        return Sorting(wanted + others, inOrder = true).mixed(random)
    }

    public fun foodIsShown(step: Step): Boolean = step < Step.THIRD

    public fun hatch(ride: Int): List<Passenger.Ours> {
        val inside = listOf("🦕" to "dinosaur", "🦖" to "dinosaur", "🦆" to "duck")
        return List(inside.size) { inside[(it + ride) % inside.size] }
            .map { (drawn, word) -> Passenger.Ours(drawn, WordId(word)) }
    }
}
