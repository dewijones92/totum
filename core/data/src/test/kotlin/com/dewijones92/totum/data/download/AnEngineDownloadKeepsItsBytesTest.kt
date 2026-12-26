package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AnEngineDownloadKeepsItsBytesTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val url = HttpUrl.of("https://www.youtube.com/watch?v=abc")

    private val item = PlayableItem(
        MediaItem(
            id = MediaItemId("abc"),
            sourceId = SourceId("https://www.youtube.com/@chan"),
            title = "A video",
            publishedAt = null,
            duration = null,
            mediaUrl = null,
        ),
        PlayHandle.Video(url),
    )

    private class ScriptedEngine(
        private val script: suspend (DownloadRequest) -> List<DownloadEvent>,
    ) : YtDlpEngine by FakeYtDlpEngine() {
        val directoriesSeen = mutableListOf<File>()
        val partialsFoundAtStart = mutableListOf<List<String>>()

        override fun download(request: DownloadRequest): Flow<DownloadEvent> = flow {
            directoriesSeen += request.targetDirectory
            partialsFoundAtStart += request.targetDirectory.listFiles().orEmpty().map { it.name }
            script(request).forEach { emit(it) }
        }
    }

    private fun failing(
        reason: ExtractionResult.Failure,
        leave: String = "video.f137.mp4.part",
        askAgainAtMs: Long? = null,
    ) =
        ScriptedEngine { request ->
            request.targetDirectory.mkdirs()
            File(request.targetDirectory, leave).writeBytes(ByteArray(4096))
            listOf(DownloadEvent.Started(request.url), DownloadEvent.Failed(reason, askAgainAtMs))
        }

    private val workDir get() = File(temp.root, "out.part")

    @Test
    fun `a timeout leaves the bytes fetched so far for the next attempt`() = runTest {
        val engine = failing(ExtractionResult.Failure.Network("Read timed out. (read timeout=45)"))

        val states = EngineDownloadStrategy(engine).download(item, File(temp.root, "out.media"), false).toList()

        assertTrue(states.last() is DownloadState.Failed)
        assertEquals(listOf("video.f137.mp4.part"), workDir.list()?.toList())
    }

    @Test
    fun `an attempt that follows a timeout finds the earlier bytes where it will look`() = runTest {
        val engine = failing(ExtractionResult.Failure.Network("connection reset by peer"))
        val strategy = EngineDownloadStrategy(engine)
        val target = File(temp.root, "out.media")

        strategy.download(item, target, false).toList()
        strategy.download(item, target, false).toList()

        assertEquals(listOf(emptyList<String>(), listOf("video.f137.mp4.part")), engine.partialsFoundAtStart)
    }

    @Test
    fun `a failure that can never succeed takes the held bytes away`() = runTest {
        val engine = failing(
            ExtractionResult.Failure.Extractor("Join this channel to get access to members-only content"),
        )

        val states = EngineDownloadStrategy(engine).download(item, File(temp.root, "out.media"), false).toList()

        assertTrue(states.last() is DownloadState.Failed)
        assertFalse(workDir.exists())
    }

    @Test
    fun `being told to wait keeps the held bytes, though it says unavailable, and carries until when`() =
        runTest {
            val told = ExtractionResult.Failure.Extractor(
                "Video unavailable. This content isn't available, try again later. " +
                    "The current session has been rate-limited by YouTube for up to an hour.",
            )
            val strategy = EngineDownloadStrategy(failing(told, askAgainAtMs = 60_000))

            val last = strategy.download(item, File(temp.root, "out.media"), false).toList().last()

            assertEquals(60_000L, (last as DownloadState.Failed).askAgainAtMs)
            assertEquals(DownloadFailureCause.TOLD_TO_WAIT, last.cause)
            assertEquals(listOf("video.f137.mp4.part"), workDir.list()?.toList())
        }

    @Test
    fun `running out of space takes the held bytes away`() = runTest {
        val engine = failing(ExtractionResult.Failure.Extractor("[Errno 28] No space left on device"))

        EngineDownloadStrategy(engine).download(item, File(temp.root, "out.media"), false).toList()

        assertFalse(workDir.exists())
    }

    @Test
    fun `a finished download takes the work directory away`() = runTest {
        val engine = ScriptedEngine { request ->
            request.targetDirectory.mkdirs()
            val file = File(request.targetDirectory, "abc.mp4").apply { writeBytes(ByteArray(1)) }
            listOf(DownloadEvent.Started(request.url), DownloadEvent.Completed(file))
        }

        val states = EngineDownloadStrategy(engine).download(item, File(temp.root, "out.media"), false).toList()

        assertTrue(states.last() is DownloadState.Downloaded)
        assertFalse(workDir.exists())
    }

    @Test
    fun `bytes nobody has touched for a week are dropped rather than resumed`() = runTest {
        val old = workDir.apply { mkdirs() }
        File(old, "video.f137.mp4.part").apply {
            writeBytes(ByteArray(10))
            setLastModified(NOW - 8 * DAY)
        }
        val engine = ScriptedEngine { request -> listOf(DownloadEvent.Started(request.url)) }

        EngineDownloadStrategy(engine, clockMs = { NOW }).download(item, File(temp.root, "out.media"), false).toList()

        assertEquals(listOf(emptyList<String>()), engine.partialsFoundAtStart)
    }

    @Test
    fun `bytes touched yesterday are kept`() = runTest {
        val recent = workDir.apply { mkdirs() }
        File(recent, "video.f137.mp4.part").apply {
            writeBytes(ByteArray(10))
            setLastModified(NOW - DAY)
        }
        val engine = ScriptedEngine { request -> listOf(DownloadEvent.Started(request.url)) }

        EngineDownloadStrategy(engine, clockMs = { NOW }).download(item, File(temp.root, "out.media"), false).toList()

        assertEquals(listOf(listOf("video.f137.mp4.part")), engine.partialsFoundAtStart)
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
        const val NOW = 1_800_000_000_000L
    }
}
