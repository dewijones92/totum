package com.dewijones92.totum.data.labels

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.labels.fake.InMemoryItemLabelStore
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Told
import com.dewijones92.totum.domain.Voices
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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

    /** Room says what it holds a moment after it was asked. */
    private class SlowToTell(private val real: ItemLabelStore = InMemoryItemLabelStore()) : ItemLabelStore by real {
        override fun observe(): Flow<KnownLabels> = real.observe().onEach { delay(500) }
    }

    private fun item(id: String, title: String = "Tide tables", source: String = "https://lamps.example.com/feed") =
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
            book.setByHand(item("a")) { one }
            assertEquals(Told(Voices.ONE, LabelSource.YOU), book.known.value.of(item("a")).voices)
            book.setByHand(item("a")) { Said() }
            assertEquals(Told(Voices.SEVERAL, LabelSource.SHOW), book.known.value.of(item("a")).voices)
        }

    @Test
    fun `the AI at home says it only where nobody else does, and its words are not read away`() =
        runTest(UnconfinedTestDispatcher()) {
            val book = book()
            book.saidByTheAi(item("a").id, Voices.SEVERAL)
            val wordless = MakersWords(item("a").id, "Tide tables", null, "The Lamp Room")
            book.read(listOf(wordless), "a feed")
            assertEquals(Told(Voices.SEVERAL, LabelSource.AI), book.known.value.of(item("a")).voices)
            book.read(listOf(guest("a")), "a feed")
            assertEquals(Told(Voices.SEVERAL, LabelSource.SHOW), book.known.value.of(item("a")).voices)
            book.saidByTheAi(item("b").id, Voices.ONE)
            assertEquals(Told(Voices.ONE, LabelSource.AI), book.known.value.of(item("b")).voices)
            book.saidByTheAi(item("b").id, null)
            assertNull("unsure clears an older AI answer", book.known.value.of(item("b")).voices)
        }

    @Test
    fun `always for a show covers its other items but not one that was set by itself`() =
        runTest(UnconfinedTestDispatcher()) {
            val book = book()
            book.setByHand(item("a")) { several }
            book.alwaysAs(item("a"))
            book.setByHand(item("b")) { one }
            assertTrue(book.known.value.of(item("later")).isConversation)
            assertEquals(Voices.ONE, book.known.value.of(item("b")).voices?.answer)
            assertNull(book.known.value.of(item("x", source = "https://tides.example.com/feed")).voices)
            book.notAlways(item("a"))
            assertNull(book.known.value.of(item("later")).voices)
        }

    @Test
    fun `always for a file of a torrent or a shared video sets nothing for the others`() =
        runTest(UnconfinedTestDispatcher()) {
            val book = book()
            listOf("torrent", "shared").forEach { listing ->
                book.setByHand(item("$listing-1", source = listing)) { several }
                book.alwaysAs(item("$listing-1", source = listing))
                assertTrue(book.known.value.of(item("$listing-1", source = listing)).isConversation)
                assertNull(book.known.value.of(item("$listing-2", source = listing)).voices)
            }
        }

    @Test
    fun `two quick taps both count, also when the store is slow to tell`() = runTest {
        val store = SlowToTell()
        val book = LabelBook(store, backgroundScope, StandardTestDispatcher(testScheduler))
        book.setByHand(item("a")) { it.copy(voices = Voices.SEVERAL) }
        book.setByHand(item("a")) { it.copy(clip = Clip.Of()) }
        advanceTimeBy(5_000)
        assertEquals(Said(Voices.SEVERAL, Clip.Of()), book.known.value.of(item("a")).byHand)
    }

    @Test
    fun `always from a second item adds its answer and keeps the one of the first`() =
        runTest(UnconfinedTestDispatcher()) {
            val book = book()
            book.setByHand(item("a")) { several }
            book.alwaysAs(item("a"))
            book.setByHand(item("b")) { Said(clip = Clip.Of()) }
            book.alwaysAs(item("b"))
            assertEquals(Said(Voices.SEVERAL, Clip.Of()), book.known.value.of(item("later")).byHand)
        }

    @Test
    fun `a backup has what a hand set, and a phone keeps its own answers when it gets them`() =
        runTest(UnconfinedTestDispatcher()) {
            val old = book()
            old.read(listOf(guest("read")), "a feed")
            old.setByHand(item("a")) { Said(Voices.SEVERAL, Clip.Of()) }
            old.alwaysAs(item("a"))
            val saved = old.observeByHand().first()
            assertEquals(setOf(MediaItemId("a")), saved.items.keys)

            val phone = book()
            phone.setByHand(item("a")) { one }
            assertEquals(2, phone.addFromABackup(saved))
            assertEquals(Said(Voices.ONE, Clip.Of()), phone.known.value.ofItems[MediaItemId("a")]?.byHand)
            assertTrue(phone.known.value.of(item("later")).isConversation)
            assertEquals(0, phone.addFromABackup(saved))
        }

    @Test
    fun `the log says what was set and never on which item or show`() = runTest(UnconfinedTestDispatcher()) {
        val before = Diag.sink
        val lines = mutableListOf<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        try {
            val book = book()
            book.setByHand(item("the-id")) { several }
            book.alwaysAs(item("the-id"))
            book.notAlways(item("the-id"))
        } finally {
            Diag.sink = before
        }
        assertEquals(lines.toString(), 3, lines.count { "voices=SEVERAL" in it })
        assertTrue(lines.toString(), lines.none { "the-id" in it || "lamps.example.com" in it })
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
            "1 to judge: 0 know who talks (0 conversation, 0 one person), 1 clips; " +
                "0 by you, 0 by show, 1 by description, 0 by ai; 0 channel(s) by hand",
            told,
        )
    }
}
