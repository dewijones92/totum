package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class UpNextSkipsFlowTest {

    private var changes = LogOnChange("advance")

    @Before
    fun setUp() {
        Breadcrumbs.clear()
        changes = LogOnChange("advance")
    }

    @After
    fun tearDown() {
        Breadcrumbs.clear()
    }

    private fun playable(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = "Title $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun queueOf(count: Int, playingAt: Int = 0) =
        QueueSnapshot((0 until count).map { QueueEntry(playable("i$it")) }, playingAt)

    private var finished = emptySet<String>()
    private val passOver: (PlayableItem) -> String? = { if (it.item.id.value in finished) "finished" else null }

    private fun linesAbout(): List<String> =
        Breadcrumbs.snapshot().filter { it.tag == "advance" && it.message.startsWith("up next:") }.map { it.message }

    private fun skips(
        snapshots: Flow<QueueSnapshot>,
        playing: Flow<PlayableItem?>,
        ticks: Flow<Any?>,
        on: CoroutineDispatcher,
        asked: (PlayableItem) -> String? = passOver,
    ) = upNextSkipsFlow(snapshots, playing, ticks, asked, on, changes)

    private fun TestScope.unconfined() = UnconfinedTestDispatcher(testScheduler)

    @Test
    fun `the answer is the one upNextSkips gives for what follows the place`() = runTest {
        finished = setOf("i2", "i4")
        val snapshot = queueOf(6)
        val playing = snapshot.entries[0].item

        val skips = skips(
            MutableStateFlow(snapshot),
            MutableStateFlow(playing),
            MutableStateFlow(Unit),
            unconfined(),
        ).first()

        assertEquals(upNextSkips(snapshot.upNext, playing.item, passOver), skips)
        assertEquals(setOf("i2", "i4"), skips.keys.map { it.value }.toSet())
    }

    @Test
    fun `the walk over the queue is not done on the thread that collects`() {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "up-next-skips-test-worker") }
        val dispatcher = worker.asCoroutineDispatcher()
        val askedOn = mutableSetOf<String>()
        try {
            runBlocking {
                withTimeout(10_000) {
                    skips(
                        MutableStateFlow(queueOf(50)),
                        MutableStateFlow(null),
                        MutableStateFlow(Unit),
                        dispatcher,
                    ) { item ->
                        askedOn += Thread.currentThread().name
                        passOver(item)
                    }.first()
                }
            }
        } finally {
            dispatcher.close()
        }

        assertTrue(askedOn.toString(), askedOn.isNotEmpty())
        assertTrue(askedOn.toString(), askedOn.all { it.startsWith("up-next-skips-test-worker") })
    }

    @Test
    fun `a play state that changes nothing about the count logs nothing and emits nothing`() = runTest {
        val states = MutableStateFlow(0)
        val seen = mutableListOf<Map<MediaItemId, SkipWhy>>()
        val job = launch(unconfined()) {
            skips(MutableStateFlow(queueOf(40)), MutableStateFlow(null), states, unconfined()).collect { seen += it }
        }

        repeat(30) { states.value = it + 1 }
        job.cancel()

        assertEquals("the screen was handed the same answer again", 1, seen.size)
        assertEquals(linesAbout().toString(), 1, linesAbout().size)
    }

    @Test
    fun `an item that becomes finished is a new answer and a new line saying the counts`() = runTest {
        val states = MutableStateFlow(0)
        val seen = mutableListOf<Map<MediaItemId, SkipWhy>>()
        val job = launch(unconfined()) {
            skips(MutableStateFlow(queueOf(40)), MutableStateFlow(null), states, unconfined()).collect { seen += it }
        }

        finished = setOf("i5", "i6")
        states.value = 1
        job.cancel()

        assertEquals(listOf(0, 2), seen.map { it.size })
        val lines = linesAbout()
        assertEquals(lines.toString(), 2, lines.size)
        assertTrue(lines[0], "up next: 0 of 39 will be skipped" in lines[0])
        assertTrue(lines[1], "up next: 2 of 39 will be skipped" in lines[1] && "finished=2" in lines[1])
    }

    @Test
    fun `a changed queue is worked out again`() = runTest {
        val queue = MutableStateFlow(queueOf(10))
        val seen = mutableListOf<Int>()
        val job = launch(unconfined()) {
            skips(queue, MutableStateFlow(null), MutableStateFlow(Unit), unconfined()).collect { seen += it.size }
        }

        finished = setOf("i3")
        queue.value = queueOf(12)
        job.cancel()

        assertEquals(listOf(0, 1), seen)
        assertEquals(2, linesAbout().size)
    }

    @Test
    fun `what plays decides what the other kind is, so a change of the playing item is worked out again`() = runTest {
        val snapshot = queueOf(5)
        val playing = MutableStateFlow<PlayableItem?>(snapshot.entries[0].item)
        val job = launch(unconfined()) {
            skips(MutableStateFlow(snapshot), playing, MutableStateFlow(Unit), unconfined()).collect { }
        }

        playing.value = snapshot.entries[2].item
        job.cancel()

        val lines = linesAbout()
        assertEquals(lines.toString(), 2, lines.size)
        assertNotEquals(lines[0], lines[1])
        assertTrue(lines[1], "playing=i2" in lines[1])
    }

    @Test
    fun `a queue of six thousand seven hundred rows is walked once when the screen starts collecting`() = runTest {
        var asked = 0
        val job = launch(unconfined()) {
            skips(MutableStateFlow(queueOf(6_700)), MutableStateFlow(null), MutableStateFlow(0), unconfined()) { item ->
                asked++
                passOver(item)
            }.collect { }
        }
        val walkedOnce = asked

        job.cancel()

        assertEquals(6_699, walkedOnce)
    }
}
