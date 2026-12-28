package com.dewijones92.totum.kids

internal object FindRules : GameRules {
    override fun possible(bag: Bag): Boolean = bag.looks >= FEWEST_PICTURES

    override fun deal(bag: Bag, step: Step): Round {
        val rung = checkNotNull(Ladder.rung(Game.FIND, step))
        val pictures = bag.pictures()
        val pool = if (rung.alike) {
            val rich = pictures.groupBy { it.word.set }.filterValues { it.size >= rung.sizes.first }.keys
            pictures.filter { it.word.set in rich }.ifEmpty { pictures }
        } else {
            pictures
        }
        val questions = pool.take(FIND_QUESTIONS).map { target ->
            Question(
                target = target,
                others = (pictures - target).shuffled(bag.random)
                    .sortedBy { rung.alike && it.word.set != target.word.set }
                    .take(FindRound.MOST - 1),
                place = bag.random.nextInt(PLACES),
            )
        }
        return FindRound(bag.language, questions, offered = rung.sizes.first)
    }

    private const val FIND_QUESTIONS = 5
    private const val PLACES = 60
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
    val misses: Int = if (missed) 1 else 0,
) : Round {
    override val game: Game get() = Game.FIND
    override val wagons: Int get() = questions.size
    override val friends: List<Friend> get() = questions.take(found).map { it.target.friend(language) }
    override val question: Clip? get() = questions.getOrNull(found)?.let { clip(it.target) }
    override val page: Int get() = found
    public val choices: List<Picture> get() = questions.getOrNull(found)?.choices(offered).orEmpty()
    public val hintReady: Boolean get() = misses >= HINT_AFTER_MISSES
    public val targetSpot: Int get() = questions.getOrNull(found)?.let { choices.indexOf(it.target) } ?: -1

    override val words: Set<Word> get() = questions.flatMap { it.others + it.target }.map(Picture::word).toSet()

    override fun inLanguage(other: Language): Round = copy(language = other)

    override fun tap(spot: Int): Turn {
        val target = questions.getOrNull(found)?.target
        val tapped = choices.getOrNull(spot)
        return when {
            target == null || tapped == null -> Turn(this, emptyList())
            tapped == target -> rightAfter(target)
            else -> Turn(
                copy(missed = true, misses = misses + 1),
                listOf(clip(tapped), clip(target)),
                Pick.SOMETHING_ELSE,
            )
        }
    }

    private fun rightAfter(target: Picture): Turn {
        val next = copy(
            found = found + 1,
            missed = false,
            misses = 0,
        )
        return Turn(next, listOfNotNull(clip(target), next.question), Pick.RIGHT)
    }

    private fun clip(picture: Picture) = picture.word.clip(language)

    public companion object {
        public const val FEWEST: Int = 2
        public const val MOST: Int = 6
        public const val HINT_AFTER_MISSES: Int = 2
    }
}
