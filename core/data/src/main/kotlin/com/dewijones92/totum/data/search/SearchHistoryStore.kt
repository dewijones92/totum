package com.dewijones92.totum.data.search

import kotlinx.coroutines.flow.Flow

/**
 * Remembers recent search queries so they can be offered again. Most-recent
 * first, de-duplicated (re-running a query moves it to the front), and bounded —
 * one store for the single unified search, both pillars.
 */
public interface SearchHistoryStore {

    /** Recent queries, most-recent first. */
    public fun recent(): Flow<List<String>>

    /** Records [query] as the most recent (moving it to the front if already present). */
    public suspend fun record(query: String)

    /** Forgets a single query. */
    public suspend fun remove(query: String)

    /** Puts a forgotten query back where it was. */
    public suspend fun restore(slot: HistorySlot)

    /** Clears the whole history. */
    public suspend fun clear()
}

public data class HistorySlot(val index: Int, val query: String)

private val WHITESPACE_RUN = Regex("\\s+")

/**
 * A query as a single line. The search field is single-line, so typed queries
 * already look like this; a query arriving from outside the app (a deep link, an
 * assistant's intent) can carry line breaks, and the stores keep one query per
 * line — so every way in agrees on this shape before a query is recorded.
 */
public fun String.toSingleLineQuery(): String = replace(WHITESPACE_RUN, " ").trim()

public fun List<String>.withRestored(slot: HistorySlot, limit: Int): List<String> =
    filterNot { it.equals(slot.query, ignoreCase = true) }.let { rest ->
        (rest.take(slot.index) + slot.query + rest.drop(slot.index)).take(limit)
    }
