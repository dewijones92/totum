package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AFetchStopsWhenItsNetworkIsNotAllowedTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val url = HttpUrl.of("https://www.youtube.com/watch?v=abc")
    private val video = MediaItem(
        id = MediaItemId("abc"),
        sourceId = SourceId("https://www.youtube.com/@chan"),
        title = "A video",
        publishedAt = null,
        duration = null,
        mediaUrl = null,
    )

    private fun aMinuteOfBytes(): Flow<DownloadEvent> = flow {
        for (second in 1..SECONDS) {
            emit(DownloadEvent.Progress(second.toLong(), SECONDS.toLong(), null))
            delay(1_000)
        }
        emit(DownloadEvent.Completed(File("abc.mp4")))
    }

    private suspend fun TestScope.fetched(right: (atSecond: Long) -> FetchRight): List<DownloadEvent> =
        aMinuteOfBytes().fetchedOnlyWhileAllowed("abc") { right(currentTime / 1_000) }.toList()

    private fun waitsForItsNetwork(event: DownloadEvent): Boolean =
        event is DownloadEvent.Failed && WAITS_FOR_ITS_NETWORK in event.reason.toString()

    @Test
    fun `a fetch that is left on mobile data it may not use stops within a second or two`() = runTest {
        val events = fetched { if (it < 5) FetchRight.ALLOWED else FetchRight.NOT_THIS_NETWORK }

        assertTrue("it says what it waits for: ${events.last()}", waitsForItsNetwork(events.last()))
        assertTrue("it went on for ${currentTime}ms", currentTime <= 7_000)
    }

    @Test
    fun `a signal that is gone for a few seconds does not cost a new look-up`() = runTest {
        val events = fetched { if (it in 5..11) FetchRight.NO_SIGNAL else FetchRight.ALLOWED }

        assertTrue("${events.last()}", events.last() is DownloadEvent.Completed)
    }

    @Test
    fun `a signal that stays away ends the fetch so that the row can say it waits`() = runTest {
        val events = fetched { if (it < 5) FetchRight.ALLOWED else FetchRight.NO_SIGNAL }

        assertTrue("${events.last()}", waitsForItsNetwork(events.last()))
        assertTrue("it went on for ${currentTime}ms", currentTime <= 20_000)
    }

    @Test
    fun `a fetch that landed is not called stopped when its network goes with it`() = runTest {
        val landed = flowOf<DownloadEvent>(DownloadEvent.Completed(File("abc.mp4")))

        val events = landed.fetchedOnlyWhileAllowed("abc") { FetchRight.NOT_THIS_NETWORK }.toList()

        assertEquals(1, events.size)
    }

    @Test
    fun `a film whose bytes are all in is put together to the end, whatever the network does`() = runTest {
        for (lost in listOf(FetchRight.NOT_THIS_NETWORK, FetchRight.NO_SIGNAL)) {
            val events = flow<DownloadEvent> {
                emit(DownloadEvent.Progress(900, 900, null))
                delay(PUTTING_TOGETHER_MS)
                emit(DownloadEvent.Completed(File("abc.mp4")))
            }.fetchedOnlyWhileAllowed("abc") { lost }.toList()

            assertTrue("$lost: ${events.last()}", events.last() is DownloadEvent.Completed)
        }
    }

    @Test
    fun `the sound that comes after the whole picture is stopped on a network it may not use`() = runTest {
        var soundBegan = 0L
        val events = flow<DownloadEvent> {
            emit(DownloadEvent.Progress(900, 900, null))
            delay(5_000)
            soundBegan = currentTime
            aMinuteOfBytes().collect { emit(it) }
        }.fetchedOnlyWhileAllowed("abc") {
            if (currentTime < 2_000) FetchRight.ALLOWED else FetchRight.NOT_THIS_NETWORK
        }.toList()

        assertTrue("${events.last()}", waitsForItsNetwork(events.last()))
        assertTrue("the sound went on for ${currentTime - soundBegan}ms", currentTime - soundBegan <= 2_000)
    }

    @Test
    fun `an engine that answers the stop with an exception of its own still waits for its network`() = runTest {
        val breaksWhenStopped = flow<DownloadEvent> {
            emit(DownloadEvent.Progress(1, SECONDS.toLong(), null))
            try {
                awaitCancellation()
            } catch (_: CancellationException) {
                throw IOException("the pipe to the engine was closed")
            }
        }

        val events = breaksWhenStopped.fetchedOnlyWhileAllowed("abc") {
            if (currentTime < 5_000) FetchRight.ALLOWED else FetchRight.NOT_THIS_NETWORK
        }.toList()

        assertEquals("$events", 2, events.size)
        assertTrue("${events.last()}", waitsForItsNetwork(events.last()))
    }

    @Test
    fun `the engine's half file is kept for when the network is back`() = runTest {
        val engine = object : YtDlpEngine by FakeYtDlpEngine() {
            override fun download(request: DownloadRequest): Flow<DownloadEvent> = flow {
                File(request.targetDirectory, "abc.mp4.part").writeBytes(ByteArray(1_000))
                aMinuteOfBytes().collect { emit(it) }
            }
        }

        var looks = 0
        val leavesWifi = { if (looks++ == 0) FetchRight.ALLOWED else FetchRight.NOT_THIS_NETWORK }

        val states = EngineDownloadStrategy(engine)
            .download(PlayableItem(video, PlayHandle.Video(url)), File(temp.root, "out.media"), false)
            .flowOn(FetchPermit(leavesWifi))
            .toList()

        val last = states.last()
        assertTrue("$last", last is DownloadState.Failed && WAITS_FOR_ITS_NETWORK in last.reason)
        assertEquals(listOf("abc.mp4.part"), File(temp.root, "out.part").list()?.toList())
    }

    @Test
    fun `a network that comes and goes does not use up the download's tries`() = runTest {
        val store = InMemoryDownloadStore()
        var fetches = 0
        val strategy = DownloadStrategy { _, target, _ ->
            val stopped = DownloadState.Failed("Network(detail=$WAITS_FOR_ITS_NETWORK)")
            flowOf(if (++fetches <= TIMES_AWAY) stopped else DownloadState.Downloaded(target.absolutePath))
        }
        val manager = DefaultDownloadManager(temp.root, store, strategy, backgroundScope, clockMs = { currentTime })

        manager.download(video.copy(mediaUrl = url))
        runCurrent()

        assertEquals(TIMES_AWAY + 1, fetches)
        assertTrue("${store.get(video.id)}", store.get(video.id) is DownloadState.Downloaded)
    }

    private companion object {
        const val SECONDS = 60
        const val TIMES_AWAY = 10
        const val PUTTING_TOGETHER_MS = 60_000L
    }
}
