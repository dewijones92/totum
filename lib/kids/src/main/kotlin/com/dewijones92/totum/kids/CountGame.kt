package com.dewijones92.totum.kids

internal object CountRules : GameRules {
    override fun possible(bag: Bag): Boolean = countable(bag).size >= FEWEST_COUNTED

    override fun deal(bag: Bag, step: Step): Round {
        val numbers = countable(bag)
        val rung = checkNotNull(Ladder.rung(Game.COUNT, step))
        val most = minOf(numbers.size, rung.sizes.last)
        val count = bag.random.nextInt(minOf(most, rung.sizes.first), most + 1)
        val first = CountRound.COUNTED.random(bag.random)
        val second = if (rung.grouped && count >= MIN_GROUPED) {
            (CountRound.COUNTED - first).random(bag.random)
        } else {
            null
        }
        val split = if (second != null) bag.random.nextInt(MIN_IN_GROUP, count - MIN_IN_GROUP + 1) else count
        return CountRound(bag.language, first, numbers.take(count), secondThing = second, firstGroup = split)
    }

    private fun countable(bag: Bag): List<Word> = Words.numbers.takeWhile { it in bag.words }

    private const val FEWEST_COUNTED = 3
    private const val MIN_GROUPED = 4
    private const val MIN_IN_GROUP = 2
}

public data class CountRound(
    override val language: Language,
    val thing: String,
    val numbers: List<Word>,
    val counted: List<Int> = emptyList(),
    val secondThing: String? = null,
    val firstGroup: Int = numbers.size,
) : Round {
    override val game: Game get() = Game.COUNT
    override val wagons: Int get() = numbers.size
    override val friends: List<Friend>
        get() = counted.mapIndexed { nth, spot -> Friend(thingAt(spot), number(nth + 1)) }
    public val grouped: Boolean get() = secondThing != null && firstGroup in 1 until numbers.size

    override val words: Set<Word> get() = numbers.toSet()

    public fun thingAt(spot: Int): String = if (grouped && spot >= firstGroup) checkNotNull(secondThing) else thing

    public fun groupOf(spot: Int): Int = if (grouped && spot >= firstGroup) 1 else 0

    override fun inLanguage(other: Language): Round = copy(language = other)

    override fun tap(spot: Int): Turn {
        if (spot !in numbers.indices || spot in counted) return Turn(this, listOfNotNull(friends.lastOrNull()?.says))
        val next = copy(counted = counted + spot)
        val said = next.number(next.counted.size)
        return Turn(next, if (next.finished) listOf(said, said) else listOf(said), Pick.RIGHT)
    }

    private fun number(count: Int) = numbers[count - 1].clip(language)

    public companion object {
        public val COUNTED: List<String> = listOf("🦕", "🦆", "🚃", "🐸")
    }
}
