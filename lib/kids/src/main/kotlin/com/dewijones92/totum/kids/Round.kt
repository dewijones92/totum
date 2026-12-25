package com.dewijones92.totum.kids

public data class Picture(val word: Word, val drawn: String)

public data class Turn(val round: Round, val say: List<Clip>)

public sealed interface Round {
    public val game: Game
    public val language: Language
    public val wagons: Int
    public val aboard: List<String>
    public val prompt: Clip?
    public val finished: Boolean get() = aboard.size == wagons

    public fun tap(spot: Int): Turn
}

public data class ListenRound(
    override val language: Language,
    val pictures: List<Picture>,
    val heard: List<Int> = emptyList(),
) : Round {
    override val game: Game get() = Game.LISTEN
    override val wagons: Int get() = pictures.size
    override val aboard: List<String> get() = heard.map { pictures[it].drawn }
    override val prompt: Clip? get() = null

    override fun tap(spot: Int): Turn {
        val picture = pictures.getOrNull(spot) ?: return Turn(this, emptyList())
        val next = if (spot in heard) this else copy(heard = heard + spot)
        return Turn(next, listOf(Clip(picture.word.id, language)))
    }
}

public data class Question(val target: Picture, val others: List<Picture>, val place: Int) {
    public fun choices(count: Int): List<Picture> {
        val shown = others.take(count - 1)
        val at = place % (shown.size + 1)
        return shown.take(at) + target + shown.drop(at)
    }
}

public data class FindRound(
    override val language: Language,
    val questions: List<Question>,
    val found: Int = 0,
    val offered: Int = FEWEST,
    val missed: Boolean = false,
) : Round {
    override val game: Game get() = Game.FIND
    override val wagons: Int get() = questions.size
    override val aboard: List<String> get() = questions.take(found).map { it.target.drawn }
    override val prompt: Clip? get() = questions.getOrNull(found)?.let { clip(it.target) }
    public val choices: List<Picture> get() = questions.getOrNull(found)?.choices(offered).orEmpty()

    override fun tap(spot: Int): Turn {
        val target = questions.getOrNull(found)?.target
        val tapped = choices.getOrNull(spot)
        return when {
            target == null || tapped == null -> Turn(this, emptyList())
            tapped == target -> rightAfter(target)
            else -> Turn(copy(missed = true), listOf(clip(tapped), clip(target)))
        }
    }

    private fun rightAfter(target: Picture): Turn {
        val next = copy(
            found = found + 1,
            offered = (if (missed) offered - 1 else offered + 1).coerceIn(FEWEST, MOST),
            missed = false,
        )
        return Turn(next, listOfNotNull(clip(target), next.prompt))
    }

    private fun clip(picture: Picture) = Clip(picture.word.id, language)

    public companion object {
        public const val FEWEST: Int = 2
        public const val MOST: Int = 4
    }
}

public data class CountRound(
    override val language: Language,
    val thing: String,
    val numbers: List<Word>,
    val counted: List<Int> = emptyList(),
) : Round {
    override val game: Game get() = Game.COUNT
    override val wagons: Int get() = numbers.size
    override val aboard: List<String> get() = counted.map { thing }
    override val prompt: Clip? get() = counted.size.takeIf { it > 0 }?.let(::number)

    override fun tap(spot: Int): Turn {
        if (spot !in numbers.indices || spot in counted) return Turn(this, listOfNotNull(prompt))
        val next = copy(counted = counted + spot)
        val said = next.number(next.counted.size)
        return Turn(next, if (next.finished) listOf(said, said) else listOf(said))
    }

    private fun number(count: Int) = Clip(numbers[count - 1].id, language)
}

public data class PairsRound(
    override val language: Language,
    val cards: List<Picture>,
    val matched: List<WordId> = emptyList(),
    val turned: List<Int> = emptyList(),
) : Round {
    override val game: Game get() = Game.PAIRS
    override val wagons: Int get() = cards.size / 2
    override val aboard: List<String> get() = matched.map { id -> cards.first { it.word.id == id }.drawn }
    override val prompt: Clip? get() = null

    public fun faceUp(spot: Int): Boolean = spot in turned || cards[spot].word.id in matched

    override fun tap(spot: Int): Turn {
        val card = cards.getOrNull(spot) ?: return Turn(this, emptyList())
        val said = listOf(Clip(card.word.id, language))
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
