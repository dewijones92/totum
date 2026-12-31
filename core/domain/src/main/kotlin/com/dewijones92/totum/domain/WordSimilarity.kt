package com.dewijones92.totum.domain

import kotlin.math.abs

internal object WordSimilarity {

    fun close(token: String, word: String): Boolean =
        !word.any(Char::isDigit) && (isAbbreviation(token, word) || withinTypos(token, word))

    private fun isAbbreviation(token: String, word: String): Boolean {
        if (token.length < MIN_ABBREVIATION || token.length >= word.length || token[0] != word[0]) return false
        if (token.any { it in VOWELS }) return false
        var at = 0
        for (c in word) if (at < token.length && c == token[at]) at++
        return at == token.length
    }

    private fun withinTypos(token: String, word: String): Boolean {
        val allowed = when {
            token.length >= LONG_TOKEN -> 2
            token.length >= MIN_TYPO_TOKEN -> 1
            else -> return false
        }
        if (token[0] != word[0] || word.length < token.length - allowed) return false
        val shortest = maxOf(1, token.length - allowed)
        val longest = minOf(word.length, token.length + allowed)
        val lengths = (shortest..longest).filter { token.length >= MIN_PREFIX_TYPO || it != token.length }
        return (abs(word.length - token.length) <= allowed && distance(token, word) <= allowed) ||
            lengths.any { length -> distance(token, word.substring(0, length)) <= allowed }
    }

    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var beforePrevious = IntArray(b.length + 1)
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
                if (i > 1 && j > 1 && isTransposition(a, b, i, j)) {
                    current[j] = minOf(current[j], beforePrevious[j - 2] + 1)
                }
            }
            val spare = beforePrevious
            beforePrevious = previous
            previous = current
            current = spare
        }
        return previous[b.length]
    }

    private fun isTransposition(a: String, b: String, i: Int, j: Int): Boolean =
        a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]

    private const val MIN_ABBREVIATION = 4
    private const val VOWELS = "aeiouy"
    private const val MIN_TYPO_TOKEN = 5
    private const val MIN_PREFIX_TYPO = 6
    private const val LONG_TOKEN = 8
}
