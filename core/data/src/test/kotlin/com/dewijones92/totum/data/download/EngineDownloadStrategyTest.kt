package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.StatedLoudness
import com.dewijones92.totum.data.loudness.KeptSongLoudness
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.isPermanent
import com.dewijones92.totum.domain.isRefusal
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EngineDownloadStrategyTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val engine = FakeYtDlpEngine()
    private val watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=abc")

    /** A video as it reaches the strategy: the handle carries the watch URL, not mediaUrl. */
    private fun videoItem(url: HttpUrl? = watchUrl) = PlayableItem(
        MediaItem(
            id = MediaItemId("abc"),
            sourceId = SourceId("https://www.youtube.com/@chan"),
            title = "A video",
            publishedAt = null,
            duration = null,
            mediaUrl = null,
        ),
        if (url == null) PlayHandle.Podcast() else PlayHandle.Video(url),
    )

    @Test
    fun `merges through the engine and moves the result onto target`() = runTest {
        engine.registerMedia(watchUrl, FakeYtDlpEngine.sampleMetadata(id = "abc"))
        val target = temp.newFile("out.media")

        val states = EngineDownloadStrategy(engine).download(videoItem(), target, audioOnly = false).toList()

        assertTrue(states.first() is DownloadState.Downloading)
        val done = states.last() as DownloadState.Downloaded
        assertEquals(target.absolutePath, done.localPath)
        assertTrue(target.exists())
        // The temp work directory is cleaned up.
        assertFalse(temp.root.resolve("out.part").exists())
    }

    @Test
    fun `a finished download leaves behind how loud it is`() = runTest {
        val url = HttpUrl.of("https://www.youtube.com/watch?v=aaaaaaaaaaa")
        val loudEngine = object : YtDlpEngine by engine {
            override fun download(request: DownloadRequest): Flow<DownloadEvent> = engine.download(request).map {
                if (it is DownloadEvent.Completed) it.copy(loudness = listOf(StatedLoudness(-20.0, -6.0))) else it
            }
        }
        engine.registerMedia(url, FakeYtDlpEngine.sampleMetadata(id = "aaaaaaaaaaa"))
        val loudness = KeptSongLoudness(temp.newFile("loudness.txt"))

        EngineDownloadStrategy(loudEngine, songLoudness = loudness)
            .download(videoItem(url), temp.newFile("loud.media"), audioOnly = true).toList()

        assertEquals(-20.0, loudness.of(MediaItemId("aaaaaaaaaaa"))!!, 0.0)
    }

    @Test
    fun `reports failure when the item has no url`() = runTest {
        val states = EngineDownloadStrategy(engine)
            .download(videoItem(url = null), temp.newFile("x.media"), audioOnly = false).toList()

        assertTrue(states.single() is DownloadState.Failed)
    }

    @Test
    fun `surfaces an engine failure for an unresolvable video`() = runTest {
        val states = EngineDownloadStrategy(engine)
            .download(videoItem(), temp.newFile("x.media"), audioOnly = false).toList()

        assertTrue(states.last() is DownloadState.Failed)
    }

    @Test
    fun `an audio-only download asks for the sound by itself and records the variant`() = runTest {
        engine.registerMedia(watchUrl, FakeYtDlpEngine.sampleMetadata(id = "abc"))
        val target = temp.newFile("out.media")

        val states = EngineDownloadStrategy(engine).download(videoItem(), target, audioOnly = true).toList()

        assertEquals("ba", engine.lastRequest?.formatId)
        val done = states.last() as DownloadState.Downloaded
        assertTrue("an audio-only file must be marked as such", done.audioOnly)
    }

    @Test
    fun `a video download capped at a height asks yt-dlp for that height, falling back to the best`() = runTest {
        engine.registerMedia(watchUrl, FakeYtDlpEngine.sampleMetadata(id = "abc"))

        EngineDownloadStrategy(
            engine
        ).download(videoItem(), temp.newFile("h.media"), audioOnly = false, maxHeight = 720)
            .toList()

        assertEquals("bv*[height<=720]+ba/b[height<=720]/bv*+ba/b", engine.lastRequest?.formatId)
    }

    private class ThrowingEngine(
        private val error: Throwable,
        private val before: List<DownloadEvent> = emptyList(),
    ) : YtDlpEngine by FakeYtDlpEngine() {
        override fun download(request: DownloadRequest): Flow<DownloadEvent> = flow {
            before.forEach { emit(it) }
            throw error
        }
    }

    private val noSuchTempDir = IllegalStateException(
        "PyException: FileNotFoundError: No usable temporary directory found in ['/data/cache/chaquopy/tmp']",
    )

    @Test
    fun `an engine that throws mid-download ends the download Failed instead of escaping`() = runTest {
        val target = temp.newFile("x.media")

        val states = EngineDownloadStrategy(ThrowingEngine(noSuchTempDir, listOf(DownloadEvent.Started(watchUrl))))
            .download(videoItem(), target, audioOnly = false).toList()

        val failed = states.last() as DownloadState.Failed
        assertTrue("the reason must lead with its emoji: ${failed.reason}", failed.reason.startsWith("❌"))
        assertTrue("the reason names what threw: ${failed.reason}", "IllegalStateException" in failed.reason)
        assertTrue(
            "the reason carries the Python error: ${failed.reason}",
            "No usable temporary directory" in failed.reason
        )
        assertEquals("nothing is emitted after the failure", 1, states.count { it is DownloadState.Failed })
    }

    @Test
    fun `progress already reported is kept when the engine then throws`() = runTest {
        val states = EngineDownloadStrategy(
            ThrowingEngine(
                noSuchTempDir,
                listOf(DownloadEvent.Started(watchUrl), DownloadEvent.Progress(10, 100, 5)),
            ),
        ).download(videoItem(), temp.newFile("p.media"), audioOnly = false).toList()

        assertEquals(DownloadState.Downloading(10, 100), states[1])
        assertTrue(states.last() is DownloadState.Failed)
    }

    @Test
    fun `a throwing engine keeps the work directory so the retry resumes from the bytes held`() = runTest {
        EngineDownloadStrategy(ThrowingEngine(noSuchTempDir))
            .download(videoItem(), temp.newFile("w.media"), audioOnly = false).toList()

        assertTrue(temp.root.resolve("w.part").isDirectory)
    }

    @Test
    fun `a finished file that cannot be put in its place ends the download Failed instead of escaping`() = runTest {
        val target = temp.newFile("gone.media")
        val engine = object : YtDlpEngine by FakeYtDlpEngine() {
            override fun download(request: DownloadRequest): Flow<DownloadEvent> =
                flowOf(DownloadEvent.Completed(temp.root.resolve("never-written.mp4")))
        }

        val states = EngineDownloadStrategy(engine).download(videoItem(), target, audioOnly = false).toList()

        val failed = states.single() as DownloadState.Failed

        assertTrue("the reason must lead with its emoji: ${failed.reason}", failed.reason.startsWith("❌"))
        assertFalse("it can be tried again: ${failed.reason}", failed.isPermanent || failed.isRefusal)
        assertFalse("no half file is left where the finished one belongs", target.exists())
        assertTrue("what was fetched stays for the next try", temp.root.resolve("gone.part").isDirectory)
    }

    @Test
    fun `an engine that cancels is a cancellation and not a failed download`() = runTest {
        val outcome = runCatching {
            EngineDownloadStrategy(ThrowingEngine(CancellationException("stopped")))
                .download(videoItem(), temp.newFile("c.media"), audioOnly = false).toList()
        }

        assertTrue("a cancellation must stay one: $outcome", outcome.exceptionOrNull() is CancellationException)
    }

    @Test
    fun `an engine fault is not mistaken for a permanent failure so it is tried again`() = runTest {
        val failed = EngineDownloadStrategy(ThrowingEngine(noSuchTempDir))
            .download(videoItem(), temp.newFile("t.media"), audioOnly = false).toList().last() as DownloadState.Failed

        assertFalse("a bridge fault says nothing about the video: ${failed.reason}", failed.isPermanent)
        assertFalse(failed.isRefusal)
    }

    @Test
    fun `a download keeps its sponsor segments by default and says so`() = runTest {
        engine.registerMedia(watchUrl, FakeYtDlpEngine.sampleMetadata(id = "abc"))
        val done = EngineDownloadStrategy(engine)
            .download(
                videoItem(),
                temp.newFile("out.media"),
                audioOnly = false
            ).toList().last() as DownloadState.Downloaded
        assertEquals(emptySet<String>(), engine.lastRequest?.sponsorBlockCategories)
        assertFalse(done.sponsorSegmentsCut)
    }

    @Test
    fun `a download asked to cut segments records that it was cut`() = runTest {
        engine.registerMedia(watchUrl, FakeYtDlpEngine.sampleMetadata(id = "abc"))
        val done = EngineDownloadStrategy(engine, sponsorBlockCategories = setOf("sponsor"))
            .download(
                videoItem(),
                temp.newFile("out.media"),
                audioOnly = false
            ).toList().last() as DownloadState.Downloaded
        assertTrue(done.sponsorSegmentsCut)
    }
}
