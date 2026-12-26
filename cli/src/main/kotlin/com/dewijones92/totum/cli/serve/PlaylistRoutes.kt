package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.playlist.shared.PlaylistAsk
import com.dewijones92.totum.data.playlist.shared.PlaylistNews
import com.dewijones92.totum.data.playlist.shared.PlaylistSyncClient
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistBook
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistJson
import com.dewijones92.totum.data.playlist.shared.hear
import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/**
 * The one file the shared playlists are kept in (ADR 296). It is replaced whole, and the first change of a day keeps
 * yesterday's beside it. A file that cannot be read is put aside and an empty one begun: the devices then join again,
 * and nothing is removed from them.
 */
internal class SharedPlaylistsFile(
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString().take(ID_CHARS) },
) {
    private var book = read()
    private var changedSinceStart = false

    val number: String get() = synchronized(this) { book.number }

    fun hear(ask: PlaylistAsk): PlaylistNews = synchronized(this) {
        if (ask.changes.isNotEmpty() && !changedSinceStart) {
            book = book.withANewRun(newId())
            changedSinceStart = true
        }
        val before = book.at
        val heard = book.hear(ask, clock())
        if (heard.book !== book) save(heard.book)
        book = heard.book
        val news = heard.news
        Diag.log(
            TAG,
            "dewidebug heard ${heard.said}; number ${ask.heard} -> ${news.number}, $before -> ${book.at} here; " +
                "told ${news.lists.size} list(s) with ${news.lists.sumOf { it.items.size }} item(s), " +
                "${news.goneLists.size} gone, more=${news.more}, again=${news.joinAgain}, " +
                "${book.lists.size} list(s) and ${book.deleted.size} deleted kept",
        )
        news
    }

    private fun read(): SharedPlaylistBook {
        if (!file.isFile) return empty()
        return try {
            SharedPlaylistJson.decodeFromString(SharedPlaylistBook.serializer(), file.readText())
        } catch (failure: SerializationException) {
            unreadable(failure)
        } catch (failure: IOException) {
            unreadable(failure)
        }
    }

    private fun unreadable(failure: Exception): SharedPlaylistBook {
        val why = failure.javaClass.simpleName
        Diag.warn(TAG, "dewidebug the shared playlists could not be read ($why); begun anew")
        file.keepAsideUnreadable(TAG, "shared playlists")
        return empty()
    }

    private fun empty() = SharedPlaylistBook.empty(newId(), newId())

    private fun save(next: SharedPlaylistBook) {
        file.parentFile?.mkdirs()
        keepADaysCopy()
        val text = SharedPlaylistJson.encodeToString(SharedPlaylistBook.serializer(), next)
        file.writeTextReplacing(text, durable = true)
    }

    private fun keepADaysCopy() {
        if (!file.isFile) return
        val day = Instant.ofEpochMilli(clock()).atZone(ZoneOffset.UTC).toLocalDate()
        val copy = File(file.parentFile, "$COPY$day.json")
        if (copy.exists()) return
        file.copyTo(copy)
        val copies = file.parentFile.listFiles { kept: File -> kept.name.startsWith(COPY) }.orEmpty()
        copies.sortedBy { it.name }.dropLast(DAYS_KEPT).forEach { it.delete() }
    }

    private companion object {
        const val TAG = "playlists"
        const val ID_CHARS = 8
        const val COPY = "before-"
        const val DAYS_KEPT = 7
    }
}

/** Every signed-in device has the same playlists, so a call says what it did and never who it is. */
internal class PlaylistRoutes(private val kept: SharedPlaylistsFile) : Routes {
    override fun handles(path: String): Boolean = path == PlaylistSyncClient.PATH

    override fun handle(exchange: HttpExchange, method: String, path: String) {
        if (method != "POST") return exchange.reply(NOT_FOUND, """{"error":"no such route: $method $path"}""")
        val ask = try {
            SharedPlaylistJson.decodeFromString(
                PlaylistAsk.serializer(),
                exchange.requestBody.bufferedReader().readText(),
            )
        } catch (failure: SerializationException) {
            Diag.warn("playlists", "dewidebug an ask could not be read (${failure.javaClass.simpleName})")
            return exchange.reply(BAD_REQUEST, """{"error":"unreadable playlist changes"}""")
        }
        exchange.reply(OK, SharedPlaylistJson.encodeToString(PlaylistNews.serializer(), kept.hear(ask)))
    }

    private companion object {
        const val OK = 200
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
    }
}
