package com.dewijones92.totum.playback.cast

import java.util.Locale

public object CaptionPick {

    public fun indexOf(offered: List<String>, wanted: List<String>): Int? =
        wanted.firstNotNullOfOrNull { language -> offered.indexOf(language).takeIf { it >= 0 } }
            ?: wanted.firstNotNullOfOrNull { shown(offered, it) }

    /** Which of the [offered] codes is shown to somebody who asked for [wanted], as the phone's own player picks it. */
    public fun shown(offered: List<String>, wanted: String): Int? {
        val near = offered.map { nearness(it, wanted) }
        return near.indices.maxByOrNull(near::get)?.takeIf { near[it] > OTHER_LANGUAGE }
    }

    private fun nearness(offered: String, wanted: String): Int {
        val (one, other) = whole(offered) to whole(wanted)
        val language = one.substringBefore('-')
        return when {
            offered == wanted -> THE_SAME
            language.isEmpty() || language != other.substringBefore('-') -> OTHER_LANGUAGE
            one == other -> WRITTEN_ANOTHER_WAY
            one.startsWith(other) || other.startsWith(one) -> ONE_GOES_FURTHER
            else -> COUSIN
        }
    }

    private fun whole(code: String): String {
        val plain = code.trim().replace('_', '-').lowercase()
        val language = plain.substringBefore('-')
        return short(language) + plain.removePrefix(language)
    }

    private fun short(language: String): String = twoLetter[language] ?: language

    public fun normal(code: String): String {
        val locale = Locale.forLanguageTag(code.trim().replace('_', '-'))
        val language = locale.language.lowercase()
        if (language.isEmpty()) return ""
        val main = short(language)
        val region = locale.country.lowercase()
        return if (region.isEmpty()) main else "$main-$region"
    }

    private val twoLetter: Map<String, String> by lazy {
        Locale.getISOLanguages().associateBy { runCatching { Locale(it).isO3Language }.getOrDefault(it) }
    }

    private const val OTHER_LANGUAGE = 0
    private const val COUSIN = 1
    private const val ONE_GOES_FURTHER = 2
    private const val WRITTEN_ANOTHER_WAY = 3
    private const val THE_SAME = 4
}
