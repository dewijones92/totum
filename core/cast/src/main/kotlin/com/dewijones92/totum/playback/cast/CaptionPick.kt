package com.dewijones92.totum.playback.cast

import java.util.Locale

public object CaptionPick {

    /** The code of captions that do not say their language. */
    public const val NOT_SAID: String = "und"

    public fun indexOf(offered: List<String>, wanted: List<String>): Int? =
        wanted.firstNotNullOfOrNull { language -> offered.indexOf(language).takeIf { it >= 0 } }
            ?: wanted.firstNotNullOfOrNull { language ->
                offered.indexOfFirst { it.substringBefore('-') == language.substringBefore('-') }.takeIf { it >= 0 }
            }

    /** Which of the [offered] codes is shown to somebody who asked for [wanted]: that one, or else its cousin. */
    public fun shown(offered: List<String>, wanted: String): Int? =
        offered.indexOf(wanted).takeIf { it >= 0 } ?: indexOf(offered.map(::normal), listOf(normal(wanted)))

    public fun normal(code: String): String {
        val locale = Locale.forLanguageTag(code.trim().replace('_', '-'))
        val language = locale.language.lowercase()
        if (language.isEmpty()) return ""
        val short = twoLetter[language] ?: olderCodes[language] ?: language
        val region = locale.country.lowercase()
        return if (region.isEmpty()) short else "$short-$region"
    }

    private val twoLetter: Map<String, String> by lazy {
        Locale.getISOLanguages().associateBy { runCatching { Locale(it).isO3Language }.getOrDefault(it) }
    }

    /** The other three letters of ISO 639-2, which is how most films name these languages. */
    private const val OLDER_CODES =
        "alb=sq arm=hy baq=eu bur=my chi=zh cze=cs dut=nl fre=fr geo=ka ger=de " +
            "gre=el ice=is mac=mk mao=mi may=ms per=fa rum=ro slo=sk tib=bo wel=cy"

    private val olderCodes: Map<String, String> =
        OLDER_CODES.split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
}
