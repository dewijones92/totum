package com.dewijones92.totum.durations

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.video.LengthCheck
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class LengthBackfillTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var clock = 1_000_000L
    private var unmetered = true
    private val asked = mutableListOf<String>()
    private val askedInside = mutableListOf<String?>()
    private val written = mutableListOf<MediaItem>()
    private var freeAnswer: Duration? = null
    private var answer: (MediaItem) -> LengthCheck = { LengthCheck.Known(1500, wasLive = false, via = "test") }
    private var hold: CompletableDeferred<Unit>? = null
    private var concurrent = 0
    private var mostConcurrent = 0

    private fun item(n: Int, kind: MediaContentKind = MediaContentKind.STANDARD): MediaItem {
        val id = "vid%08d".format(n)
        return MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("channel:rss"),
            title = "Video $n",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
            contentKind = kind,
        )
    }

    private fun backfill(scope: CoroutineScope, limits: BackfillLimits = BackfillLimits()): LengthBackfill {
        val lengths = VideoLengths(
            File(folder.root, "lengths.json"),
            ask = { video ->
                asked += video.id.value
                askedInside += currentCoroutineContext()[CoroutineName]?.name
                concurrent++
                mostConcurrent = maxOf(mostConcurrent, concurrent)
                hold?.await()
                concurrent--
                answer(video)
            },
            now = { clock },
        )
        return LengthBackfill(
            lengths = lengths,
            free = { freeAnswer },
            unmetered = { unmetered },
            onLearned = { written += it },
            scope = scope,
            limits = limits,
            now = { clock },
            gate = CoroutineName("the polite gate"),
            io = EmptyCoroutineContext,
        )
    }

    @Test
    fun `a row shown without a length gets one from the back-fill and the item is written back`() = runTest {
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1))
        eventually("the write-back") { written.size == 1 }

        assertEquals(25.minutes, fill.known.value["vid00000001"])
        assertEquals(listOf(25.minutes), written.map { it.duration })
        assertEquals(listOf("vid00000001"), written.map { it.id.value })
    }

    @Test
    fun `a video that says shorts in its title is written back as a short once its length says so too`() = runTest {
        answer = { video -> LengthCheck.Known(if ("1" in video.title) 40 else 1500, wasLive = false, via = "test") }
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1).copy(title = "Tin boat 1 #shorts"))
        fill.rowShown(item(2).copy(title = "Tin boat 2 #shorts"))
        eventually("both write-backs") { written.size == 2 }

        assertEquals(
            mapOf("vid00000001" to MediaContentKind.SHORT, "vid00000002" to MediaContentKind.STANDARD),
            written.associate { it.id.value to it.contentKind },
        )
    }

    @Test
    fun `every ask goes through the polite gate`() = runTest {
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1))
        fill.rowShown(item(2))
        eventually("two asks") { asked.size == 2 }

        assertEquals(listOf<String?>("the polite gate", "the polite gate"), askedInside)
    }

    @Test
    fun `never more than four asks are in flight, however many rows are shown`() = runTest {
        hold = CompletableDeferred()
        val fill = backfill(backgroundScope, BackfillLimits(unmeteredAsks = 100))

        (1..12).forEach { fill.rowShown(item(it)) }
        eventually("four asks in flight") { asked.size == 4 }
        quiet { asked.size }
        assertEquals(4, mostConcurrent)
        assertEquals(4, asked.size)

        hold?.complete(Unit)
        eventually("all twelve") { fill.known.value.size == 12 }

        assertEquals(12, asked.size)
        assertEquals(4, mostConcurrent)
    }

    @Test
    fun `the newest rows are asked first, the ones scrolled past wait`() = runTest {
        hold = CompletableDeferred()
        val fill = backfill(backgroundScope)

        (1..6).forEach { fill.rowShown(item(it)) }
        eventually("four asks") { asked.size == 4 }
        quiet { asked.size }

        assertEquals(setOf("vid00000006", "vid00000005", "vid00000004", "vid00000003"), asked.toSet())
        hold?.complete(Unit)
    }

    @Test
    fun `a row scrolled away before the settle delay is never asked`() = runTest {
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1))
        fill.rowShown(item(2))
        fill.rowGone("vid00000001")
        eventually("the one row") { asked.isNotEmpty() }
        quiet { asked.size }

        assertEquals(listOf("vid00000002"), asked)
        assertNull(fill.known.value["vid00000001"])
    }

    @Test
    fun `asks stop at the window cap on Wi-Fi and resume in the next window`() = runTest {
        val fill = backfill(backgroundScope, BackfillLimits(unmeteredAsks = 5, meteredAsks = 2))

        (1..9).forEach { fill.rowShown(item(it)) }
        eventually("five asks") { asked.size == 5 }
        quiet { asked.size }
        assertEquals(5, asked.size)

        clock += 11.minutes.inWholeMilliseconds
        fill.rowShown(item(10))
        eventually("asks in the next window") { asked.size > 5 }
    }

    @Test
    fun `stopping at the cap is logged once in a window`() {
        Breadcrumbs.clear()
        val window = AskWindow(BackfillLimits(windowMs = 1_000), { true }, { clock })
        fun lines() = Breadcrumbs.snapshot().count { "not asking for" in it.message }

        window.logOver(waiting = 3)
        window.logOver(waiting = 4)
        assertEquals("the first time it stops is the one worth reading", 1, lines())

        clock += 1_000
        window.logOver(waiting = 5)
        assertEquals(2, lines())
    }

    @Test
    fun `on mobile data the window cap is the smaller one`() = runTest {
        unmetered = false
        val fill = backfill(backgroundScope, BackfillLimits(unmeteredAsks = 50, meteredAsks = 2))

        (1..9).forEach { fill.rowShown(item(it)) }
        eventually("two asks") { asked.size == 2 }
        quiet { asked.size }

        assertEquals(2, asked.size)
    }

    @Test
    fun `a length a feed or an earlier look-up already stored costs no ask`() = runTest {
        freeAnswer = 12.minutes
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1))
        eventually("the write-back") { written.size == 1 }

        assertTrue(asked.isEmpty())
        assertEquals(12.minutes, fill.known.value["vid00000001"])
        assertEquals(listOf(12.minutes), written.map { it.duration })
    }

    @Test
    fun `a length is fetched once, a second sighting reads the kept one`() = runTest {
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1))
        eventually("the write-back") { written.size == 1 }
        fill.rowShown(item(1))
        quiet { listOf(asked.size, written.size) }

        assertEquals(1, asked.size)
        assertEquals(1, written.size)
    }

    @Test
    fun `a live stream and a row that already has a length are never asked`() = runTest {
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1, MediaContentKind.LIVE))
        fill.rowShown(item(2).copy(duration = 90.seconds))
        quiet { asked.size }

        assertTrue(asked.isEmpty())
        assertTrue(fill.known.value.isEmpty())
    }

    @Test
    fun `a stream that is on now is held back and nothing is written`() = runTest {
        answer = { LengthCheck.LiveNow("test") }
        val fill = backfill(backgroundScope)

        fill.rowShown(item(1))
        eventually("the ask") { asked.size == 1 }
        quiet { listOf(asked.size, written.size) }

        assertEquals(1, asked.size)
        assertTrue(written.isEmpty())
        assertNull(fill.known.value["vid00000001"])
    }

    @Test
    fun `a failing write-back does not lose the length`() = runTest {
        val lengths = VideoLengths(
            File(folder.root, "other.json"),
            ask = { LengthCheck.Known(600, wasLive = false, via = "test") },
            now = { clock },
        )
        val fill = LengthBackfill(
            lengths,
            free = { null },
            unmetered = { true },
            onLearned = { error("disk full") },
            scope = backgroundScope,
            now = { clock },
            gate = CoroutineName("g"),
            io = EmptyCoroutineContext,
        )

        fill.rowShown(item(1))
        eventually("the length") { fill.known.value.isNotEmpty() }

        assertEquals(10.minutes, fill.known.value["vid00000001"])
    }

    @Test
    fun `the repairer and a row asking about one video at once share one ask`() = runTest {
        hold = CompletableDeferred()
        val fill = backfill(backgroundScope)

        val repairer = backgroundScope.async { fill.lengthOf(item(1)) }
        val row = backgroundScope.async { fill.lengthOf(item(1)) }
        eventually("an ask") { asked.isNotEmpty() }
        quiet { asked.size }
        hold?.complete(Unit)
        eventually("both answered") { repairer.isCompleted && row.isCompleted }

        assertEquals(25.minutes, repairer.getCompleted())
        assertEquals(25.minutes, row.getCompleted())
        assertEquals(listOf("vid00000001"), asked)
    }

    @Test
    fun `the summary counts every row shown since launch, even one filled and gone`() = runTest {
        Vitals.clear()
        val fill = backfill(backgroundScope)

        (1..3).forEach { fill.rowShown(item(it)) }
        eventually("all three filled") { fill.known.value.size == 3 }
        (1..3).forEach { fill.rowGone("vid%08d".format(it)) }
        eventually("a summary") { Vitals.snapshot()["durations.summary"] != null }

        val summary = Vitals.snapshot()["durations.summary"].orEmpty()
        assertTrue(summary, summary.startsWith("0 of 3 rows shown since launch still unknown"))
    }

    @Test
    fun `a length the player learned is kept and written back once`() = runTest {
        val fill = backfill(backgroundScope)

        fill.learn(item(1), 42.minutes, via = "the player")
        fill.learn(item(1), 42.minutes, via = "the player")

        assertEquals(42.minutes, fill.known.value["vid00000001"])
        assertEquals(listOf(42.minutes), written.map { it.duration })
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a length the player learned never overwrites one the item already had`() = runTest {
        val fill = backfill(backgroundScope)

        fill.learn(item(1).copy(duration = 10.minutes), 42.minutes, via = "the player")

        assertTrue(written.isEmpty())
    }
}
