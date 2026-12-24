package com.dewijones92.totum.common

/**
 * Takes out a value in quotes under a name of a secret, also in JSON and in JSON written inside a string.
 *
 * The end of the value is looked for here and not by a rule. Android's regex engine keeps a note for each piece a
 * repeated group takes; when a long value fills its memory it says "no match", and nothing tells that from a value
 * that is not there.
 */
internal class QuotedSecrets(names: String, private val instead: String) {

    private val opening = Regex(
        """(?i)\b[\w-]*(?:$names)[\w-]*(?:\\*["'])?\s*[:=]\s*(\\*["'])(?!${Regex.escape(instead)})""",
    )

    fun takenOutOf(text: String): String {
        var found = opening.find(text) ?: return text
        val out = StringBuilder(text.length)
        var copied = 0
        while (true) {
            val start = found.range.last + 1
            val end = endOf(text, start, quote = found.groupValues[1])
            if (end > start) {
                out.append(text, copied, start).append(instead)
                copied = end
            }
            found = opening.find(text, end) ?: break
        }
        return out.append(text, copied, text.length).toString()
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
        const val LINE_ENDS = "\r\n"
    }
}
