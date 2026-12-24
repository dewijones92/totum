package com.dewijones92.totum.common

/**
 * Takes out sign-in tokens in three parts (`eyJ….….…`) and email addresses. Each has several runs of any length, which
 * Android's regex engine cannot be trusted with (see [QuotedSecrets]), so they are read here, once from start to end.
 */
internal object LongShapes {

    private const val SHORTEST_PART = 5
    private const val SHORTEST_ENDING = 2

    private val TOKEN_START = Regex("""\beyJ""")

    fun signedTokensOut(text: String, instead: String): String = replaced(text, instead) { nextSignedToken(text, it) }

    fun emailsOut(text: String, instead: String): String = replaced(text, instead) { nextEmail(text, it) }

    private fun replaced(text: String, instead: String, next: (Int) -> IntRange?): String {
        var found = next(0) ?: return text
        val out = StringBuilder(text.length)
        var copied = 0
        while (true) {
            out.append(text, copied, found.first).append(instead)
            copied = found.last + 1
            found = next(copied) ?: break
        }
        return out.append(text, copied, text.length).toString()
    }

    /** What starts later in the same first part cannot be a token either, so the search goes on after that part. */
    private fun nextSignedToken(text: String, from: Int): IntRange? {
        var start = TOKEN_START.find(text, from)
        while (start != null) {
            val first = start.range.last + 1
            val firstEnd = runEnd(text, first, ::isTokenChar)
            val hasSecond = firstEnd - first >= SHORTEST_PART && text.getOrNull(firstEnd) == '.'
            val second = firstEnd + 1
            val secondEnd = if (hasSecond) runEnd(text, second, ::isTokenChar) else second
            if (secondEnd - second >= SHORTEST_PART && text.getOrNull(secondEnd) == '.') {
                return start.range.first until runEnd(text, secondEnd + 1, ::isTokenChar)
            }
            start = TOKEN_START.find(text, firstEnd)
        }
        return null
    }

    private fun nextEmail(text: String, from: Int): IntRange? {
        var at = text.indexOf('@', from)
        while (at >= 0) {
            var start = at
            while (start > from && isNameChar(text[start - 1])) start--
            val end = hostEnd(text, at + 1)
            if (start < at && end > at) return start until end
            at = text.indexOf('@', at + 1)
        }
        return null
    }

    /** Where the last ending of a host's name stops, such as the `com` of `mail.example.com`, or 0 without one. */
    private fun hostEnd(text: String, start: Int): Int {
        var end = 0
        var at = runEnd(text, start, ::isHostChar)
        while (at > start && text.getOrNull(at) == '.') {
            val part = at + 1
            val letters = runEnd(text, part, ::isAsciiLetter)
            if (letters - part >= SHORTEST_ENDING) end = letters
            val partEnd = runEnd(text, part, ::isHostChar)
            at = if (partEnd > part) partEnd else start
        }
        return end
    }

    private fun isTokenChar(char: Char): Boolean = isAsciiLetterOrDigit(char) || char == '-' || char == '_'

    private fun isNameChar(char: Char): Boolean = isAsciiLetterOrDigit(char) || char in "._%+-"

    private fun isHostChar(char: Char): Boolean = isAsciiLetterOrDigit(char) || char == '-'
}
