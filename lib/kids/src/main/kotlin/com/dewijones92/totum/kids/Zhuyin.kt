package com.dewijones92.totum.kids

import java.text.Normalizer

public object Zhuyin {
    public fun of(pinyin: String): String = syllables(pinyin).joinToString(" ", transform = ::written)

    internal fun syllables(pinyin: String): List<Syllable> {
        val found = SYLLABLE.findAll(plain(pinyin)).map { it.groupValues }.map { (_, first, last) ->
            Syllable(first, last.filter(Char::isLetter), last.firstNotNullOfOrNull { TONES[it] }.orEmpty())
        }.toList()
        check(found.isNotEmpty() && found.sumOf(Syllable::length) == plain(pinyin).count(Char::isLetter)) { pinyin }
        return found
    }

    private fun plain(pinyin: String) = Normalizer.normalize(pinyin.lowercase(), Normalizer.Form.NFD)
        .replace("u\u0308", "v").filterNot(Char::isWhitespace)

    private fun written(syllable: Syllable): String {
        val (first, last) = asWritten(syllable.first, syllable.last)
        val sound = FIRSTS.getValue(first) + if (last == "i" && first in ALONE) "" else LASTS.getValue(last)
        return when (syllable.tone) {
            "" -> "˙$sound"
            FIRST_TONE -> sound
            else -> sound + syllable.tone
        }
    }

    private fun asWritten(first: String, last: String): Pair<String, String> = when {
        first == "y" -> "" to (Y[last] ?: "i$last")
        first == "w" -> "" to if (last == "u") "u" else "u$last"
        first in FLAT && last.startsWith("u") -> first to "v" + last.drop(1)
        else -> first to last
    }

    internal data class Syllable(val first: String, val last: String, val tone: String) {
        val length: Int get() = first.length + last.length
    }

    private const val FIRST_TONE = "ˉ"
    private val TONES = mapOf('\u0304' to FIRST_TONE, '\u0301' to "ˊ", '\u030c' to "ˇ", '\u0300' to "ˋ")
    private val FLAT = setOf("j", "q", "x")
    private val ALONE = setOf("zh", "ch", "sh", "r", "z", "c", "s")
    private val Y =
        mapOf("i" to "i", "in" to "in", "ing" to "ing", "u" to "v", "ue" to "ve", "uan" to "van", "un" to "vn")
    private val FIRSTS = mapOf(
        "" to "", "b" to "ㄅ", "p" to "ㄆ", "m" to "ㄇ", "f" to "ㄈ", "d" to "ㄉ", "t" to "ㄊ", "n" to "ㄋ", "l" to "ㄌ",
        "g" to "ㄍ", "k" to "ㄎ", "h" to "ㄏ", "j" to "ㄐ", "q" to "ㄑ", "x" to "ㄒ", "zh" to "ㄓ", "ch" to "ㄔ",
        "sh" to "ㄕ", "r" to "ㄖ", "z" to "ㄗ", "c" to "ㄘ", "s" to "ㄙ",
    )
    private val LASTS = mapOf(
        "a" to "ㄚ", "o" to "ㄛ", "e" to "ㄜ", "ai" to "ㄞ", "ei" to "ㄟ", "ao" to "ㄠ", "ou" to "ㄡ", "an" to "ㄢ",
        "en" to "ㄣ", "ang" to "ㄤ", "eng" to "ㄥ", "er" to "ㄦ", "ong" to "ㄨㄥ", "i" to "ㄧ", "ia" to "ㄧㄚ",
        "ie" to "ㄧㄝ", "iao" to "ㄧㄠ", "iu" to "ㄧㄡ", "iou" to "ㄧㄡ", "ian" to "ㄧㄢ", "in" to "ㄧㄣ",
        "iang" to "ㄧㄤ", "ing" to "ㄧㄥ", "iong" to "ㄩㄥ", "u" to "ㄨ", "ua" to "ㄨㄚ", "uo" to "ㄨㄛ",
        "uai" to "ㄨㄞ", "ui" to "ㄨㄟ", "uei" to "ㄨㄟ", "uan" to "ㄨㄢ", "un" to "ㄨㄣ", "uen" to "ㄨㄣ",
        "uang" to "ㄨㄤ", "ueng" to "ㄨㄥ", "v" to "ㄩ", "ve" to "ㄩㄝ", "van" to "ㄩㄢ", "vn" to "ㄩㄣ",
    )
    private val SYLLABLE: Regex = run {
        val firsts = FIRSTS.keys.filter(String::isNotEmpty) + listOf("y", "w")
        val lasts = (LASTS.keys + Y.keys).sortedByDescending(String::length)
            .map { last -> last.map { "$it[\u0300\u0301\u0304\u030c]?" }.joinToString("") }
        val next = "(?![aeiouv])"
        Regex("(${firsts.sortedByDescending(String::length).joinToString("|")})?(${lasts.joinToString("|")})$next")
    }
}
