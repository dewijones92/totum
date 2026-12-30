package com.dewijones92.totum.cast

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.cast.OnlySound
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PictureRule
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.SoundOrPicture
import com.dewijones92.totum.queue.SoundWhy
import com.dewijones92.totum.queue.isSound
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThePictureOnAScreenTest {

    private val tv = PlaysOn("Living room", showsPictures = true)
    private val chromecast = PlaysOn("Den", showsPictures = true, way = SendWay.CHROMECAST)

    private inner class Rig(private val test: TestScope) {
        val engine = FakeYtDlpEngine()
        val playback = FakePlaybackController()
        var mode = PlaybackMode.AUDIO
        var metered = false
        var offline = false
        var onItsWay = false
        var chromecastSession = false
        val copies = mutableMapOf<String, LocalCopy>()
        val told = mutableListOf<QueueNotice>()
        val onTheCard = mutableListOf<OnlySound?>()
        val rule = PictureRule({ mode }, { metered }, { playback.playsOn.value })
        val queue = PlaybackQueue(
            playback,
            VideoPlaybackLauncher(
                VideoResolver(engine, SkipSegmentSource { emptyList() }),
                playback,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
                audioPreferred = { rule.of(it).isSound },
            ),
            test.backgroundScope,
            pictureRule = rule,
            localCopy = { copies[it.value] },
            offline = { offline },
        )

        init {
            listOf("one", "two").forEach { isThere(it) }
            test.backgroundScope.launch { queue.notices.collect { told += it } }
            test.backgroundScope.tellWhyOnlySound(queue) { onTheCard += it }
            PictureFollowsTheDevice(playback.playsOn, queue, { chromecastSession }, { onItsWay }, test.backgroundScope)
                .start()
            test.runCurrent()
        }

        fun isThere(id: String) = engine.registerMedia(
            HttpUrl.of(watchUrl(id)),
            MediaMetadata(
                id,
                id,
                null,
                900,
                null,
                listOf(
                    MediaFormat("137", "mp4", 1920, 1080, true, false, null, "$MEDIA/$id-video", "avc1", null),
                    MediaFormat("140", "m4a", null, null, false, true, null, "$MEDIA/$id-audio", null, "mp4a"),
                ),
            ),
        )

        fun plays(vararg items: PlayableItem) {
            queue.playAll(items.toList())
            test.runCurrent()
        }

        fun on(there: PlaysOn?) {
            playback.playsOnFlow.value = there
            test.runCurrent()
        }

        val shows: String get() = playback.lastItem?.mediaUrl?.value.orEmpty().substringAfterLast('/')
    }

    private fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"

    private fun song(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = "Song $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of(watchUrl(id)),
            contentKind = MediaContentKind.MUSIC,
        ),
        PlayHandle.Video(HttpUrl.of(watchUrl(id))),
    )

    private fun rigged(body: suspend Rig.() -> Unit) = runTest { Rig(this).body() }

    @Test
    fun `two songs in a row on a TV both have their picture, also when the phone is in Listen mode`() = rigged {
        on(tv)
        plays(song("one"), song("two"))
        assertEquals("one-video", shows)

        assertTrue(queue.armNext(allowStream = true))
        assertEquals("two-video", playback.armedItem?.mediaUrl?.value?.substringAfterLast('/'))

        queue.playNextInQueue()
        assertEquals("two-video", shows)
    }

    @Test
    fun `a song that plays as sound gets its picture where it is when a TV is connected, and only once`() = rigged {
        plays(song("one"))
        assertEquals("one-audio", shows)
        playback.seekTo(42_000)
        val before = playback.played.size

        on(tv)
        assertEquals("one-video", shows)
        assertEquals(42_000, playback.lastStartPositionMs)
        assertEquals(before + 1, playback.played.size)

        on(null)
        assertEquals("back on the phone it is sound again", "one-audio", shows)
    }

    @Test
    fun `straight from a Chromecast to another TV a song gets its picture, and is sound again on the phone`() = rigged {
        plays(song("one"))
        val before = playback.played.size
        chromecastSession = true
        on(chromecast)
        assertEquals("a Chromecast has its own way over", before, playback.played.size)

        on(tv.copy(way = SendWay.DLNA))
        assertEquals("one-video", shows)

        on(null)
        assertEquals("one-audio", shows)
    }

    @Test
    fun `the same when the Chromecast's session is over before the other TV is known`() = rigged {
        plays(song("one"))
        chromecastSession = true
        on(chromecast)
        chromecastSession = false
        on(tv.copy(way = SendWay.DLNA))
        assertEquals("one-video", shows)
    }

    @Test
    fun `back from a Chromecast nothing is loaded here, also when its session is over first`() = rigged {
        plays(song("one"))
        val before = playback.played.size
        chromecastSession = true
        on(chromecast)
        chromecastSession = false
        on(null)

        assertEquals(before, playback.played.size)
    }

    @Test
    fun `a song that has ended on the TV is not started again on the phone when the TV is let go`() = rigged {
        on(tv)
        plays(song("one"))
        assertEquals("one-video", shows)
        val before = playback.played.size

        playback.endCurrent()
        on(null)

        assertEquals(before, playback.played.size)
        assertTrue(playback.state.value?.hasEnded == true)
    }

    @Test
    fun `nothing is loaded again when a chosen item is on its way to the TV`() = rigged {
        plays(song("one"))
        val before = playback.played.size
        onItsWay = true

        on(tv)

        assertEquals(before, playback.played.size)
    }

    @Test
    fun `a song whose picture cannot be loaded goes on as sound and says so`() = rigged {
        copies["gone"] = LocalCopy("/downloads/gone.m4a", audioOnly = true)
        plays(song("gone"))
        assertEquals("/downloads/gone.m4a", playback.lastLocalPath)
        val before = playback.played.size

        on(tv)

        assertEquals("the sound is not touched", before, playback.played.size)
        assertEquals(
            listOf("Song gone" to "Living room"),
            told.filterIsInstance<QueueNotice.StaysWithoutItsPicture>().map { it.item.item.title to it.device },
        )
        assertEquals("the card agrees", OnlySound("gone", Reason.PICTURE_COULD_NOT_BE_LOADED), onTheCard.last())
    }

    @Test
    fun `a copy saved as sound only does not stand in for the picture on a TV, unless there is no network`() = rigged {
        copies["one"] = LocalCopy("/downloads/one.m4a", audioOnly = true)
        on(tv)

        plays(song("one"))
        assertEquals("one-video", shows)

        offline = true
        plays(song("one"))
        assertEquals("/downloads/one.m4a", playback.lastLocalPath)
        assertEquals(SoundOrPicture.Sound(SoundWhy.ONLY_THE_SOUND_IS_SAVED), queue.soundOrPicture.value?.second)
    }

    @Test
    fun `on mobile data a TV gets the sound, but a film saved on the phone keeps its picture`() = rigged {
        metered = true
        copies["two"] = LocalCopy("/downloads/two.mp4")
        on(tv)

        plays(song("one"))
        assertEquals("one-audio", shows)
        assertEquals(SoundOrPicture.Sound(SoundWhy.MOBILE_DATA), queue.soundOrPicture.value?.second)

        plays(song("two"))
        assertEquals("/downloads/two.mp4", playback.lastLocalPath)
        assertFalse(playback.lastAudioOnly)
    }

    @Test
    fun `a song that already plays as sound is sound to save data on a TV chosen on mobile data`() = rigged {
        metered = true
        plays(song("one"))
        assertEquals(SoundOrPicture.Sound(SoundWhy.MUSIC_ON_THE_PHONE), queue.soundOrPicture.value?.second)
        val before = playback.played.size

        on(tv)
        assertEquals(SoundOrPicture.Sound(SoundWhy.MOBILE_DATA), queue.soundOrPicture.value?.second)
        assertEquals(OnlySound("one", Reason.ON_MOBILE_DATA), onTheCard.last())

        on(null)
        assertEquals("a reason of the phone only", null, onTheCard.last())
        assertEquals(SoundOrPicture.Sound(SoundWhy.MUSIC_ON_THE_PHONE), queue.soundOrPicture.value?.second)
        assertEquals("the sound is not touched", before, playback.played.size)
    }

    @Test
    fun `a paused song that gets its picture on a TV stays paused`() = rigged {
        plays(song("one"))
        playback.setPlaying(false)

        on(tv)

        assertEquals("one-video", shows)
        assertTrue(playback.lastPlayStartedPaused)
    }

    @Test
    fun `a picture asked for on mobile data that does not come leaves the reason, and the way to ask again`() = rigged {
        metered = true
        copies["gone"] = LocalCopy("/downloads/gone.m4a", audioOnly = true)
        on(tv)
        plays(song("gone"))
        assertEquals(SoundOrPicture.Sound(SoundWhy.MOBILE_DATA), queue.soundOrPicture.value?.second)

        assertFalse(queue.switchCurrentMode(MediaItemId("gone"), forceVideo = true))

        assertEquals(SoundOrPicture.Sound(SoundWhy.MOBILE_DATA), queue.soundOrPicture.value?.second)
        assertEquals(OnlySound("gone", Reason.ON_MOBILE_DATA), onTheCard.last())
    }

    @Test
    fun `an item that has its picture gives the card no reason`() = rigged {
        on(tv)
        plays(song("one"))
        assertEquals("one-video", shows)

        assertEquals(null, onTheCard.last())
    }
    private companion object {
        const val MEDIA = "https://media.test"
    }
}
