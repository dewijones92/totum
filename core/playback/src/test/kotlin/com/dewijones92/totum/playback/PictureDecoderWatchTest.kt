package com.dewijones92.totum.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class PictureDecoderWatchTest {

    private var picture = emptyList<PictureTrackSeen>()
    private var state = Player.STATE_READY
    private var remote = false
    private var sound = true
    private val events = mutableListOf<PlaybackEvent.PictureLeftOut>()

    private val player: Player =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getCurrentMediaItem" -> item
                "getPlaybackState" -> state
                "getCurrentPosition" -> 1_200L
                "getDeviceInfo" -> DeviceInfo.Builder(
                    if (remote) DeviceInfo.PLAYBACK_TYPE_REMOTE else DeviceInfo.PLAYBACK_TYPE_LOCAL,
                ).build()
                else -> error("the watch asked the player for ${method.name}")
            }
        } as Player

    private val watch = PictureDecoderWatch({ player }, { picture }, { sound }) { events += it }

    private fun pictureIs(vararg tracks: PictureTrackSeen) {
        picture = tracks.toList()
        watch.onTracksChanged(Tracks.EMPTY)
    }

    private val noDecoder = PictureTrackSeen("video/x-vnd.on2.vp9", codecs = null, tried = false)
    private val tried = PictureTrackSeen("video/avc", codecs = null, tried = true)

    @Test
    fun `a picture that no decoder takes is reported, with its codec`() {
        pictureIs(noDecoder)

        val event = events.single()
        assertEquals("an-item", event.itemId.value)
        assertEquals(1_200L, event.atMs)
        assertTrue(event.problem.isPicture)
        assertEquals("video/x-vnd.on2.vp9", event.problem.mimeType)
        assertTrue(event.hasSound)
    }

    @Test
    fun `it says when there is no sound to go on with either`() {
        sound = false

        pictureIs(noDecoder)

        assertEquals(false, events.single().hasSound)
    }

    @Test
    fun `one picture track that is tried is enough, and a sound alone has no picture to miss`() {
        pictureIs(noDecoder, tried)
        pictureIs()

        assertTrue(events.isEmpty())
    }

    @Test
    fun `it is reported once for each start, and only when the player is ready`() {
        state = Player.STATE_BUFFERING
        pictureIs(noDecoder)
        assertTrue(events.isEmpty())

        state = Player.STATE_READY
        repeat(2) { watch.onPlaybackStateChanged(state) }
        assertEquals(1, events.size)

        watch.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        pictureIs(noDecoder)
        assertEquals(2, events.size)
    }

    @Test
    fun `a receiver decodes the picture itself, so nothing is said while casting`() {
        remote = true

        pictureIs(noDecoder)

        assertTrue(events.isEmpty())
    }

    private companion object {
        val item: MediaItem = MediaItem.Builder().setMediaId("an-item").build()
    }
}
