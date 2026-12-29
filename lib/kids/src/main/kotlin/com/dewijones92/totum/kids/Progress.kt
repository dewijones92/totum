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
    val stumbles: Int = 0,
) {
    internal fun at(next: Step): Level = copy(step = next, pennants = maxOf(pennants, next), easy = 0, stumbles = 0)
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
    val cleanRounds: Int = 0,
    val rewards: Set<Reward> = emptySet(),
    val known: Map<Act, Int> = emptyMap(),
    val sizes: Map<Movement, Size> = emptyMap(),
    val begun: Map<Stop, Begun> = emptyMap(),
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
        StartAgain.OfTheJourney -> copy(begun = emptyMap())
        StartAgain.OfEverything -> Progress(practised = practised)
    }

    public fun practisingNothing(language: Language): Progress =
        copy(practised = practised.filterNot { it.isIn(language) }.toSet())

    internal fun with(skill: Skill, level: Level) = copy(levels = levels + (skill.key to level))

    private fun String.isIn(language: Language) = startsWith("${language.code}/")

    public companion object {
        public const val MOST_PRACTISED: Int = 8
    }
}

public fun Progress.times(act: Act): Int = known[act] ?: 0

public fun Progress.did(act: Act): Progress =
    copy(known = known + (act to (times(act) + 1).coerceAtMost(Guide.KNOWN)))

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
