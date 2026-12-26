package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

public data class Skill(val game: Game, val language: Language?) {
    val key: String get() = listOfNotNull(game.name.lowercase(), language?.code).joinToString("/")

    public companion object {
        public fun of(game: Game, language: Language): Skill = Skill(game, language.takeIf { game != Game.PAIRS })

        public fun all(game: Game): List<Skill> = Language.entries.map { of(game, it) }.distinct()
    }
}

@Serializable
public data class Level(
    val step: Step = Step.FIRST,
    val pennants: Step = Step.FIRST,
    val held: Boolean = false,
    val easy: Int = 0,
    val rounds: Int = 0,
    val day: Long? = null,
) {
    internal fun at(next: Step): Level = copy(step = next, pennants = maxOf(pennants, next), easy = 0)
}

@Serializable
public data class WordSoFar(val heard: Boolean = false, val firstTries: List<Boolean> = emptyList()) {
    public val again: Boolean get() = firstTries.size >= LOOKS_BACK && firstTries.takeLast(LOOKS_BACK).none { it }

    internal fun answered(firstTry: Boolean) = copy(heard = true, firstTries = (firstTries + firstTry).takeLast(KEPT))

    public companion object {
        public const val KEPT: Int = 5
        private const val LOOKS_BACK = 2
    }
}

public sealed interface StartAgain {
    public data class OfGame(val game: Game) : StartAgain
    public data class OfLanguage(val language: Language) : StartAgain
    public data object OfTheJourney : StartAgain
    public data object OfEverything : StartAgain
}

@Serializable
public data class Progress(
    val levels: Map<String, Level> = emptyMap(),
    val words: Map<String, WordSoFar> = emptyMap(),
    val practised: Set<String> = emptySet(),
) {
    public fun level(skill: Skill): Level = levels[skill.key] ?: Level()

    public fun step(game: Game, language: Language): Step = level(Skill.of(game, language)).step

    public fun pennants(game: Game): Int = Skill.all(game).sumOf { level(it).pennants.ordinal }

    public fun word(clip: Clip): WordSoFar = words[clip.key] ?: WordSoFar()

    public fun met(language: Language): Int = words.count { (key, word) -> key.isIn(language) && word.heard }

    public fun set(skill: Skill, step: Step): Progress = with(skill, level(skill).at(step))

    public fun hold(skill: Skill, held: Boolean): Progress = with(skill, level(skill).copy(held = held))

    public fun practises(clip: Clip): Boolean = clip.key in practised

    public fun canPractiseMore(language: Language): Boolean =
        practised.count { it.isIn(language) } < MOST_PRACTISED

    public fun practising(clip: Clip, on: Boolean): Progress = when {
        !on -> copy(practised = practised - clip.key)
        practises(clip) || !canPractiseMore(clip.language) -> this
        else -> copy(practised = practised + clip.key)
    }

    public fun without(what: StartAgain): Progress = when (what) {
        is StartAgain.OfGame -> copy(levels = levels - Skill.all(what.game).map(Skill::key).toSet())
        is StartAgain.OfLanguage -> copy(
            levels = levels.filterKeys { !it.endsWith("/${what.language.code}") },
            words = words.filterKeys { !it.isIn(what.language) },
        )
        StartAgain.OfTheJourney -> this
        StartAgain.OfEverything -> Progress(practised = practised)
    }

    public fun practisingNothing(): Progress = copy(practised = emptySet())

    public fun played(round: Round, effort: Effort, day: Long): Progress {
        val news = effort.heard.count { !word(it).heard }
        return learnt(effort).ended(round, effort, news, day)
    }

    internal fun learnt(effort: Effort): Progress {
        val heard = effort.heard.fold(words) { all, clip -> all + (clip.key to word(clip).copy(heard = true)) }
        return copy(
            words = effort.answers.fold(heard) { all, answer ->
                all + (answer.clip.key to (all[answer.clip.key] ?: WordSoFar()).answered(answer.firstTry))
            },
        )
    }

    private fun ended(round: Round, effort: Effort, news: Int, day: Long): Progress {
        if (!round.finished || (effort.languages + round.language).size > 1) return this
        val skill = Skill.of(round.game, round.language)
        val before = level(skill)
        val played = before.copy(rounds = before.rounds + 1, day = day)
        return with(skill, if (before.held) played else moved(played, round, effort, news))
    }

    private fun moved(level: Level, round: Round, effort: Effort, news: Int): Level {
        val rung = Ladder.rung(round.game, level.step) ?: return opened(level, level.easy + news)
        val easy = if (rung.isEasy(effort) && round.isFullFor(rung)) level.easy + 1 else 0
        val flawless = rung.quick && level.rounds <= Ladder.QUICK_ROUNDS && effort.secondTries == 0 && easy > 0
        return when {
            rung.isHard(effort, round.wagons) -> level.at(level.step.down())
            flawless || easy >= rung.easyInARow -> level.at(level.step.up())
            else -> level.copy(easy = easy)
        }
    }

    private fun opened(level: Level, heard: Int): Level {
        val needed = Ladder.heardFirst(level.step)
        return if (needed != null && heard >= needed) level.at(level.step.up()) else level.copy(easy = heard)
    }

    private fun with(skill: Skill, level: Level) = copy(levels = levels + (skill.key to level))

    private fun String.isIn(language: Language) = startsWith("${language.code}/")

    public companion object {
        public const val MOST_PRACTISED: Int = 8
    }
}

private fun Round.isFullFor(rung: Rung): Boolean = when (this) {
    is ListenRound -> true
    is FindRound -> questions.all { it.choices(offered).size >= rung.sizes.first }
    is CountRound, is PairsRound -> wagons >= rung.sizes.first
}

@Serializable
public data class HowItGoes(val drivers: Map<String, Progress> = emptyMap()) {
    public fun of(driver: String = THE_DRIVER): Progress = drivers[driver] ?: Progress()

    public fun with(progress: Progress, driver: String = THE_DRIVER): HowItGoes =
        copy(drivers = drivers + (driver to progress))

    public companion object {
        public const val THE_DRIVER: String = "first"
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        public fun encode(all: HowItGoes): String = json.encodeToString(serializer(), all)

        public fun decode(text: String): HowItGoes = json.decodeFromString(serializer(), text)
    }
}
