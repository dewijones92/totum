package com.dewijones92.totum.data.labels

import com.dewijones92.totum.data.labels.fake.InMemoryItemLabelStore
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Told
import com.dewijones92.totum.domain.Voices
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelBookTest {
    private val several = Said(voices = Voices.SEVERAL)
    private val one = Said(voices = Voices.ONE)

    private class CountingStore(private val real: ItemLabelStore = InMemoryItemLabelStore()) : ItemLabelStore by real {
        var asked = 0
        override suspend fun say(by: LabelSource, said: Map<MediaItemId, Said>) {
            asked++
            real.say(by, said)
        }
    }

    private fun item(id: String, title: String = "Tide tables", source: String = "show-1") =
        MediaItem(
            MediaItemId(id),
            SourceId(source),
            title,
            publishedAt = null,
            duration = null,
            author = "The Lamp Room",
        )

    private fun TestScope.book(store: ItemLabelStore = InMemoryItemLabelStore()) =
        LabelBook(store, backgroundScope, UnconfinedTestDispatcher(testScheduler))

    private fun guest(id: String) = MakersWords(
        MediaItemId(id),
        "Tide tables",
        null,
        "The Lamp Room",
        listOf(NamedPerson("Ada Brook", "host"), NamedPerson("Bo Finch", "guest")),
    )

    @Test
    fun `a guest in the feed makes a conversation and the show is who says so`() = runTest(UnconfinedTestDispatcher()) {
        val book = book()
        book.read(listOf(guest("a")), "a feed")
        assertEquals(Told(Voices.SEVERAL, LabelSource.SHOW), book.known.value.of(item("a")).voices)
        assertNull(book.known.value.of(item("b")).voices)
    }

    @Test
    fun `a hand goes before the show and letting Totum decide brings the show back`() =
        runTest(UnconfinedTestDispatcher()) {
            val book = book()
            book.read(listOf(guest("a")), "a feed")
            book.setByHand(item("a"), one)
            assertEquals(Told(Voices.ONE, LabelSource.YOU), book.known.value.of(item("a")).voices)
            book.setByHand(item("a"), Said())
            assertEquals(Told(Voices.SEVERAL, LabelSource.SHOW), book.known.value.of(item("a")).voices)
        }

    @Test
    fun `always for a show covers its other items but not one that was set by itself`() =
        runTest(UnconfinedTestDispatcher()) {
            val book = book()
            book.setForItsSource(item("a"), several)
            book.setByHand(item("b"), one)
            assertTrue(book.known.value.of(item("later")).isConversation)
            assertEquals(Voices.ONE, book.known.value.of(item("b")).voices?.answer)
            assertNull(book.known.value.of(item("x", source = "show-2")).voices)
            book.setForItsSource(item("a"), Said())
            assertNull(book.known.value.of(item("later")).voices)
        }

    @Test
    fun `words that change take the old label back`() = runTest(UnconfinedTestDispatcher()) {
        val book = book()
        book.read(listOf(guest("a")), "a feed")
        book.read(listOf(guest("a").copy(people = emptyList())), "a feed")
        assertNull(book.known.value.of(item("a")).voices)
    }

    @Test
    fun `the same words are read once`() = runTest(UnconfinedTestDispatcher()) {
        val store = CountingStore()
        val book = book(store)
        book.read(listOf(guest("a")), "a feed")
        val after = store.asked
        book.read(listOf(guest("a")), "a feed")
        assertEquals(after, store.asked)
    }

    @Test
    fun `music has no labels and a report gets numbers only`() = runTest(UnconfinedTestDispatcher()) {
        val book = book()
        val song = item("song", "Clip: Tide song")
            .copy(contentKind = MediaContentKind.MUSIC, description = "Clip from it")
        book.read(song, "a resolved video")
        assertEquals(ItemLabels(), book.known.value.of(song))
        val clip = item("clip", "Clip: the lamp goes out").copy(description = "A short one.")
        book.read(clip, "a resolved video")
        assertEquals(Clip.Of(), book.known.value.of(clip).clip?.answer)
        val told = book.summaryOf(listOf(song, clip))
        assertEquals(
            "1 to judge: 0 know who talks, 1 clips; 0 by you, 0 by show, 1 by description; 0 channel(s) by hand",
            told,
        )
    }
}
