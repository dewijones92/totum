package com.dewijones92.totum.domain

internal object FuzzyEvaluator {

    fun evaluate(expr: QueryExpr, text: FuzzyText): Boolean = when (expr) {
        is QueryExpr.Term -> found(expr.token, text)
        is QueryExpr.Phrase -> phraseFound(expr.words, text)
        is QueryExpr.Size -> sizeMatches(expr.op, expr.bytes, text.sizeBytes)
        is QueryExpr.Not -> !evaluate(expr.inner, text)
        is QueryExpr.And -> expr.parts.all { evaluate(it, text) }
        is QueryExpr.Or -> expr.branches.any { evaluate(it, text) }
    }

    private fun found(token: String, text: FuzzyText): Boolean =
        foundDirect(token, text) || MediaSynonyms.alternatesFor(token).any { text.hasExactToken(it) }

    private fun foundDirect(token: String, text: FuzzyText): Boolean = when {
        token.any(Char::isDigit) -> text.startsAWord(token)
        token.isUnspaced() -> text.phrases.any { token in it }
        token.length < MIN_INFIX -> text.words.any { it.startsWith(token) }
        else -> text.phrases.any { token in it } ||
            text.startsAWord(token) ||
            text.words.any { word -> WordSimilarity.close(token, word) }
    }

    private fun phraseFound(target: List<String>, text: FuzzyText): Boolean {
        if (target.isEmpty()) return true
        if (target.size == 1 && target[0].isUnspaced()) {
            return text.phrases.any { target[0] in it }
        }
        return text.fieldWords.any { field -> containsSequence(field, target) }
    }

    private fun containsSequence(field: List<String>, target: List<String>): Boolean {
        if (target.size > field.size) return false
        val lastStart = field.size - target.size
        for (start in 0..lastStart) {
            if (target.indices.all { offset -> field[start + offset] == target[offset] }) return true
        }
        return false
    }

    private fun sizeMatches(op: SizeOp, targetBytes: Long, actualBytes: Long?): Boolean {
        val actual = actualBytes ?: return true
        return when (op) {
            SizeOp.LT -> actual < targetBytes
            SizeOp.LTE -> actual <= targetBytes
            SizeOp.GT -> actual > targetBytes
            SizeOp.GTE -> actual >= targetBytes
        }
    }

    private fun FuzzyText.startsAWord(token: String): Boolean =
        joinedStarts.any { (joined, starts) -> starts.any { joined.startsWith(token, it) } }

    private fun FuzzyText.hasExactToken(token: String): Boolean {
        if (token in wordSet) return true
        return joinedStarts.any { (joined, starts) ->
            starts.any { start ->
                val end = start + token.length
                joined.startsWith(token, start) && (end == joined.length || end in starts)
            }
        }
    }

    private fun String.isUnspaced(): Boolean = any { Character.UnicodeScript.of(it.code) in UNSPACED_SCRIPTS }

    private val UNSPACED_SCRIPTS = setOf(
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        Character.UnicodeScript.THAI,
    )
    private const val MIN_INFIX = 3
}
