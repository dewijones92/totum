@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.random.Random

public data class Pattern(val row: List<Int>, val hung: Int) {
    public val asked: Int? get() = row.getOrNull(hung)
    public val done: Boolean get() = asked == null
    public val colours: List<Int> get() = row.distinct().sorted()

    public fun hang(colour: Int): Pattern = if (colour == asked) copy(hung = hung + 1) else this
}

public enum class Paint { RED, YELLOW, BLUE }

public enum class Mixed(public val from: Set<Paint>) {
    ORANGE(setOf(Paint.RED, Paint.YELLOW)),
    GREEN(setOf(Paint.YELLOW, Paint.BLUE)),
    PURPLE(setOf(Paint.RED, Paint.BLUE)),
    ;

    public val word: WordId get() = WordId(name.lowercase())
}

public data class Mixing(val wanted: List<Mixed>, val nth: Int = 0, val poured: Set<Paint> = emptySet()) {
    public val asked: Mixed? get() = wanted.getOrNull(nth)
    public val done: Boolean get() = asked == null
    public val next: Paint? get() = asked?.from?.firstOrNull { it !in poured }

    public fun pour(paint: Paint): Mixing {
        val left = asked?.from.orEmpty() - poured
        return when {
            paint !in left -> this
            left.size == 1 -> Mixing(wanted, nth + 1)
            else -> copy(poured = poured + paint)
        }
    }
}

public enum class Feeling(public val drawn: String, public val helps: String) {
    SAD("😢", "🧸"),
    SLEEPY("😴", "🌙"),
    HUNGRY("😋", "🍚"),
    ;

    public val word: WordId get() = WordId(name.lowercase())
}

public object NightMarket {
    public val OTHERS: List<String> = listOf("🥁", "🧼", "🎸")
    public val FRUIT: List<Passenger.Ours> = listOf("🍎" to "apple", "🍌" to "banana", "🍇" to "grapes")
        .map { (drawn, word) -> Passenger.Ours(drawn, WordId(word)) }
    private val ROWS = listOf(
        listOf(0, 1, 0, 1, 0, 1),
        listOf(0, 1, 0, 1, 0, 1),
        listOf(0, 0, 1, 0, 0, 1),
        listOf(0, 1, 1, 0, 1, 1),
        listOf(0, 1, 2, 0, 1, 2),
        listOf(0, 1, 2, 0, 1, 2),
    )

    public fun customers(step: Step, random: Random): Serving {
        val most = 3 + step.ordinal / 2
        val counts = (1..most).shuffled(random).take(FRUIT.size).sorted()
        return Serving(counts.zip(FRUIT.indices.shuffled(random), ::Order))
    }

    public fun lanterns(step: Step, random: Random): Pattern {
        val colours = Mixed.entries.indices.shuffled(random)
        return Pattern(ROWS[step.ordinal].map(colours::get), hung = if (step.ordinal % 2 == 0) 4 else 3)
    }

    public fun paints(random: Random): Mixing = Mixing(Mixed.entries.shuffled(random))

    public fun stirs(step: Step): Int = 1 + step.ordinal / 2

    public fun isShown(step: Step): Boolean = step < Step.THIRD

    public fun feelings(step: Step, random: Random): Sorting {
        val friends = Feeling.entries.indices.shuffled(random)
        val helps = friends.mapIndexed { friend, feeling -> Piece(feeling, goesTo = friend) }
        val others = List(step.ordinal / 2) { Piece(Feeling.entries.size + it, goesTo = null) }
        return Sorting(helps + others, inOrder = true).mixed(random)
    }
}
