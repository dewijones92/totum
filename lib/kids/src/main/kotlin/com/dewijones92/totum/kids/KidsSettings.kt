package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

public enum class Game { LISTEN, FIND, COUNT, PAIRS }

@Serializable
public data class KidsSettings(
    val languages: Set<Language> = Language.entries.toSet(),
    val games: Set<Game> = Game.entries.toSet(),
    val leftOut: Set<String> = emptySet(),
) {
    public fun leavesOut(clip: Clip): Boolean = clip.key in leftOut

    public fun leavingOut(clip: Clip, out: Boolean): KidsSettings =
        copy(leftOut = if (out) leftOut + clip.key else leftOut - clip.key)

    public fun with(language: Language, on: Boolean): KidsSettings =
        copy(languages = if (on) languages + language else languages - language)

    public fun with(game: Game, on: Boolean): KidsSettings = copy(games = if (on) games + game else games - game)

    public fun words(language: Language, recorded: Set<Clip> = emptySet()): List<Word> = Words.all.filter { word ->
        val clip = Clip(word.id, language)
        clip in recorded || clip in Clips.all && !leavesOut(clip)
    }

    public companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        public fun encode(settings: KidsSettings): String = json.encodeToString(serializer(), settings)

        public fun decode(text: String): KidsSettings = json.decodeFromString(serializer(), text)
    }
}
