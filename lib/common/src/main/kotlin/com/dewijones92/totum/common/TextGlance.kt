package com.dewijones92.totum.common

internal class Needs(
    marks: String = "",
    colonOrEquals: Boolean = false,
    queryOrFragment: Boolean = false,
    val words: List<String> = emptyList(),
    val also: (String) -> Boolean = { true },
) {
    val traits: Int = marks.fold(0) { found, mark -> found or traitsOf(mark) } or
        (if (colonOrEquals) COLON_OR_EQUALS else 0) or (if (queryOrFragment) QUERY_OR_FRAGMENT else 0)
}

internal class TextGlance(private val text: String) {
    private val traits: Int = text.fold(0) { found, char -> found or traitsOf(char) }
    private var lowered: String? = null

    fun mayHold(needs: Needs): Boolean =
        traits and needs.traits == needs.traits && holdsAWord(needs.words) && needs.also(text)

    private fun holdsAWord(words: List<String>): Boolean {
        if (words.isEmpty() || traits and FOREIGN_LETTER != 0) return true
        val lower = lowered ?: text.lowercase().also { lowered = it }
        return words.any { it in lower }
    }
}

private const val COLON = 1
private const val EQUALS = 1 shl 1
private const val AT = 1 shl 2
private const val DOT = 1 shl 3
private const val SLASH = 1 shl 4
private const val COLON_OR_EQUALS = 1 shl 5
private const val QUERY_OR_FRAGMENT = 1 shl 6
private const val FOREIGN_LETTER = 1 shl 7
private const val ASCII_END = 128

private fun traitsOf(char: Char): Int = when (char) {
    ':' -> COLON or COLON_OR_EQUALS
    '=' -> EQUALS or COLON_OR_EQUALS
    '@' -> AT
    '.' -> DOT
    '/' -> SLASH
    '?', '#' -> QUERY_OR_FRAGMENT
    else -> if (char.code >= ASCII_END && char.isLetter()) FOREIGN_LETTER else 0
}

internal fun isAsciiLetter(char: Char): Boolean = char in 'a'..'z' || char in 'A'..'Z'

internal fun isAsciiLetterOrDigit(char: Char): Boolean = isAsciiLetter(char) || char in '0'..'9'

internal fun isHexDigit(char: Char): Boolean = char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'

internal fun hasRun(text: String, length: Int, belongs: (Char) -> Boolean): Boolean {
    if (text.length < length) return false
    var run = 0
    for (char in text) {
        run = if (belongs(char)) run + 1 else 0
        if (run == length) return true
    }
    return false
}

/** Where the characters that belong stop, from [start] on. */
internal fun runEnd(text: String, start: Int, belongs: (Char) -> Boolean): Int {
    var end = start
    while (end < text.length && belongs(text[end])) end++
    return end
}

internal fun dotsBetweenDigits(text: String): Int = text.indices.count { i ->
    text[i] == '.' && i > 0 && i < text.lastIndex && mayBeADigit(text[i - 1]) && mayBeADigit(text[i + 1])
}

private fun mayBeADigit(char: Char): Boolean = char in '0'..'9' || char.code >= ASCII_END
