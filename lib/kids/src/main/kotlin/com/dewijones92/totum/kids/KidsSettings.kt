package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

public enum class Reading {
    PINYIN,
    ZHUYIN,
    NONE,
    ;

    public fun of(clip: Clip): String? = when (this) {
        PINYIN -> Words.pinyin(clip)
        ZHUYIN -> Words.pinyin(clip)?.let(Zhuyin::of)
        NONE -> null
    }
}

@Serializable
public data class KidsSettings(
    val languages: Set<Language> = Language.entries.toSet(),
    val gamesOff: Set<Game> = emptySet(),
    val leftOut: Set<String> = emptySet(),
    val written: Boolean = true,
    val reading: Reading = Reading.PINYIN,
    val grandparents: Map<Language, String> = emptyMap(),
    val practised: Set<String> = emptySet(),
) {
    public val games: Set<Game> get() = Game.entries.toSet() - gamesOff

    public fun leavesOut(clip: Clip): Boolean = clip.key in leftOut

    public fun leavingOut(clip: Clip, out: Boolean): KidsSettings =
        copy(leftOut = if (out) leftOut + clip.key else leftOut - clip.key)

    public fun practises(clip: Clip): Boolean = clip.key in practised

    public fun canPractiseMore(language: Language): Boolean =
        practised.count { it.startsWith("${language.code}/") } < MOST_PRACTISED

    public fun practising(clip: Clip, on: Boolean): KidsSettings = when {
        !on -> copy(practised = practised - clip.key)
        practises(clip) || !canPractiseMore(clip.language) -> this
        else -> copy(practised = practised + clip.key)
    }

    public fun with(language: Language, on: Boolean): KidsSettings =
        copy(languages = if (on) languages + language else languages - language)

    public fun with(game: Game, on: Boolean): KidsSettings =
        copy(gamesOff = if (on) gamesOff - game else gamesOff + game)

    public fun with(language: Language, pair: String?): KidsSettings =
        copy(grandparents = if (pair == null) grandparents - language else grandparents + (language to pair))

    public val words: List<Word>
        get() {
            val chosen = Words.instead.filter { it.pair == grandparents[it.clip.language] }.groupBy(Instead::of)
            return Words.all.map { word ->
                chosen[word.id]?.let { said -> word.copy(says = said.associate { it.clip.language to it.clip.word }) }
                    ?: word
            }
        }

    public fun sounds(clip: Clip, recorded: Set<Clip> = emptySet()): Boolean =
        clip in recorded || clip in Clips.all && !leavesOut(clip)

    public fun words(language: Language, recorded: Set<Clip> = emptySet()): List<Word> =
        words.filter { sounds(it.clip(language), recorded) }

    public companion object {
        public const val MOST_PRACTISED: Int = 8
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        public fun encode(settings: KidsSettings): String = json.encodeToString(serializer(), settings)

        public fun decode(text: String): KidsSettings {
            val kept = json.parseToJsonElement(text).jsonObject
            val settings = json.decodeFromJsonElement(serializer(), kept)
            val on = kept["games"] ?: return settings
            return settings.copy(gamesOff = FIRST_GAMES - json.decodeFromJsonElement<Set<Game>>(on))
        }

        private val FIRST_GAMES = setOf(Game.LISTEN, Game.FIND, Game.COUNT, Game.PAIRS)
    }
}
