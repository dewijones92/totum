package com.dewijones92.totum.playback

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayRoute
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.related.RelatedResult
import com.dewijones92.totum.innertube.related.fake.FakeYouTubeRelated
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RelatedAfterQueueTest {

    private inner class Rig(test: TestScope) {
        val playback = FakePlaybackController()
        val engine = FakeYtDlpEngine().apply {
            registerMedia(VIDEO_URL, FakeYtDlpEngine.sampleMetadata(VIDEO_ID))
            registerMedia(SONG_URL, FakeYtDlpEngine.sampleMetadata(SONG_ID))
            registerMedia(NEXT_URL, FakeYtDlpEngine.sampleMetadata(NEXT_ID))
        }
        val related = FakeYouTubeRelated(
            RelatedResult.Success(
                listOf(
                    FeedVideo(
                        videoId = NEXT_ID,
                        title = "Next video",
                        author = "Sample channel",
                        durationSeconds = LENGTH_SECONDS,
                        thumbnailUrl = null,
                        watchUrl = NEXT_URL,
                    ),
                ),
            ),
        )
        val queue = PlaybackQueue(
            playback,
            VideoPlaybackLauncher(
                VideoResolver(engine, SkipSegmentSource { emptyList() }),
                playback,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            test.backgroundScope,
            lookUpKaraoke = { route ->
                val item = route.playable.item.copy(mediaUrl = HttpUrl.of("https://songs.example/media/with.mp4"))
                PlayRoute.AudioStream(route.playable.copy(item = item), viaAudioOnlyUrl = route.soundOnly)
            },
        )
        init {
            AutoAdvancer(
                events = playback.events,
                advance = { queue.continueInKind() },
                whenQueueEmpty = { playRelatedAfterQueue(queue, related, NotForMe()) },
                isEnabled = { true },
                scope = test.backgroundScope,
            ).start()
        }
    }

    @Test
    fun `finishing a karaoke song at the end of the queue never asks YouTube for related videos`() = runTest {
        val rig = Rig(this)
        val song = requireNotNull(KaraokeSongId.parse("tin-boat"))
        val karaoke = PlayableItem(
            MediaItem(
                id = KaraokeIds.id(song),
                sourceId = KaraokeIds.SOURCE,
                title = "Tin boat",
                publishedAt = null,
                duration = null,
                author = "Nobody",
                thumbnailUrl = KaraokeIds.picture(song),
                contentKind = MediaContentKind.MUSIC,
            ),
            PlayHandle.Karaoke(song),
        )

        assertTrue(rig.queue.playNow(karaoke))
        runCurrent()
        rig.playback.endCurrent()
        runCurrent()

        assertEquals(emptyList<String>(), rig.related.requests)
        assertEquals(listOf("karaoke:tin-boat"), rig.playback.played)
    }

    @Test
    fun `finishing a podcast or local video at the end of the queue never asks YouTube`() = runTest {
        val rig = Rig(this)
        val podcast = PlayableItem(
            MediaItem(
                id = MediaItemId("podcast:ep-1"),
                sourceId = SourceId("feed-1"),
                title = "Episode one",
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://audio.example/ep-1.mp3"),
            ),
            PlayHandle.Podcast(),
        )
        val local = PlayableItem(
            MediaItem(
                id = MediaItemId("phone:video:7.abc"),
                sourceId = SourceId("phone"),
                title = "Home clip",
                publishedAt = null,
                duration = null,
            ),
            PlayHandle.LocalVideo("/storage/emulated/0/Movies/clip.mp4"),
        )

        assertTrue(rig.queue.playNow(podcast))
        runCurrent()
        rig.playback.endCurrent()
        runCurrent()
        rig.queue.clear()
        runCurrent()
        assertTrue(rig.queue.playNow(local))
        runCurrent()
        rig.playback.endCurrent()
        runCurrent()

        assertEquals(emptyList<String>(), rig.related.requests)
    }

    @Test
    fun `finishing a YouTube video at the end of the queue asks YouTube and plays the related video`() = runTest {
        val rig = Rig(this)
        val video = PlayableItem(
            MediaItem(
                id = MediaItemId(VIDEO_ID),
                sourceId = SourceId("yt"),
                title = "First video",
                publishedAt = null,
                duration = null,
                mediaUrl = VIDEO_URL,
            ),
            PlayHandle.Video(VIDEO_URL),
        )

        assertTrue(rig.queue.playNow(video))
        runCurrent()
        rig.playback.endCurrent()
        runCurrent()

        assertEquals(listOf(VIDEO_ID), rig.related.requests)
        assertEquals(listOf(VIDEO_ID, NEXT_ID), rig.playback.played)
    }

    @Test
    fun `finishing a YouTube Music song at the end of the queue still asks YouTube`() = runTest {
        val rig = Rig(this)
        val song = PlayableItem(
            MediaItem(
                id = MediaItemId(SONG_ID),
                sourceId = SourceId("music"),
                title = "Made up song",
                publishedAt = null,
                duration = null,
                mediaUrl = SONG_URL,
                contentKind = MediaContentKind.MUSIC,
            ),
            PlayHandle.Video(SONG_URL),
        )

        assertTrue(rig.queue.playNow(song))
        runCurrent()
        rig.playback.endCurrent()
        runCurrent()

        assertEquals(listOf(SONG_ID), rig.related.requests)
        assertEquals(listOf(SONG_ID, NEXT_ID), rig.playback.played)
    }

    private companion object {
        const val LENGTH_SECONDS = 90L
        const val VIDEO_ID = "ytVid000001"
        const val SONG_ID = "ytSong00001"
        const val NEXT_ID = "ytVid000002"
        val VIDEO_URL = HttpUrl.of("https://www.youtube.com/watch?v=$VIDEO_ID")
        val SONG_URL = HttpUrl.of("https://www.youtube.com/watch?v=$SONG_ID")
        val NEXT_URL = HttpUrl.of("https://www.youtube.com/watch?v=$NEXT_ID")
    }
}
