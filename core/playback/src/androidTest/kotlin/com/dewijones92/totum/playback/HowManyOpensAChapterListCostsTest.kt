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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * What a book's chapter list costs before its first sound, over the real extractors and player.
 *
 * Media3 1.11.1 reads each chapter's title before the first sound, and opens the file again for each one that does not
 * lie next. The tests named `aKnownCost...` hold the most it may take, so a later Media3 that does better stays green
 * and one that does worse does not. The numbers are in `docs/todos/a-book-with-many-chapters-can-start-late.md`.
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
    fun aKnownCostNotTheWishChaptersSideBySideTakeAtMostOneMoreOpen() {
        val (_, heard) = opened(Chapters.SIDE_BY_SIDE)

        assertTrue("$heard", heard.opens.size <= 1 + ONE_RUN_OF_TITLES)
    }

    @Test
    fun aKnownCostNotTheWishChaptersSpreadOutTakeAtMostAnOpenEachAndOneBackToTheSound() {
        val (_, heard) = opened(Chapters.SPREAD_OUT)

        assertTrue("$heard", heard.opens.size <= 1 + CHAPTERS + BACK_TO_THE_SOUND)
    }

    @Test
    fun aKnownCostNotTheWishThroughOurOwnCacheAndRangesTheLengthIsAskedOnceAndNotForEachChapter() {
        val asked = Chapters.entries.associateWith { chapters ->
            val book = Mp4Bytes.book(sound, CHAPTERS, chapters)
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
        val mostRepeated = asked.values.maxOf { it.opens.size - it.opens.distinct().size }
        assertTrue("only the first byte twice, once to learn the length: $asked", mostRepeated <= 1)
    }

    private companion object {
        const val URL = "https://books.example/a-long-book.m4b"
        const val CHAPTERS = 12
        const val OPEN_MS = 100L
        const val ONE_RUN_OF_TITLES = 1
        const val BACK_TO_THE_SOUND = 1
    }
}
