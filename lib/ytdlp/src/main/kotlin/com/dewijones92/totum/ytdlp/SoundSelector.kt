package com.dewijones92.totum.ytdlp

/**
 * The only two ways to ask yt-dlp for sound (ADR 345).
 *
 * `b` at the end of a selector means "the best film there is". For a sound-only fetch that was a silent 1 GB, so a
 * selector for sound ends in nothing at all, or in the smallest film.
 */
public object SoundSelector {

    /** The sound by itself, in [language] when there is one. When a site has none, yt-dlp fails and says so. */
    public fun byItself(language: String?): String =
        if (language == null) "ba" else "ba[language^=$language]/ba"

    /** The smallest film that has sound, for a site that keeps no sound by itself: every step has a low ceiling. */
    public fun inTheSmallestFilm(language: String?): String {
        val inLanguage = if (language == null) emptyList() else LOW.map { "b[height<=$it][language^=$language]" }
        return (inLanguage + LOW.map { "b[height<=$it]" } + "w").joinToString("/")
    }

    private val LOW = listOf(144, 240, 360, 480)
}
