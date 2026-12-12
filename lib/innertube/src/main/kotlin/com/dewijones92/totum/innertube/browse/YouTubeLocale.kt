package com.dewijones92.totum.innertube.browse

import java.util.Locale

public data class YouTubeLocale(public val hl: String, public val gl: String?) {

    public fun fields(): String = buildString {
        append("\"hl\":\"").append(hl).append('"')
        if (gl != null) append(",\"gl\":\"").append(gl).append('"')
    }

    public fun describe(): String = "hl=$hl gl=${gl ?: "none"}"

    public companion object {
        private const val ENGLISH = "en"
        private val COUNTRY = Regex("[A-Z]{2}")

        public fun of(locale: Locale): YouTubeLocale {
            val country = locale.country.uppercase(Locale.ROOT).takeIf { COUNTRY.matches(it) }
            val english = locale.language.equals(ENGLISH, ignoreCase = true)
            val hl = if (english && country != null) "$ENGLISH-$country" else ENGLISH
            return YouTubeLocale(hl, country)
        }
    }
}
