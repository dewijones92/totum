package com.dewijones92.totum.data.labels

/** Show notes come as HTML in most feeds. No more of them is read than any real ones have. */
internal fun plainWords(notes: String): String = notes.take(LONGEST_NOTES)
    .replace(NEW_LINE, "\n")
    .replace(TAG, "")
    .replace(ENTITY) { found -> character(found.groupValues[1].lowercase()) ?: found.value }
    .replace(NO_BREAK_SPACE, ' ')
    .trim()

private fun character(name: String): String? {
    val code = when {
        name.startsWith("#x") -> name.drop(2).toIntOrNull(HEX)
        name.startsWith("#") -> name.drop(1).toIntOrNull()
        else -> return NAMED[name]
    }
    return code?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }
}

private const val LONGEST_NOTES = 20_000
private const val HEX = 16
private const val NO_BREAK_SPACE = '\u00A0'
private val NEW_LINE =
    Regex("""</?(?:br|p|div|li|ul|ol|blockquote|h[1-6])(?![a-z0-9])[^<>]*>""", RegexOption.IGNORE_CASE)
private val TAG = Regex("""</?[a-z!][^<>]*>""", RegexOption.IGNORE_CASE)
private val ENTITY = Regex("""&(#x[0-9a-f]{1,6}|#[0-9]{1,7}|[a-z]{2,6});""", RegexOption.IGNORE_CASE)
private val NAMED = mapOf(
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "nbsp" to " ",
    "rsquo" to "’",
    "lsquo" to "‘",
    "rdquo" to "”",
    "ldquo" to "“",
    "ndash" to "–",
    "mdash" to "—",
    "hellip" to "…",
)
