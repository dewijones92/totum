package com.dewijones92.totum.video

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.LinkRung
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ASlowLinkLowersThePictureTest {

    private val playback = FakePlaybackController()
    private val choices = StreamChoices(deviceLanguages = { listOf("en") })
    private var link: LinkNow? = null
    private var clock = 1_000_000L

    private val resolver = VideoResolver(
        LadderEngine(),
        SkipSegmentSource { emptyList() },
        preferredAudioLanguages = choices::preferredAudioLanguages,
    )
    private val launcher = VideoPlaybackLauncher(
        resolver = resolver,
        playback = playback,
        watchHistory = FakeYouTubeWatchHistory(),
        playHistory = InMemoryPlayHistoryStore(),
        choices = choices,
        clockMs = { clock },
        link = { link },
    )
    private val announced = mutableListOf<PictureRung>()
    private val stepper = LinkStallStepper(
        playing = launcher::playingOnTheLink,
        measuredKbps = { link?.kbps },
        stepDown = launcher::stepDownForLink,
        announce = { announced += it },
        clockMs = { clock },
    )

    private suspend fun play(id: String = FIRST) = launcher.play(listing(id), watch(id))

    private fun height(): String? = playback.lastItem?.mediaUrl?.value?.substringBefore('?')?.substringAfterLast('/')

    private fun state(positionMs: Long, buffering: Boolean, aheadMs: Long = 0, id: String = FIRST) = PlaybackState(
        itemId = MediaItemId(id),
        title = "Video",
        artist = null,
        artworkUrl = null,
        isPlaying = !buffering,
        positionMs = positionMs,
        durationMs = 600_000,
        speed = 1f,
        hasVideo = true,
        isBuffering = buffering,
        wantsToPlay = true,
        bufferedPositionMs = positionMs + aheadMs,
    )

    private fun playsUntil(positionMs: Long, fromMs: Long = 0) {
        for (at in fromMs..positionMs step 1_000) {
            clock += 1_000
            stepper.check(state(at, buffering = false, aheadMs = 20_000))
        }
    }

    private fun stalls(positionMs: Long, seconds: Int = 1, aheadMs: Long = 0) = repeat(seconds) {
        clock += 1_000
        stepper.check(state(positionMs, buffering = true, aheadMs = aheadMs))
    }

    @Test
    fun `with nothing measured, or a fast link, it opens at the best picture`() = runTest {
        play()
        assertEquals("1080", height())
        link = LinkNow(20_000, stalledLately = false)
        play(SECOND)
        assertEquals("1080", height())
    }

    @Test
    fun `a low speed alone lowers nothing, one bad moment gives a low number on a good link`() = runTest {
        link = LinkNow(388, stalledLately = false)
        play()

        assertEquals("1080", height())
    }

    @Test
    fun `after a stall, a link too slow for the best picture opens at one it carries`() = runTest {
        link = LinkNow(3_500, stalledLately = true)
        play()
        assertEquals("720", height())

        link = LinkNow(431, stalledLately = true)
        play(SECOND)
        assertEquals("240", height())
    }

    @Test
    fun `after a stall, a link that carries the best picture still opens at it`() = runTest {
        link = LinkNow(20_000, stalledLately = true)
        play()

        assertEquals("1080", height())
    }

    @Test
    fun `the next start opens at the best picture again once the link carries it, and the log says so`() = runTest {
        play()
        playsUntil(30_000)
        link = LinkNow(1_700, stalledLately = true)
        stalls(30_000)
        assertEquals("480", height())
        play()
        assertEquals("still slow", "480", height())

        Breadcrumbs.clear()
        link = LinkNow(9_500, stalledLately = true)
        play()

        assertEquals("1080", height())
        val logged = Breadcrumbs.snapshot().map { it.message }
        assertTrue(logged.joinToString("\n"), logged.any { "link's ceiling 480p is dropped" in it && "9500kbps" in it })
    }

    @Test
    fun `a lowered start is let go too, and so is one the link's speed says nothing about for ten minutes`() = runTest {
        link = LinkNow(1_700, stalledLately = true)
        play()
        play(SECOND)
        assertEquals("480", height())

        link = LinkNow(9_500, stalledLately = false)
        play()
        assertEquals("1080", height())

        link = null
        play(SECOND)
        assertEquals("not known, and it was slow just now", "480", height())
        clock += 600_000
        play(SECOND)
        assertEquals("1080", height())
    }

    @Test
    fun `what the picture judge lowered stays when the link's ceiling goes`() = runTest {
        play()
        launcher.stepPictureDown(FIRST, idleMs = 10_000, why = "no frames drawn")
        assertEquals("720", height())
        playsUntil(30_000)
        link = LinkNow(400, stalledLately = true)
        stalls(30_000)
        assertEquals("240", height())
        assertEquals(PictureCeiling(720), launcher.pictureCeilingOf(FIRST))

        link = LinkNow(50_000, stalledLately = true)
        play()

        assertEquals("720", height())
    }

    @Test
    fun `looking at what the next start would play lets nothing go`() = runTest {
        play()
        playsUntil(30_000)
        link = LinkNow(1_700, stalledLately = true)
        stalls(30_000)
        link = LinkNow(9_500, stalledLately = true)
        val resolved = checkNotNull(resolver.resolve(watch(FIRST), SourceId("youtube"), asked = "preload"))

        assertEquals("1080", launcher.urlThatWouldPlay(resolved)?.value?.substringBefore('?')?.substringAfterLast('/'))
        assertEquals(LinkRung(480, 1_200), launcher.playingOnTheLink(FIRST))
        link = null
        play()

        assertEquals("480", height())
    }

    @Test
    fun `the first stall on a link too slow for the picture goes to the one it carries, from the same place`() =
        runTest {
            play()
            playsUntil(30_000)
            playback.seekTo(30_000)
            link = LinkNow(1_700, stalledLately = false)

            stalls(30_000)

            assertEquals("480", height())
            assertEquals("the same place", 30_000L, playback.lastStartPositionMs)
            assertEquals(listOf(PictureRung(480)), announced)
            assertTrue(stepper.stalledLately())
        }

    @Test
    fun `on a link that seems fast enough the second stall steps down one`() = runTest {
        play()
        link = LinkNow(50_000, stalledLately = false)
        playsUntil(30_000)
        stalls(30_000)
        assertEquals("1080", height())
        playsUntil(45_000, fromMs = 31_000)

        stalls(45_000)

        assertEquals("720", height())
    }

    @Test
    fun `a picture picked by hand is never lowered for the link`() = runTest {
        play()
        launcher.selectQuality("1080")
        link = LinkNow(400, stalledLately = true)
        playsUntil(30_000)

        stalls(30_000, seconds = 30)
        assertEquals("1080", height())
        play(SECOND)

        assertEquals("1080", height())
        assertEquals(emptyList<PictureRung>(), announced)
    }

    @Test
    fun `a player that stands still with media in hand is not the link`() = runTest {
        play()
        link = LinkNow(400, stalledLately = false)
        playsUntil(30_000)

        stalls(30_000, seconds = 30, aheadMs = 8_000)

        assertEquals("1080", height())
        assertFalse(stepper.stalledLately())
    }

    @Test
    fun `waiting at the start, after a jump, while paused or on a TV is not a stall`() = runTest {
        play()
        link = LinkNow(400, stalledLately = false)
        stalls(0, seconds = 30)
        playsUntil(30_000)
        stalls(400_000, seconds = 3)
        repeat(30) {
            clock += 1_000
            stepper.check(state(400_000, buffering = true).copy(wantsToPlay = false))
            stepper.check(state(400_000, buffering = true).copy(onCastDevice = true))
        }

        assertEquals("1080", height())
    }

    @Test
    fun `it says what the playing picture takes`() = runTest {
        play()

        assertEquals(LinkRung(1080, 4_000), launcher.playingOnTheLink(FIRST))
        assertEquals(null, launcher.playingOnTheLink(SECOND))
    }

    private class LadderEngine : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult {
            val id = url.value.substringAfterLast('=')
            val ladder = listOf(1080 to 4_000, 720 to 2_500, 480 to 1_200, 240 to 300)
            return ExtractionResult.Success(
                MediaMetadata(
                    id = id,
                    title = "Video $id",
                    uploader = null,
                    durationSeconds = 600,
                    thumbnailUrl = null,
                    formats = ladder.map { (height, kbps) -> video(id, height, kbps) } + audio(id),
                ),
            )
        }
    }

    private fun listing(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("youtube"),
        title = "Video $id",
        publishedAt = null,
        duration = null,
        mediaUrl = watch(id),
    )

    private companion object {
        const val FIRST = "aaa"
        const val SECOND = "bbb"

        fun watch(id: String) = HttpUrl.of("https://www.youtube.com/watch?v=$id")

        fun video(id: String, height: Int, kbps: Int) = MediaFormat(
            formatId = "v$height",
            container = "mp4",
            width = height * 16 / 9,
            height = height,
            hasVideo = true,
            hasAudio = false,
            fileSizeBytes = null,
            url = "https://cdn.test/$id/$height?dur=8.0&clen=${kbps * 1_000}",
            videoCodec = "avc1.640028",
        )

        fun audio(id: String) = MediaFormat(
            formatId = "a",
            container = "m4a",
            width = null,
            height = null,
            hasVideo = false,
            hasAudio = true,
            fileSizeBytes = null,
            url = "https://cdn.test/$id/audio",
            audioCodec = "mp4a.40.2",
        )
    }
}
