package com.dewijones92.totum.kids

import kotlinx.serialization.Serializable

public enum class Language(public val code: String, public val ownName: String, public val englishName: String) {
    MANDARIN("zh", "中文", "Mandarin"),
    WELSH("cy", "Cymraeg", "Welsh"),
    ENGLISH("en", "English", "English"),
}

public enum class WordSet {
    ANIMALS,
    VEHICLES,
    DINOSAURS,
    NUMBERS,
    COLOURS,
    FOOD,
    FAMILY,
    BODY,
    GREETING,
    JOURNEY,
    EVENING,
}

@Serializable
@JvmInline
public value class WordId(public val value: String)

public data class Word(
    val id: WordId,
    val set: WordSet,
    val pictures: List<String>,
    val written: Map<Language, String>,
    val pinyin: String,
    val looksLike: String,
    val says: Map<Language, WordId> = emptyMap(),
) {
    public fun clip(language: Language): Clip = Clip(says[language] ?: id, language)

    public fun writtenIn(language: Language): String = Words.written(clip(language))
}

public data class Instead(
    val pair: String,
    val of: WordId,
    val clip: Clip,
    val written: String,
    val pinyin: String,
)

public data class Clip(val word: WordId, val language: Language) {
    val key: String get() = "${language.code}/${word.value}"
    val asset: String get() = "$FOLDER/$key.ogg"

    public companion object {
        public const val FOLDER: String = "kids/voices"
    }
}
