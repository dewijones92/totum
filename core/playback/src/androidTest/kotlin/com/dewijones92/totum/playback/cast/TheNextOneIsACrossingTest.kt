package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastReading
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** What the app hears of a device that goes on to the item that waited is what it hears of the phone's own player. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class TheNextOneIsACrossingTest {

    private class Device : CastControl {
        val loads = CopyOnWriteArrayList<String>()

        @Volatile var positionMs = 0L
        override val format: CastFormat = CastFormat.HLS
        override var onEnded: (failed: Boolean) -> Unit = {}
        override var onLost: (reason: String) -> Unit = {}
        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
            loads += url
            positionMs = startAtMs
        }

        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override fun volumeRefusal(): String? = "it has no volume"
        override fun volumePercent(): Int? = null
        override fun stop() = Unit
        override fun release() = Unit
        override fun reading() = CastReading(positionMs, LENGTH_MS, playing = true, atMs = System.currentTimeMillis())
        override suspend fun reachable(): Boolean = true
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = Device()
    private val heard = CopyOnWriteArrayList<String>()
    private lateinit var player: CastControlPlayer

    private fun <T : Any> onMain(work: () -> T): T {
        lateinit var result: T
        instrumentation.runOnMainSync { result = work() }
        return result
    }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).setUri("http://a.phone/$id").build()

    private fun waitFor(what: String, isSo: () -> Boolean) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (!onMain(isSo) && System.currentTimeMillis() < until) Thread.sleep(LOOK_MS)
        assertTrue("$what: $heard ${device.loads}", onMain(isSo))
    }

    @After
    fun tidy() = instrumentation.runOnMainSync { player.shutdown() }

    @Test
    fun anItemThatWaitsFollowsAsOnThePhoneItself() {
        onMain {
            player = CastControlPlayer(
                urlFor = { item, _ -> NearbyStream("http://a.phone/${item.mediaId}", direct = false, picture = false) },
                onLost = {},
                onVolumeChanged = {},
            )
            player.attach(device)
            player.setMediaItem(item("one"))
            player.prepare()
            player.play()
            player.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    heard += "${mediaItem?.mediaId} by $reason"
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    heard += "${oldPosition.mediaItemIndex} to ${newPosition.mediaItemIndex} by $reason"
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) heard += "ended"
                }
            })
        }
        waitFor("it plays") { player.playbackState == Player.STATE_READY }
        assertTrue(onMain { player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) })
        onMain { player.addMediaItem(item("two")) }
        device.positionMs = LENGTH_MS - 1_000
        waitFor("near its end") { player.currentPosition >= LENGTH_MS - 1_000 }
        heard.clear()

        device.onEnded(false)
        waitFor("the next one is there") { device.loads.size == 2 && player.currentMediaItem?.mediaId == "two" }
        onMain { player.removeMediaItems(0, 1) }
        waitFor("only the one that plays is left") { player.mediaItemCount == 1 }

        assertEquals("two", onMain { checkNotNull(player.currentMediaItem).mediaId })
        val byItself = Player.DISCONTINUITY_REASON_AUTO_TRANSITION
        val told = listOf("0 to 1 by $byItself", "two by ${Player.MEDIA_ITEM_TRANSITION_REASON_AUTO}")
        assertEquals(told.toSet(), heard.toSet())
        assertEquals(listOf("http://a.phone/one", "http://a.phone/two"), device.loads)
    }

    private companion object {
        const val LENGTH_MS = 60_000L
        const val WAIT_MS = 10_000L
        const val LOOK_MS = 50L
    }
}
