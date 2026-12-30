package com.dewijones92.totum.domain

import java.text.Normalizer

public class FuzzyText internal constructor(
    internal val words: List<String>,
    internal val phrases: List<String>,
    internal val fieldWords: List<List<String>> = phrases.map { it.split(' ') },
    internal val sizeBytes: Long? = null,
) {
    internal val joinedStarts: List<Pair<String, IntArray>> = phrases.map { phrase ->
        val joined = StringBuilder()
        val starts = mutableListOf<Int>()
        phrase.split(' ').forEach { part ->
            part.forEachIndexed { i, c ->
                if (i == 0 || c.isDigit() != part[i - 1].isDigit()) starts += joined.length
                joined.append(c)
            }
        }
        joined.toString() to starts.toIntArray()
    }

    internal val wordSet: Set<String> = words.toSet()
}

public object FuzzyMatch {

    public fun normalise(text: String): String =
        Normalizer.normalize(
            Normalizer.normalize(text.replace("ß", "ss"), Normalizer.Form.NFD).replace(COMBINING_MARKS, ""),
            Normalizer.Form.NFC,
        )
            .lowercase()
            .replace(NOT_ALPHANUMERIC, " ")
            .trim()
            .replace(SPACES, " ")

    public fun text(fields: List<String?>, sizeBytes: Long? = null): FuzzyText {
        val phrases = fields.filterNotNull().map(::normalise).filter { it.isNotEmpty() }
        val fieldWords = phrases.map { it.split(' ') }
        return FuzzyText(fieldWords.flatten(), phrases, fieldWords, sizeBytes)
    }

    public fun query(query: String): FuzzyQuery = QueryParserEntry.parse(query)

    public fun hasTerms(query: String): Boolean = query(query).hasTerms

    public fun matches(query: String, fields: List<String?>, sizeBytes: Long? = null): Boolean =
        matches(query(query), text(fields, sizeBytes))

    public fun matches(query: FuzzyQuery, text: FuzzyText): Boolean =
        query.expr?.let { FuzzyEvaluator.evaluate(it, text) } ?: true

    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val NOT_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val SPACES = Regex(" +")
}

public fun <T> List<T>.fuzzyFiltered(query: String, fields: (T) -> List<String?>): List<T> {
    val parsed = FuzzyMatch.query(query)
    return if (!parsed.hasTerms) this else filter { FuzzyMatch.matches(parsed, FuzzyMatch.text(fields(it))) }
}

public fun <T> List<T>.fuzzyFiltered(
    query: String,
    sizeBytes: (T) -> Long?,
    fields: (T) -> List<String?>,
): List<T> {
    val parsed = FuzzyMatch.query(query)
    return if (!parsed.hasTerms) {
        this
    } else {
        filter { FuzzyMatch.matches(parsed, FuzzyMatch.text(fields(it), sizeBytes(it))) }
    }
}

public val MediaItem.searchableText: List<String?> get() = listOf(title, author, publisher)

public val MediaSource.searchableText: List<String?>
    get() = listOf(title, (this as? MediaSource.PodcastFeed)?.publisher)
