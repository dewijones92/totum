package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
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

/**
 * Switching between Listen and Watch must not restart a single-stream item.
 *
 * Dewi, 2026-08-02: *"listen mode is a bit weird with torrents??"*. A torrent is one file
 * carrying both tracks, so there is no audio stream to switch to and no quality ladder to move
 * within — but Watch re-prepared the media anyway. Report 0.1.317 caught it: toggling the mode
 * on a Pond Show episode restarted it at 20ms from 5876ms, repeatedly, and the video decoded on
 * regardless because there was only ever the one stream.
 */
class ListenModeSingleStreamTest {

    private val playback = FakePlaybackController()

    /** One stream, both tracks — a torrent, or a podcast enclosure. */
    private class SingleStreamEngine : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl) = ExtractionResult.Success(
            MediaMetadata(
                id = "one-stream",
                title = "S01E01",
                uploader = null,
                durationSeconds = 1_400,
                thumbnailUrl = null,
                // Muxed, and the ONLY format: no audio-only sibling to switch to.
                formats = listOf(
                    MediaFormat(
                        "0", "mkv", null, null, hasVideo = true, hasAudio = true,
                        fileSizeBytes = null, url = "https://home.test/ts/stream/S01E01.mkv",
                        videoCodec = "hvc1", audioCodec = "mp4a",
                    ),
                ),
            ),
        )
    }

    private fun launcher() = VideoPlaybackLauncher(
        resolver = VideoResolver(SingleStreamEngine(), SkipSegmentSource { emptyList() }),
        playback = playback,
        watchHistory = FakeYouTubeWatchHistory(),
        playHistory = InMemoryPlayHistoryStore(),
    )

    private val watchUrl = HttpUrl.of("https://home.test/ts/stream/S01E01.mkv")

    /**
     * The listing that was tapped, which is now what `play` takes.
     *
     * It takes the item rather than a bare URL because a resolution has nothing to say about view
     * counts or publication dates, and building a fresh item from one dropped both — see
     * `MediaItem.withStreamFrom`.
     */
    private val listing = MediaItem(
        id = MediaItemId("one-stream"),
        sourceId = SourceId("torrent"),
        title = "S01E01",
        publishedAt = null,
        duration = null,
        mediaUrl = watchUrl,
    )

    @Test
    fun `switching to watch does not re-prepare a single-stream item`() = runTest {
        val launcher = launcher()
        launcher.play(listing, watchUrl)
        val afterPlay = playback.played.size

        launcher.watch()

        assertEquals("watch must not replay a one-stream item", afterPlay, playback.played.size)
    }

    @Test
    fun `switching to listen on a single-stream video turns the picture off and Watch brings it back`() = runTest {
        val launcher = launcher()
        launcher.play(listing, watchUrl)
        playback.seekTo(SEEK_MS)
        assertTrue(launcher.quality.value.canListen)
        assertFalse(launcher.quality.value.listening)
        assertFalse(playback.lastAudioOnly)

        launcher.listen()
        val afterListen = playback.played.size
        assertTrue(launcher.quality.value.listening)
        assertTrue(playback.lastAudioOnly)
        assertEquals(SEEK_MS, playback.lastStartPositionMs)

        launcher.listen()
        assertEquals("listening again must not re-prepare", afterListen, playback.played.size)

        playback.seekTo(WATCH_SEEK_MS)
        launcher.watch()
        assertFalse(launcher.quality.value.listening)
        assertFalse(playback.lastAudioOnly)
        assertEquals(WATCH_SEEK_MS, playback.lastStartPositionMs)
    }

    @Test
    fun `playing a single-stream video while already listening to another starts it with picture off`() = runTest {
        val firstUrl = HttpUrl.of("https://home.test/watch/first")
        val firstListing = MediaItem(
            id = MediaItemId("first-video"),
            sourceId = SourceId("channel"),
            title = "First clip",
            publishedAt = null,
            duration = null,
            mediaUrl = firstUrl,
        )
        val engine = object : YtDlpEngine by FakeYtDlpEngine() {
            override suspend fun extract(url: HttpUrl): ExtractionResult = when (url) {
                firstUrl -> ExtractionResult.Success(
                    MediaMetadata(
                        id = "first-video",
                        title = "First clip",
                        uploader = null,
                        durationSeconds = DURATION_SECONDS,
                        thumbnailUrl = null,
                        formats = listOf(
                            muxedFormat("v1", "https://cdn.test/first-video.mp4"),
                            MediaFormat(
                                "a1",
                                "m4a",
                                null,
                                null,
                                hasVideo = false,
                                hasAudio = true,
                                fileSizeBytes = AUDIO_BYTES,
                                url = "https://cdn.test/first-audio.m4a",
                                audioCodec = "mp4a.40.2",
                            ),
                        ),
                    ),
                )
                else -> SingleStreamEngine().extract(url)
            }
        }
        val launcher = VideoPlaybackLauncher(
            resolver = VideoResolver(engine, SkipSegmentSource { emptyList() }),
            playback = playback,
            watchHistory = FakeYouTubeWatchHistory(),
            playHistory = InMemoryPlayHistoryStore(),
            audioPreferred = { true },
        )

        assertTrue(launcher.play(firstListing, firstUrl))
        assertEquals(listOf("first-video"), playback.played)
        assertTrue(launcher.quality.value.listening)

        assertTrue(launcher.play(listing, watchUrl, startPositionMs = SEEK_MS))
        assertEquals(listOf("first-video", "one-stream"), playback.played)
        assertTrue(playback.lastAudioOnly)
        assertEquals(SEEK_MS, playback.lastStartPositionMs)
        assertTrue(launcher.quality.value.listening)
        assertTrue(launcher.quality.value.canListen)

        val playsAfterSecond = playback.played.size
        launcher.listen()
        assertEquals(playsAfterSecond, playback.played.size)
    }

    @Test
    fun `switching audio track while listening to a muxed-only video replays the chosen track with picture off`() =
        runTest {
            val muxedUrl = HttpUrl.of("https://home.test/watch/muxed-tracks")
            val muxedListing = MediaItem(
                id = MediaItemId("muxed-tracks"),
                sourceId = SourceId("channel"),
                title = "Muxed clip",
                publishedAt = null,
                duration = null,
                mediaUrl = muxedUrl,
            )
            val engine = object : YtDlpEngine by FakeYtDlpEngine() {
                override suspend fun extract(url: HttpUrl) = ExtractionResult.Success(
                    MediaMetadata(
                        id = "muxed-tracks",
                        title = "Muxed clip",
                        uploader = null,
                        durationSeconds = DURATION_SECONDS,
                        thumbnailUrl = null,
                        formats = listOf(
                            muxedFormat("en", "https://cdn.test/muxed-en.mp4", "en-US", ORIGINAL_SCORE),
                            muxedFormat("de", "https://cdn.test/muxed-de.mp4", "de-DE", DUB_SCORE),
                        ),
                    ),
                )
            }
            val launcher = VideoPlaybackLauncher(
                resolver = VideoResolver(
                    engine,
                    SkipSegmentSource { emptyList() },
                    preferredAudioLanguages = { listOf("en") },
                ),
                playback = playback,
                watchHistory = FakeYouTubeWatchHistory(),
                playHistory = InMemoryPlayHistoryStore(),
            )

            assertTrue(launcher.play(muxedListing, muxedUrl))
            launcher.listen()
            playback.seekTo(SEEK_MS)
            val playsBeforeSwitch = playback.played.size

            launcher.selectAudioTrack("de-DE")

            assertEquals(playsBeforeSwitch + 1, playback.played.size)
            assertEquals("https://cdn.test/muxed-de.mp4", playback.lastItem?.mediaUrl?.value)
            assertTrue(playback.lastAudioOnly)
            assertEquals(SEEK_MS, playback.lastStartPositionMs)
            assertTrue(launcher.quality.value.listening)
            assertEquals("de-DE", launcher.quality.value.audioLanguage)
        }

    private fun muxedFormat(
        id: String,
        url: String,
        language: String? = null,
        languagePreference: Int? = null,
    ) = MediaFormat(
        id,
        "mp4",
        VIDEO_WIDTH,
        VIDEO_HEIGHT,
        hasVideo = true,
        hasAudio = true,
        fileSizeBytes = null,
        url = url,
        videoCodec = "avc1.640028",
        audioCodec = "mp4a.40.2",
        language = language,
        languagePreference = languagePreference,
    )

    private companion object {
        const val SEEK_MS = 12_000L
        const val WATCH_SEEK_MS = 18_000L
        const val DURATION_SECONDS = 1_400L
        const val VIDEO_WIDTH = 1_280
        const val VIDEO_HEIGHT = 720
        const val AUDIO_BYTES = 1_000L
        const val ORIGINAL_SCORE = 10
        const val DUB_SCORE = -1
    }
}
