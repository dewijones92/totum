package com.dewijones92.totum.data.labels.pages

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.labels.LabelBook
import com.dewijones92.totum.data.labels.NotebookFile
import com.dewijones92.totum.data.labels.NotebookInMemory
import com.dewijones92.totum.data.labels.fake.InMemoryItemLabelStore
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Voices
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class WatchPageReaderTest {
    private val logged = mutableListOf<String>()
    private val before = Diag.sink

    @Before
    fun listen() {
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
    }

    @After
    fun stopListening() {
        Diag.sink = before
    }

    private class Outside : PagesSources {
        var why: String? = null
        var refuses = false
        var words: String? = "Tide tables for the week, with the lamp keeper."
        var answers = true
        var gone: (MediaItem) -> Boolean = { false }
        var length: Duration? = 40.seconds
        var afterAPage: () -> Unit = {}
        val pages = mutableListOf<String>()
        val lengths = mutableListOf<String>()
        val rows = mutableListOf<MediaItem>()

        override fun whyNotNow() = why
        override suspend fun youTubeRefuses() = refuses
        override suspend fun page(item: MediaItem): MediaItem? {
            pages += item.id.value
            afterAPage()
            return if (answers && !gone(item)) item.copy(description = words, viewsText = "24K views") else null
        }

        override suspend fun length(item: MediaItem) = length.also { lengths += item.id.value }
        override suspend fun learned(item: MediaItem) {
            rows += item
        }
    }

    private val outside = Outside()
    private var writes = 0
    private val held = NotebookInMemory(PagesNotebook())
    private val file = object : NotebookFile<PagesNotebook> by held {
        override fun save(book: PagesNotebook) = held.save(book).also { writes++ }
    }
    private val zone = ZoneId.of("Europe/London")

    /** 22:00 on a winter evening. */
    private val evening = ZonedDateTime.of(2030, 1, 10, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
    private var later = 0.hours

    /** As after a start of the app: all that is remembered is in [file]. */
    private inner class Reading(scope: TestScope, limits: PagesLimits = PagesLimits()) {
        val book = LabelBook(InMemoryItemLabelStore(), scope.backgroundScope, EmptyCoroutineContext)
        val notes = PagesNotes(
            file,
            now = { evening + scope.currentTime + later.inWholeMilliseconds },
            zone = { zone },
            io = EmptyCoroutineContext,
        )
        val reader = WatchPageReader(notes, book, outside, limits)
    }

    private fun video(
        id: String,
        channel: Char = 'a',
        title: String = "The lamp keeper's evening",
        kind: MediaContentKind = MediaContentKind.STANDARD,
    ) = MediaItem(
        MediaItemId(id.padEnd(ID_LENGTH, 'x')),
        SourceId("made-up"),
        title,
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=${id.padEnd(ID_LENGTH, 'x')}"),
        sourceUrl = HttpUrl.of("https://www.youtube.com/channel/UC${channel.toString().repeat(CHANNEL_LENGTH)}"),
        contentKind = kind,
    )

    private fun videos(count: Int) = (0 until count).map { video("v$it") }

    private fun askedFor() = outside.pages.map { it.trimEnd('x') }

    @Test
    fun `the channel with the most to read comes first, and in it what comes next in the queue`() = runTest {
        val queue = listOf(video("b1", 'b'), video("a1"), video("c1", 'c'), video("a2"), video("b2", 'b'), video("a3"))
        Reading(this).reader.round(queue)
        assertEquals(listOf("a1", "a2", "a3", "b1", "b2", "c1"), askedFor())
    }

    @Test
    fun `a description becomes a label, and the row learns the rest of the page but not the description`() = runTest {
        outside.words = "A clip from Tuesday."
        val reading = Reading(this)
        val video = video("one")
        reading.reader.round(listOf(video))

        val clip = reading.book.knownNow().of(video).clip
        assertTrue("$clip", clip?.answer is Clip.Of && clip.by == LabelSource.DESCRIPTION)
        assertEquals(listOf(video.copy(viewsText = "24K views")), outside.rows)
        val night = file.load().lastNight
        assertEquals(listOf(1, 1, 1), listOf(night.asks, night.descriptions, night.labelled))
    }

    @Test
    fun `each page is asked for once, also after a new start, and one that failed again a day later`() = runTest {
        outside.words = null
        Reading(this).reader.round(videos(1))
        outside.answers = false
        Reading(this).reader.round(videos(2))
        Reading(this).reader.round(videos(2))
        assertEquals(listOf("v0", "v1"), askedFor())
        val outcomes = file.load().notes.values.map { it.page?.outcome }
        assertEquals(listOf(PageOutcome.NO_WORDS, PageOutcome.FAILED), outcomes)

        later = 25.hours
        Reading(this).reader.round(videos(2))
        assertEquals(listOf("v0", "v1", "v1"), askedFor())
    }

    @Test
    fun `two hundred dead pages in the biggest channel do not keep the others waiting`() = runTest {
        val dead = (0 until 200).map { video("dead$it", 'a') }
        val alive = (0 until 40).map { video("live$it", 'b') }
        outside.gone = { it.id.value.startsWith("dead") }
        val limits = PagesLimits(asksANight = 200, betweenMs = 0)
        Reading(this, limits).reader.round(dead + alive)
        assertEquals("the first night is all theirs", 200, askedFor().count { it.startsWith("dead") })

        outside.pages.clear()
        later = 24.hours
        Reading(this, limits).reader.round(dead + alive)
        assertEquals(alive.map { it.id.value }, outside.pages.take(40))
        assertEquals("what is left of the night is for another try", 200, outside.pages.size)
    }

    @Test
    fun `a page that fails again waits longer each time, and never less than a month from the third on`() = runTest {
        outside.answers = false
        val asked = (0..80).filter { day ->
            later = (24 * day).hours
            val before = outside.pages.size
            Reading(this).reader.round(videos(1))
            outside.pages.size > before
        }
        assertEquals("days", listOf(0, 1, 8, 38, 68), asked)
    }

    @Test
    fun `an item costs two writes at most, also with a length, and the question is written down before it`() = runTest {
        val tagged = video("tagged", title = "A lamp in a minute #shorts")
        outside.afterAPage = { assertEquals(2, held.load().lastNight.asks) }
        Reading(this).reader.round(listOf(tagged))
        assertEquals(2, writes)
        outside.afterAPage = {}
        Reading(this).reader.round(videos(5))
        assertEquals(12, writes)
    }

    @Test
    fun `a page that was read for another reason is not asked for`() = runTest {
        val reading = Reading(this)
        reading.notes.readAnyway(video("v0").id)
        reading.reader.round(videos(2))
        assertEquals(listOf("v1"), askedFor())
    }

    @Test
    fun `what has a label already, music and a set label ask nobody`() = runTest {
        val reading = Reading(this)
        val set = video("set")
        reading.book.setByHand(set) { Said(voices = Voices.ONE) }
        testScheduler.runCurrent()
        reading.reader.round(listOf(set, video("song", kind = MediaContentKind.MUSIC)))
        assertEquals(emptyList<String>(), askedFor())
    }

    @Test
    fun `a label of the AI does not stand in for the page, which can say that it is a clip`() = runTest {
        outside.words = "A clip from Tuesday."
        val reading = Reading(this)
        val video = video("one")
        reading.book.saidByTheAi(video.id, several = true)
        reading.reader.round(listOf(video))
        val labels = reading.book.knownNow().of(video)
        assertEquals(LabelSource.AI to LabelSource.DESCRIPTION, labels.voices?.by to labels.clip?.by)
    }

    @Test
    fun `a night has its limit, also over midnight and a new start, and the next night goes on`() = runTest {
        val limits = PagesLimits(asksANight = 3, betweenMs = 0)
        assertEquals("enough asked for this night", Reading(this, limits).reader.round(videos(20)))
        later = 9.hours
        Reading(this, limits).reader.round(videos(20))
        assertEquals("07:00 is the same night", 3, outside.pages.size)

        later = 24.hours
        Reading(this, limits).reader.round(videos(20))
        assertEquals(6, outside.pages.size)
    }

    @Test
    fun `days without a charger add nothing to the limit of the night after them`() = runTest {
        val limits = PagesLimits(asksANight = 3, betweenMs = 0)
        Reading(this, limits).reader.round(videos(20))
        later = (24 * 9).hours
        Reading(this, limits).reader.round(videos(20))
        assertEquals("three and three more, not three for each day", 6, outside.pages.size)
    }

    @Test
    fun `pages are twenty seconds apart, so eight minutes read twenty-four`() = runTest {
        withTimeoutOrNull(8.minutes) { Reading(this@runTest).reader.round(videos(100)) }
        assertEquals(24, outside.pages.size)
    }

    @Test
    fun `what was read stays read when the run is stopped in the middle`() = runTest {
        withTimeoutOrNull(30.seconds) { Reading(this@runTest).reader.round(videos(5)) }
        assertEquals(2, file.load().notes.size)
        Reading(this).reader.round(videos(5))
        assertEquals("none of them twice", listOf("v0", "v1", "v2", "v3", "v4"), askedFor())
    }

    @Test
    fun `a refusal ends it at once, and nothing is asked as long as it holds`() = runTest {
        outside.answers = false
        outside.afterAPage = { outside.refuses = true }
        assertEquals("YouTube says to slow down", Reading(this).reader.round(videos(5)))
        Reading(this).reader.round(videos(5))
        assertEquals(1, outside.pages.size)

        outside.refuses = false
        outside.answers = true
        outside.afterAPage = {}
        later = 25.hours
        Reading(this).reader.round(videos(5))
        assertEquals(6, outside.pages.size)
    }

    @Test
    fun `a refusal and an opened Totum also keep the length of that video for a later run`() = runTest {
        val stops = listOf({ outside.refuses = true }, { outside.why = "somebody uses Totum" })
        stops.forEachIndexed { n, stop ->
            outside.afterAPage = stop
            Reading(this).reader.round(listOf(video("tagged$n", title = "A lamp in a minute #shorts")))
            assertEquals("asked for the length", emptyList<String>(), outside.lengths)
            outside.refuses = false
            outside.why = null
        }
        assertEquals("only the pages count", 2, file.load().lastNight.asks)
        assertEquals(listOf(null, null), file.load().notes.values.map { it.length })

        outside.afterAPage = {}
        Reading(this).reader.round(listOf(video("tagged0", title = "A lamp in a minute #shorts")))
        assertEquals(2 to 1, outside.pages.size to outside.lengths.size)
    }

    @Test
    fun `it stops before the next page when somebody begins to use Totum`() = runTest {
        outside.afterAPage = { if (outside.pages.size == 2) outside.why = "somebody uses Totum" }
        assertEquals("somebody uses Totum", Reading(this).reader.round(videos(5)))
        assertEquals(2, outside.pages.size)
    }

    @Test
    fun `a title with #shorts gets its length asked for once, counts in the night, and is then a short`() = runTest {
        val tagged = video("tagged", title = "A lamp in a minute #shorts")
        val reading = Reading(this)
        reading.reader.round(listOf(tagged, video("plain")))
        assertEquals(listOf(tagged.id.value), outside.lengths)
        assertEquals(MediaContentKind.SHORT, outside.rows.first { it.id == tagged.id }.contentKind)
        assertEquals(3, file.load().lastNight.asks)

        reading.reader.round(listOf(tagged))
        assertEquals(1, outside.lengths.size)
    }

    @Test
    fun `a length that did not come is asked for again a day later, and its page is left alone`() = runTest {
        val tagged = video("tagged", title = "A lamp in a minute #shorts")
        outside.length = null
        Reading(this).reader.round(listOf(tagged))
        Reading(this).reader.round(listOf(tagged))
        assertEquals(1, outside.lengths.size)
        val first = file.load().notes.getValue(tagged.id.value)
        assertEquals(PageOutcome.READ to PageOutcome.FAILED, first.page?.outcome to first.length?.outcome)

        later = 25.hours
        outside.length = 40.seconds
        Reading(this).reader.round(listOf(tagged))
        assertEquals(1 to 2, outside.pages.size to outside.lengths.size)
        assertEquals(MediaContentKind.SHORT, outside.rows.last().contentKind)
        val then = file.load().notes.getValue(tagged.id.value)
        assertEquals("the page was not asked for", first.page, then.page)
        assertEquals(PageOutcome.READ, then.length?.outcome)
    }

    @Test
    fun `a length alone says nothing of the page, neither that it was read nor that it failed again`() = runTest {
        val tagged = video("tagged", title = "A lamp in a minute #shorts")
        outside.answers = false
        Reading(this, PagesLimits(asksANight = 1, betweenMs = 0)).reader.round(listOf(tagged))
        val failed = file.load().notes.getValue(tagged.id.value)
        later = 15.hours
        Reading(this).reader.round(listOf(tagged))
        assertEquals("the next night, before the day is over", 1 to 1, outside.pages.size to outside.lengths.size)
        assertEquals(failed.page, file.load().notes.getValue(tagged.id.value).page)

        val reading = Reading(this)
        val set = video("set", title = "A lamp in a minute #shorts")
        reading.book.setByHand(set) { Said(voices = Voices.ONE) }
        testScheduler.runCurrent()
        reading.reader.round(listOf(set))
        assertEquals(listOf(tagged.id.value, set.id.value), outside.lengths)
        assertFalse(file.load().isRead(set.id))
    }

    @Test
    fun `a long video with #shorts in its title stays what it is`() = runTest {
        outside.length = 20.minutes
        val tagged = video("tagged", title = "Why I stopped making #shorts")
        Reading(this).reader.round(listOf(tagged))
        assertEquals(MediaContentKind.STANDARD, outside.rows.last().contentKind)
    }

    @Test
    fun `the log has no word, title or id`() = runTest {
        outside.words = "A clip from Tuesday."
        Reading(this).reader.round(videos(2))
        assertTrue(logged.isNotEmpty())
        logged.forEach { line ->
            listOf("v0x", "lamp keeper", "Tuesday").forEach { assertFalse("\"$it\" in: $line", it in line) }
        }
    }

    private companion object {
        const val ID_LENGTH = 11
        const val CHANNEL_LENGTH = 22
    }
}
