package com.dewijones92.totum.kids

public enum class Language(public val code: String, public val ownName: String, public val englishName: String) {
    MANDARIN("zh", "中文", "Mandarin"),
    WELSH("cy", "Cymraeg", "Welsh"),
    ENGLISH("en", "English", "English"),
}

public enum class WordSet { ANIMALS, VEHICLES, DINOSAURS, NUMBERS, COLOURS, FOOD, FAMILY, BODY }

@JvmInline
public value class WordId(public val value: String)

public data class Word(
    val id: WordId,
    val set: WordSet,
    val pictures: List<String>,
    val written: Map<Language, String>,
    val pinyin: String,
    val looksLike: String,
)

public data class Clip(val word: WordId, val language: Language) {
    val key: String get() = "${language.code}/${word.value}"
    val asset: String get() = "$FOLDER/$key.ogg"

    public companion object {
        public const val FOLDER: String = "kids/voices"
    }
}
