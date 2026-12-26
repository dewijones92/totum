package com.dewijones92.totum.kids

import kotlin.math.ln
import kotlin.random.Random

public class Rounds(
    private val settings: KidsSettings,
    private val random: Random = Random.Default,
    private val recorded: Set<Clip> = emptySet(),
) {
    private val played = mutableMapOf<Game, Int>()
    private var last: Language? = null

    public val games: List<Game>
        get() = Game.entries.filter { game -> game in settings.games && languages(game).isNotEmpty() }

    public fun languages(game: Game): List<Language> =
        Language.entries.filter { it in settings.languages && possible(game, it) }

    public fun next(game: Game): Round? {
        val language = nextLanguage(languages(game)) ?: return null
        last = language
        val before = played.getOrDefault(game, 0)
        played[game] = before + 1
        return when (game) {
            Game.LISTEN -> ListenRound(language, pictures(language).take(LISTEN_PICTURES))
            Game.FIND -> find(language)
            Game.COUNT -> count(language, before)
            Game.PAIRS -> pairs(language, before)
        }
    }

    public fun friends(round: Round): List<Friend> = when (round) {
        is ListenRound -> round.heard.map(round.pictures::get)
        is FindRound -> round.questions.take(round.found).map(Question::target)
        is PairsRound -> round.matched.map { id -> round.cards.first { it.word.id == id } }
        is CountRound -> words(round.language).filter { round.thing in it.pictures }.map { Picture(it, round.thing) }
    }.map { Friend(it.drawn, Clip(it.word.id, round.language)) }

    private fun nextLanguage(possible: List<Language>): Language? {
        val before = last ?: return possible.randomOrNull(random)
        return possible.firstOrNull { it > before } ?: possible.firstOrNull()
    }

    private fun possible(game: Game, language: Language): Boolean = when (game) {
        Game.LISTEN, Game.FIND, Game.PAIRS -> looks(language) >= FEWEST_PICTURES
        Game.COUNT -> countable(language).size >= FEWEST_COUNTED
    }

    private fun words(language: Language) = settings.words(language, recorded)

    private fun looks(language: Language) = pictured(language).distinctBy(Word::looksLike).size

    private fun pictured(language: Language) = words(language).filter { it.set != WordSet.NUMBERS }

    private fun countable(language: Language): List<Word> {
        val said = words(language).toSet()
        return Words.numbers.takeWhile { it in said }
    }

    private fun pictures(language: Language): List<Picture> = pictured(language)
        .map { word -> word to -ln(1 - random.nextDouble()) / if (word.set in FAVOURITES) FAVOURITE_WEIGHT else 1.0 }
        .sortedBy { (_, turn) -> turn }
        .map { (word, _) -> word }
        .distinctBy(Word::looksLike)
        .map { Picture(it, it.pictures.random(random)) }

    private fun find(language: Language): FindRound {
        val pictures = pictures(language)
        val questions = pictures.take(FIND_QUESTIONS).map { target ->
            Question(
                target = target,
                others = (pictures - target).shuffled(random).take(FindRound.MOST - 1),
                place = random.nextInt(PLACES),
            )
        }
        return FindRound(language, questions)
    }

    private fun count(language: Language, before: Int): CountRound {
        val numbers = countable(language)
        val most = minOf(numbers.size, if (before < SMALL_COUNTS) SMALL_COUNT else numbers.size)
        return CountRound(language, COUNTED.random(random), numbers.take(random.nextInt(FEWEST_COUNTED, most + 1)))
    }

    private fun pairs(language: Language, before: Int): PairsRound {
        val pictures = pictures(language).take(minOf(FEWEST_PAIRS + before / ROUNDS_BEFORE_MORE_PAIRS, MOST_PAIRS))
        return PairsRound(language, (pictures + pictures).shuffled(random))
    }

    public companion object {
        public val FAVOURITES: Set<WordSet> = setOf(WordSet.ANIMALS, WordSet.VEHICLES, WordSet.DINOSAURS)
        public val COUNTED: List<String> = listOf("🦕", "🦆", "🚃")
        private const val FAVOURITE_WEIGHT = 3.0
        private const val LISTEN_PICTURES = 6
        private const val FIND_QUESTIONS = 5
        private const val FEWEST_PICTURES = 2
        private const val FEWEST_COUNTED = 3
        private const val SMALL_COUNT = 5
        private const val SMALL_COUNTS = 3
        private const val FEWEST_PAIRS = 2
        private const val MOST_PAIRS = 4
        private const val ROUNDS_BEFORE_MORE_PAIRS = 2
        private const val PLACES = 12
    }
}
