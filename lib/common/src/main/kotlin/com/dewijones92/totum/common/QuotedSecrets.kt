package com.dewijones92.totum.common

/**
 * Takes out a value in quotes under a name of a secret, also in JSON and in JSON written inside a string.
 *
 * The rule finds the name, and the value is read here, from its first quote to its last. Android's regex engine keeps a
 * note for each piece of a long value; when they fill its memory it says "no match", and nothing tells that from a
 * value that is not there.
 */
internal class QuotedSecrets(names: String, private val instead: String) {

    private val nameOfOne = Regex("""(?i)\b[\w-]*(?:$names)[\w-]*(?:\\{0,64}["'])?[\s]*[:=][\s]*""")

    fun takenOutOf(text: String): String {
        var found = nameOfOne.find(text) ?: return text
        val out = StringBuilder(text.length)
        var copied = 0
        while (true) {
            val value = found.range.last + 1
            val quote = quoteAt(text, value)
            val start = value + quote.length
            val end = if (quote.isEmpty() || text.startsWith(instead, start)) start else endOf(text, start, quote)
            if (end > start) {
                out.append(text, copied, start).append(instead)
                copied = end
            }
            found = nameOfOne.find(text, end) ?: break
        }
        return out.append(text, copied, text.length).toString()
    }

    /** A quote and the backslashes before it, or nothing when the value is in no quotes. */
    private fun quoteAt(text: String, start: Int): String {
        var at = start
        while (at < text.length && text[at] == '\\') at++
        return if (at < text.length && text[at] in QUOTES) text.substring(start, at + 1) else ""
    }

    /** Where the same quote comes again, or the line ends. A character after a backslash belongs to the value. */
    private fun endOf(text: String, start: Int, quote: String): Int {
        var at = start
        while (at < text.length && text[at] !in LINE_ENDS && !text.startsWith(quote, at)) {
            val escapes = text[at] == '\\'
            if (escapes && (at + 1 == text.length || text[at + 1] in LINE_ENDS)) return at
            at += if (escapes) 2 else 1
        }
        return at
    }

    private companion object {
        const val QUOTES = "\"'"
        const val LINE_ENDS = "\r\n"
    }
}
