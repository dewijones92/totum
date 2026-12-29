package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.ONLY_ITS_SOUND
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.isPermanent
import com.dewijones92.totum.domain.saysNoSmallerCopy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class HomeCopyFirstTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")
    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A video", publishedAt = null, duration = null),
        PlayHandle.Video(watch),
    )
    private val homeUrl = HttpUrl.of("https://home.test/fetch/files/abcdefghijk")
    private val fetched = mutableListOf<PlayableItem>()
    private val http = DownloadStrategy { item, target, _ ->
        fetched += item
        flowOf(DownloadState.Downloaded(target.path))
    }
    private val nextUsed = mutableListOf<PlayableItem>()
    private val next = DownloadStrategy { item, _, _ ->
        nextUsed += item
        flowOf(DownloadState.Failed("next"))
    }

    private suspend fun run(copy: HomeCopy?, audioOnly: Boolean) =
        HomeCopyFirst({ copy }, http, next).download(video, File("/t"), audioOnly).toList()

    @Test
    fun `a finished copy at home is copied over plain HTTP, whatever the pillar`() = runTest {
        val states = run(HomeCopy(homeUrl, audioOnly = false), audioOnly = false)
        assertEquals(homeUrl, fetched.single().item.mediaUrl)
        assertEquals(DownloadState.Downloaded("/t", audioOnly = false), states.last())
        assertEquals(emptyList<PlayableItem>(), nextUsed)
    }

    @Test
    fun `a sound-only copy at home never stands in for a video, and none at all goes the usual way`() = runTest {
        run(HomeCopy(homeUrl, audioOnly = true), audioOnly = false)
        run(null, audioOnly = true)
        assertEquals(2, nextUsed.size)
        assertEquals(DownloadState.Downloaded("/t", audioOnly = true), run(HomeCopy(homeUrl, true), true).last())
    }

    private val larger = mutableListOf<LargerThanAsked>()
    private var elsewhere: DownloadState = DownloadState.Downloaded("/elsewhere")

    private suspend fun upTo(asked: Int, held: Int?, item: PlayableItem = video, smallerCopy: Boolean = false) =
        HomeCopyFirst({ HomeCopy(homeUrl, false, held) }, http, { asking, _, _ ->
            nextUsed += asking
            flowOf(elsewhere)
        }, larger::add).download(item, File("/t"), audioOnly = false, maxHeight = asked).let { fetch ->
            if (smallerCopy) withFirmHeight { fetch.toList() } else fetch.toList()
        }

    private val fromHome = listOf(DownloadState.Downloaded("/t"))
    private val fromElsewhere = listOf(DownloadState.Downloaded("/elsewhere"))
    private val enclosure = video.copy(handle = PlayHandle.Podcast())

    @Test
    fun `a copy at home that fits the height asked for is taken, and a taller one is not`() = runTest {
        assertEquals(fromHome, upTo(1080, held = 1080))
        assertEquals(fromHome, upTo(1080, held = 720, smallerCopy = true))
        assertEquals(emptyList<PlayableItem>(), nextUsed)

        assertEquals(fromElsewhere, upTo(1080, held = 2160))
        assertEquals(fromElsewhere, upTo(1080, held = 2160, smallerCopy = true))
        assertEquals(emptyList<LargerThanAsked>(), larger)
    }

    @Test
    fun `a copy at home of a height nobody knows is taken, except when a smaller copy is what was asked for`() =
        runTest {
            assertEquals(fromHome, upTo(1080, held = null))
            assertEquals(fromElsewhere, upTo(1080, held = null, smallerCopy = true))
        }

    @Test
    fun `an automatic download names no height, so it takes the tallest copy at home and asks nobody else`() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val strategy = HomeCopyFirst({ HomeCopy(homeUrl, audioOnly = false, height = 2160) }, http, next, larger::add)

        listOf(false, true).forEach { audioOnly ->
            val manager = DefaultDownloadManager(temp.newFolder(), InMemoryDownloadStore(), strategy, scope)
            withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager.download(video, audioOnly) }
            runCurrent()

            val landed = manager.observeDownloads().first()[video.item.id]
            assertTrue("audioOnly=$audioOnly ended as $landed", landed is DownloadState.Downloaded)
        }

        assertEquals(listOf(homeUrl, homeUrl), fetched.map { it.item.mediaUrl })
        assertEquals(emptyList<PlayableItem>(), nextUsed)
        assertEquals(emptyList<LargerThanAsked>(), larger)
        scope.cancel()
    }

    @Test
    fun `a taller copy at home is better than nothing when it is the only one there is, and that is said`() = runTest {
        assertEquals(fromHome, upTo(1080, held = 2160, item = enclosure))
        assertEquals(emptyList<PlayableItem>(), nextUsed)

        elsewhere = DownloadState.Failed("ERROR: Video unavailable")
        assertEquals(fromHome, upTo(1080, held = 2160))
        assertEquals(
            listOf(LargerThanAsked(enclosure, 2160, 1080), LargerThanAsked(video, 2160, 1080)),
            larger,
        )
    }

    @Test
    fun `a taller copy at home is taken rather than waiting as long as YouTube asks`() = runTest {
        elsewhere = DownloadState.Failed("backing off after a bot check", askAgainAtMs = 3_600_000)

        assertEquals(fromHome, upTo(1080, held = 2160))
    }

    @Test
    fun `a bad connection is not a reason to take the taller copy`() = runTest {
        elsewhere = DownloadState.Failed("Read timed out")

        assertEquals(listOf(elsewhere), upTo(1080, held = 2160))
        assertEquals(emptyList<PlayableItem>(), fetched)
    }

    @Test
    fun `when only the sound is to be had elsewhere, the video at home is taken, and a smaller copy fails`() = runTest {
        elsewhere = DownloadState.Downloaded("/elsewhere", audioOnly = true)

        assertEquals(fromHome, upTo(1080, held = 2160))
        assertEquals(listOf(LargerThanAsked(video, 2160, 1080)), larger)
        assertEquals(listOf(DownloadState.Failed(ONLY_ITS_SOUND)), upTo(1080, held = 2160, smallerCopy = true))
        assertEquals("only the ordinary height took it", 1, fetched.size)
    }

    @Test
    fun `a smaller copy that does not exist is said, and the same file is not copied again`() = runTest {
        val oneSize = upTo(1080, held = 2160, item = enclosure, smallerCopy = true).single() as DownloadState.Failed
        elsewhere = DownloadState.Failed("ERROR: Video unavailable")
        val gone = upTo(1080, held = 2160, smallerCopy = true).single() as DownloadState.Failed

        listOf(oneSize, gone).forEach { said ->
            assertTrue(said.reason, said.saysNoSmallerCopy)
            assertTrue("asking again cannot help", said.isPermanent)
        }
        assertEquals(emptyList<PlayableItem>(), fetched)
    }

    private val aFilmAtHome = HomeCopy(homeUrl, audioOnly = false, height = 1080)
    private val copiesAFilm = DownloadStrategy { _, target, _ ->
        flow {
            target.partialDownload().writeBytes(ByteArray(7))
            emit(DownloadState.Downloading(7, 1_050_000_000))
            emit(DownloadState.Downloaded(target.path))
        }
    }

    @Test
    fun `a film at home that is stopped leaves the parts another route keeps for the next try`() = runTest {
        val target = File(temp.root, "a.media")
        val kept = File(target.engineWorkDir(), "sound.part").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(9))
        }

        val states = withContext(SoundBrake(stops = true) { error("nobody asked, so nobody is told") }) {
            HomeCopyFirst({ aFilmAtHome }, copiesAFilm, next).download(video, target, audioOnly = true).toList()
        }

        assertEquals(listOf(DownloadState.Failed("next")), states)
        assertEquals("the sound begun by another route is gone", 9L, kept.length())
        assertFalse("bytes of the film were kept", target.partialDownload().exists())
    }

    @Test
    fun `a film copied from home for its sound because a person asked is told as one from home`() = runTest {
        val told = mutableListOf<TooBigForItsSound>()

        withContext(SoundBrake(stops = false, told::add)) {
            HomeCopyFirst({ aFilmAtHome }, copiesAFilm, next)
                .download(video, File(temp.root, "b.media"), audioOnly = true).toList()
        }

        assertEquals(listOf(DownloadRoute.FROM_HOME), told.map { it.route })
        assertEquals(emptyList<PlayableItem>(), nextUsed)
    }
}
