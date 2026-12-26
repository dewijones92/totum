package com.dewijones92.totum.kids

internal object ListenRules : GameRules {
    override fun possible(bag: Bag): Boolean = bag.looks >= FEWEST_PICTURES

    override fun deal(bag: Bag, step: Step): Round {
        val (new, known) = bag.pictures().partition { bag.isNew(it.word) }
        val some = new.take(maxOf(Ladder.newWords(step), LISTEN_PICTURES - known.size))
        val pictures = some + known.take(LISTEN_PICTURES - some.size)
        return ListenRound(bag.language, pictures.take(LISTEN_PICTURES).shuffled(bag.random))
    }

    private const val LISTEN_PICTURES = 6
}

public data class ListenRound(
    override val language: Language,
    val pictures: List<Picture>,
    val heard: List<Int> = emptyList(),
) : Round {
    override val game: Game get() = Game.LISTEN
    override val wagons: Int get() = pictures.size
    override val friends: List<Friend> get() = heard.map { pictures[it].friend(language) }

    override val words: Set<Word> get() = pictures.map(Picture::word).toSet()

    override fun inLanguage(other: Language): Round = copy(language = other)

    override fun tap(spot: Int): Turn {
        val picture = pictures.getOrNull(spot) ?: return Turn(this, emptyList())
        val said = listOf(picture.word.clip(language))
        return if (spot in heard) Turn(this, said) else Turn(copy(heard = heard + spot), said, Pick.RIGHT)
    }
}
