package com.dewijones92.totum.domain

internal object QueryLexer {

    fun lex(raw: String): List<QueryToken> {
        val out = mutableListOf<QueryToken>()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c.isWhitespace() -> i++
                c == '(' -> {
                    out += QueryToken.LParen
                    i++
                }
                c == ')' -> {
                    out += QueryToken.RParen
                    i++
                }
                c == '|' -> {
                    out += QueryToken.Pipe
                    i++
                }
                c == '"' -> i = readPhrase(raw, i + 1, out)
                c == '-' && startsNegation(raw, i) -> {
                    out += QueryToken.Not
                    i++
                }
                else -> i = readWordChunk(raw, i, out)
            }
        }
        return out
    }

    private fun startsNegation(raw: String, index: Int): Boolean {
        val next = raw.getOrNull(index + 1) ?: return false
        return !next.isWhitespace() && next !in NON_NEGATION_NEXT
    }

    private fun readPhrase(raw: String, start: Int, out: MutableList<QueryToken>): Int {
        var i = start
        while (i < raw.length && raw[i] != '"') i++
        val words = FuzzyMatch.normalise(raw.substring(start, i)).split(' ').filter { it.isNotEmpty() }
        if (words.isNotEmpty()) out += QueryToken.Phrase(words)
        return if (i < raw.length) i + 1 else i
    }

    private fun readWordChunk(raw: String, start: Int, out: MutableList<QueryToken>): Int {
        var i = start
        while (i < raw.length && !isDelimiter(raw[i])) i++
        val chunk = raw.substring(start, i)
        if (chunk == "OR") {
            out += QueryToken.OrWord
            return i
        }
        parseSize(chunk)?.let {
            out += it
            return i
        }
        FOLDED_CODEC.matchEntire(chunk)?.let { match ->
            out += QueryToken.Chunk(listOf("h${match.groupValues[1]}"))
            return i
        }
        val words = FuzzyMatch.normalise(chunk).split(' ').filter { it.isNotEmpty() }
        if (words.isNotEmpty()) out += QueryToken.Chunk(words)
        return i
    }

    private fun isDelimiter(c: Char): Boolean = c.isWhitespace() || c in DELIMITERS

    private fun parseSize(chunk: String): QueryToken.Size? {
        val match = SIZE_FILTER.matchEntire(chunk) ?: return null
        val op = when (match.groupValues[GROUP_OP]) {
            "<" -> SizeOp.LT
            "<=" -> SizeOp.LTE
            ">" -> SizeOp.GT
            ">=" -> SizeOp.GTE
            else -> return null
        }
        val amount = match.groupValues[GROUP_AMOUNT].toDoubleOrNull() ?: return null
        val multiplier = unitBytes(match.groupValues[GROUP_UNIT].lowercase()) ?: return null
        val bytes = amount * multiplier.toDouble()
        if (!bytes.isFinite() || bytes > Long.MAX_VALUE.toDouble()) return null
        return QueryToken.Size(op, bytes.toLong())
    }

    private fun unitBytes(unit: String): Long? = when (unit) {
        "b" -> 1L
        "k", "kb" -> BYTES_PER_KB
        "m", "mb" -> BYTES_PER_MB
        "g", "gb" -> BYTES_PER_GB
        "t", "tb" -> BYTES_PER_TB
        "kib" -> BYTES_PER_KIB
        "mib" -> BYTES_PER_MIB
        "gib" -> BYTES_PER_GIB
        "tib" -> BYTES_PER_TIB
        else -> null
    }

    private const val GROUP_OP = 1
    private const val GROUP_AMOUNT = 2
    private const val GROUP_UNIT = 3
    private const val NON_NEGATION_NEXT = ")|-"
    private const val DELIMITERS = "()|\""
    private const val BYTES_PER_KB = 1_000L
    private const val BYTES_PER_TB = 1_000_000_000_000L
    private const val BYTES_PER_KIB = 1_024L
    private const val BYTES_PER_MIB = 1_048_576L
    private const val BYTES_PER_GIB = 1_073_741_824L
    private const val BYTES_PER_TIB = 1_099_511_627_776L

    private val FOLDED_CODEC = Regex("""^[hH][.\-](26[45])$""")
    private val SIZE_FILTER = Regex(
        """^(<=|>=|<|>)(\d+(?:\.\d+)?)(tib|gib|mib|kib|tb|gb|mb|kb|t|g|m|k|b)$""",
        RegexOption.IGNORE_CASE,
    )
}
