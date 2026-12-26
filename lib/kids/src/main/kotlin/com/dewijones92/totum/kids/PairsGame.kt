package com.dewijones92.totum.kids

internal object PairsRules : GameRules {
    override fun possible(bag: Bag): Boolean = bag.looks >= FEWEST_PICTURES

    override fun deal(bag: Bag, before: Int): Round {
        val pairs = minOf(FEWEST_PAIRS + before / ROUNDS_BEFORE_MORE_PAIRS, MOST_PAIRS)
        val pictures = bag.pictures().take(pairs)
        return PairsRound(bag.language, (pictures + pictures).shuffled(bag.random))
    }

    private const val FEWEST_PAIRS = 2
    private const val MOST_PAIRS = 4
    private const val ROUNDS_BEFORE_MORE_PAIRS = 2
}

public data class PairsRound(
    override val language: Language,
    val cards: List<Picture>,
    val matched: List<WordId> = emptyList(),
    val turned: List<Int> = emptyList(),
) : Round {
    override val game: Game get() = Game.PAIRS
    override val wagons: Int get() = cards.size / 2
    override val friends: List<Friend>
        get() = matched.map { id -> cards.first { it.word.id == id }.friend(language) }

    public fun faceUp(spot: Int): Boolean = spot in turned || cards[spot].word.id in matched

    override val words: Set<Word> get() = cards.map(Picture::word).toSet()

    override fun inLanguage(other: Language): Round = copy(language = other)

    override fun tap(spot: Int): Turn {
        val card = cards.getOrNull(spot) ?: return Turn(this, emptyList())
        val said = listOf(card.word.clip(language))
        val first = turned.singleOrNull()
        val next = when {
            faceUp(spot) -> this
            first == null -> copy(turned = listOf(spot))
            cards[first].word.id == card.word.id -> copy(matched = matched + card.word.id, turned = emptyList())
            else -> copy(turned = listOf(first, spot))
        }
        return Turn(next, said)
    }
}
