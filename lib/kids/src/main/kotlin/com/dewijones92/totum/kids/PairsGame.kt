package com.dewijones92.totum.kids

internal object PairsRules : GameRules {
    override fun possible(bag: Bag): Boolean = bag.looks >= FEWEST_PICTURES

    override fun deal(bag: Bag, step: Step): Round {
        val rung = checkNotNull(Ladder.rung(Game.PAIRS, step))
        val all = bag.pictures()
        val picked = if (rung.alike) alikePictures(all, rung.sizes.first) else all.take(rung.sizes.first)
        return PairsRound(bag.language, (picked + picked).shuffled(bag.random))
    }

    private fun alikePictures(all: List<Picture>, count: Int): List<Picture> =
        all.groupBy { it.word.set }.values.firstOrNull { it.size >= count }?.take(count) ?: all.take(count)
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

    internal fun partnerOf(spot: Int): Int =
        cards.indices.first { it != spot && cards[it].word.id == cards[spot].word.id }

    override val words: Set<Word> get() = cards.map(Picture::word).toSet()

    override fun inLanguage(other: Language): Round = copy(language = other)

    override fun tap(spot: Int): Turn {
        val card = cards.getOrNull(spot) ?: return Turn(this, emptyList())
        val said = listOf(card.word.clip(language))
        val first = turned.singleOrNull()
        return when {
            faceUp(spot) -> Turn(this, said)
            first == null -> Turn(copy(turned = listOf(spot)), said)
            cards[first].word.id == card.word.id ->
                Turn(copy(matched = matched + card.word.id, turned = emptyList()), said, Pick.RIGHT)
            else -> Turn(copy(turned = listOf(first, spot)), said, Pick.SOMETHING_ELSE)
        }
    }
}
