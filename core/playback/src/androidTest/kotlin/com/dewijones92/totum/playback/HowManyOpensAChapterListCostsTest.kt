package com.dewijones92.totum.playback

import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.Mp4Bytes.Chapters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * What a book's chapter list costs before its first sound, over the real extractors and player.
 *
 * Media3 1.10.1 never read the list, so every book here took one open. Since 1.11.1 it reads each chapter's title
 * first, and opens the file again for each one that does not lie next. The tests named `aKnownDifference...` pin that
 * cost; it is not what we want. If a Media3 bump makes them fail with fewer opens, that is good news: write down the
 * new number.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class HowManyOpensAChapterListCostsTest {

    private val sound = FirstSound.assetSound("speech-then-music.m4a")

    private fun opened(chapters: Chapters): Pair<Mp4Bytes.Book, FirstSound> {
        val book = Mp4Bytes.book(sound, CHAPTERS, chapters)
        val heard = FirstSound.of(URL, WatchedBytes(book.bytes, OPEN_MS))
        Log.i("dewidebug", "chapters $chapters, a ${book.bytes.size} byte book: $heard")
        assertNull(heard.toString(), heard.error)
        return book to heard
    }

    @Test
    fun aBookWithNoChapterListIsOpenedOnce() {
        val (_, heard) = opened(Chapters.NONE)

        assertEquals("$heard", listOf(0L), heard.opens)
    }

    @Test
    fun aKnownDifferenceSinceMedia3x1x11ChaptersSideBySideCostOneMoreOpen() {
        val (book, heard) = opened(Chapters.SIDE_BY_SIDE)

        assertEquals("not the wish, 1.10.1 took one: $heard", listOf(0L, book.chaptersAt.first().toLong()), heard.opens)
    }

    @Test
    fun aKnownDifferenceSinceMedia3x1x11ChaptersSpreadOutCostAnOpenEach() {
        val (book, heard) = opened(Chapters.SPREAD_OUT)

        val expected = listOf(0L) + book.chaptersAt.map(Int::toLong) + book.soundAt.toLong()
        assertEquals("not the wish, 1.10.1 took one: $heard", expected, heard.opens)
    }

    @Test
    fun aKnownDifferenceSinceMedia3x1x11ThroughOurOwnCacheAndRangesAChapterStillCostsARequest() {
        val books = Chapters.entries.associateWith { Mp4Bytes.book(sound, CHAPTERS, it) }
        val asked = books.mapValues { (chapters, book) ->
            val watched = WatchedBytes(book.bytes, OPEN_MS)
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val folder = File(context.cacheDir, "chapters-$chapters")
            val store = SimpleCache(folder, NoOpCacheEvictor(), StandaloneDatabaseProvider(context))
            try {
                FirstSound.of(URL, watched, PlaybackCache.relayFactory(store, ChunkedDataSource.Factory(watched)))
            } finally {
                store.release()
                folder.deleteRecursively()
            }
        }
        asked.forEach { (chapters, heard) -> Log.i("dewidebug", "through our own sources, chapters $chapters: $heard") }

        assertEquals("$asked", emptyList<String>(), asked.values.mapNotNull { it.error })
        val howLongThenRead = listOf(0L, 0L)
        val chaptersAt = books.getValue(Chapters.SPREAD_OUT).chaptersAt.map(Int::toLong)
        val expected = howLongThenRead + chaptersAt
        assertEquals("$asked", howLongThenRead, asked.getValue(Chapters.NONE).opens.take(expected.size))
        assertEquals("not the wish: $asked", expected, asked.getValue(Chapters.SPREAD_OUT).opens.take(expected.size))
    }

    private companion object {
        const val URL = "https://books.example/a-long-book.m4b"
        const val CHAPTERS = 12
        const val OPEN_MS = 100L
    }
}
