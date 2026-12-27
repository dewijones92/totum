package com.dewijones92.totum.kids

internal object CountRules : GameRules {
    override fun possible(bag: Bag): Boolean = countable(bag).size >= FEWEST_COUNTED

    override fun deal(bag: Bag, before: Int): Round {
        val numbers = countable(bag)
        val most = minOf(numbers.size, if (before < SMALL_COUNTS) SMALL_COUNT else numbers.size)
        val count = bag.random.nextInt(FEWEST_COUNTED, most + 1)
        return CountRound(bag.language, CountRound.COUNTED.random(bag.random), numbers.take(count))
    }

    private fun countable(bag: Bag): List<Word> = Words.numbers.takeWhile { it in bag.words }

    private const val FEWEST_COUNTED = 3
    private const val SMALL_COUNT = 5
    private const val SMALL_COUNTS = 3
}

public data class CountRound(
    override val language: Language,
    val thing: String,
    val numbers: List<Word>,
    val counted: List<Int> = emptyList(),
) : Round {
    override val game: Game get() = Game.COUNT
    override val wagons: Int get() = numbers.size
    override val friends: List<Friend> get() = counted.indices.map { Friend(thing, number(it + 1)) }

    override val words: Set<Word> get() = numbers.toSet()

    override fun inLanguage(other: Language): Round = copy(language = other)

    override fun tap(spot: Int): Turn {
        if (spot !in numbers.indices || spot in counted) return Turn(this, listOfNotNull(friends.lastOrNull()?.says))
        val next = copy(counted = counted + spot)
        val said = next.number(next.counted.size)
        return Turn(next, if (next.finished) listOf(said, said) else listOf(said), Pick.RIGHT)
    }

    private fun number(count: Int) = numbers[count - 1].clip(language)

    public companion object {
        public val COUNTED: List<String> = listOf("🦕", "🦆", "🚃")
    }
}
