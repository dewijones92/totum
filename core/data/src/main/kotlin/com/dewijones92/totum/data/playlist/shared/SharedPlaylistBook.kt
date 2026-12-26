package com.dewijones92.totum.data.playlist.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * The playlists all signed-in devices share, as the Pi keeps them (ADR 296). Changes get one number each, in the order
 * they reach the Pi; no device's clock is part of the rule. [hear] is the whole of it.
 */
@Serializable
public data class SharedPlaylistBook(
    val book: String,
    val runs: List<NumberRun>,
    val at: Long = 0,
    val lists: Map<String, BookList> = emptyMap(),
    val deleted: Map<String, BookDeleted> = emptyMap(),
    val batches: List<BookBatch> = emptyList(),
    /** The newest removal that was forgotten: a device that heard less than this gets the keys that are left. */
    val forgottenUpTo: Long = 0,
    val runsForgotten: Boolean = false,
) {
    public val number: String get() = numberAt(at)

    /** What a start of the Pi does before its first change, so that its numbers are not mistaken for another's. */
    public fun withANewRun(id: String): SharedPlaylistBook {
        val kept = runs.filter { it.from < at } + NumberRun(id, at)
        return copy(runs = kept.takeLast(MAX_RUNS), runsForgotten = runsForgotten || kept.size > MAX_RUNS)
    }

    public companion object {
        public const val KEEP_DAYS: Long = 30
        public const val KEEP_MS: Long = KEEP_DAYS * 24 * 60 * 60 * 1000
        public const val CHANGES_A_BATCH: Int = 200
        public const val ITEMS_AN_ANSWER: Int = 500
        internal const val BATCHES_REMEMBERED = 500
        private const val MAX_RUNS = 200

        public fun empty(book: String, run: String): SharedPlaylistBook =
            SharedPlaylistBook(book, listOf(NumberRun(run, 0)))
    }
}

@Serializable
public data class BookList(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val marks: Set<String>,
    val changedAt: Long,
    val items: List<BookItem> = emptyList(),
    val gone: Map<String, BookGone> = emptyMap(),
    /** The ids other devices gave a list of this name before they had heard of this one. */
    val aka: Set<String> = emptySet(),
)

@Serializable
public data class BookItem(
    val key: String,
    val marks: Set<String>,
    val place: Long,
    val changedAt: Long,
    /** When a device that had this item may have dropped it, so that it is sent whole again. */
    val bodyAt: Long,
    val onlyOn: String? = null,
    val item: JsonObject,
)

@Serializable
public data class BookGone(val at: Long, val atMs: Long, val was: BookItem)

@Serializable
public data class BookDeleted(val list: BookList, val at: Long, val atMs: Long, val by: String? = null)

@Serializable
public data class BookBatch(
    val id: String,
    val notKnown: List<Int> = emptyList(),
    val refused: List<Int> = emptyList(),
    /** Which list each one named became. Kept, because the answer may be lost and that list deleted meanwhile. */
    val joined: Map<String, String> = emptyMap(),
)

public class HeardPlaylists(public val book: SharedPlaylistBook, public val news: PlaylistNews, public val said: String)

/** Takes what a device did, once, and answers with what it has not heard. */
public fun SharedPlaylistBook.hear(ask: PlaylistAsk, nowMs: Long): HeardPlaylists {
    if (ask.peek) return HeardPlaylists(this, PlaylistNews(number), "asked only whether this is known")
    val before = ask.batch?.let { id -> batches.firstOrNull { it.id == id } }
    val pen = PlaylistPen(this, nowMs)
    val done = before ?: pen.write(ask)
    val after = if (ask.changes.isEmpty() || before != null) this else pen.book(done)
    val news = after.newsFor(ask, done)
    val repeated = if (before != null) ", a batch heard before, not done twice" else ""
    return HeardPlaylists(after, news, pen.tally(ask, done) + repeated)
}
