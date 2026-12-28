package com.dewijones92.totum.kids

import kotlin.random.Random

public class Rounds(
    public val settings: KidsSettings,
    private val random: Random = Random.Default,
    recorded: Set<Clip> = emptySet(),
    private val progress: () -> Progress = ::Progress,
) {
    private val known = Language.entries.associateWith { settings.words(it, recorded).toSet() }
    private val turns = Turns(progress)
    private val bags = Language.entries.associateWith(::bag)
    private var last: Language? = null
    public var mostPairs: Int = ALL_PAIRS

    public val games: List<Game> = Game.entries.filter { it in settings.games && languages(it).isNotEmpty() }

    public val languages: List<Language> = Language.entries.filter { on -> games.any { on in languages(it) } }

    public fun languages(game: Game): List<Language> =
        Language.entries.filter { it in settings.languages && game.rules.possible(bags.getValue(it)) }

    public fun pennants(game: Game): Int = progress().pennants(game)

    public fun rewards(): Set<Reward> = progress().rewards

    public fun greeting(language: Language): Clip? =
        Words.greeting.takeIf { it in known.getValue(language) }?.clip(language)

    public fun goodNight(language: Language?): Clip? {
        val said = listOfNotNull(language, last) + languages
        return said.firstOrNull { Words.goodNight in known.getValue(it) }?.let(Words.goodNight::clip)
    }

    public fun next(game: Game, chosen: Language? = null): Round? {
        val possible = languages(game)
        val language = chosen?.takeIf { it in possible } ?: nextLanguage(possible) ?: return null
        last = language
        return game.rules.deal(bags.getValue(language), stepThatFits(game, language))
    }

    private fun stepThatFits(game: Game, language: Language): Step {
        val step = progress().step(game, language)
        if (game != Game.PAIRS || Ladder.pairs(step) <= mostPairs) return step
        return Step.entries.lastOrNull { it <= step && Ladder.pairs(it) <= mostPairs } ?: Step.FIRST
    }

    public fun others(round: Round): List<Language> {
        val possible = languages.filter { it != round.language && known.getValue(it).containsAll(round.words) }
        return possible.filter { it > round.language } + possible.filter { it < round.language }
    }

    public fun turned(round: Round, to: Language? = others(round).firstOrNull()): Round? {
        if (to == null || to !in others(round)) return null
        last = to
        return round.inLanguage(to)
    }

    private fun nextLanguage(possible: List<Language>): Language? {
        val before = last ?: return possible.randomOrNull(random)
        return possible.firstOrNull { it > before } ?: possible.firstOrNull()
    }

    private fun bag(language: Language): Bag {
        val own = known.getValue(language)
        val others = settings.languages.map { known.getValue(it) }
        val shared = own.filter { word -> word.set == WordSet.NUMBERS || others.all { word in it } }.toSet()
        return Bag(language, shared, random, turns).takeIf { it.looks >= PLENTY } ?: Bag(language, own, random, turns)
    }

    public companion object {
        public const val ALL_PAIRS: Int = 6
        private const val PLENTY = 8
    }
}
