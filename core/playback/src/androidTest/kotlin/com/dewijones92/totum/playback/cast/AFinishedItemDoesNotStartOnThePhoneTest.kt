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

@UnstableApi
@RunWith(AndroidJUnit4::class)
class AFinishedItemDoesNotStartOnThePhoneTest {

    private val tv = ATvAt(placeMs = 59_000L)
    private val player = onMain {
        CastControlPlayer(
            urlFor = { _, _ -> NearbyStream("http://192.0.2.1/item.m3u8", direct = false, picture = false) },
            onLost = {},
            onVolumeChanged = {},
        )
    }

    @After
    fun tidy() = onMain { player.shutdown() }

    private fun <T> onMain(block: () -> T): T {
        var answer: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { answer = runCatching(block) }
        return checkNotNull(answer).getOrThrow()
    }

    private fun playsUntilItIs(state: Int) {
        val until = System.currentTimeMillis() + WAIT_MS
        while (onMain { player.playbackState } != state) {
            check(System.currentTimeMillis() < until) { "still ${onMain { player.playbackState }}, not $state" }
            Thread.sleep(LOOK_MS)
        }
    }

    private fun plays() {
        onMain {
            player.attach(tv)
            player.setMediaItem(MediaItem.Builder().setMediaId("episode").setUri("http://192.0.2.1/a").build())
            player.prepare()
            player.play()
        }
        playsUntilItIs(Player.STATE_READY)
    }

    @Test
    fun anItemThatFinishedOnTheTvIsNotToGoOnWhenTheTvIsLetGo() {
        plays()
        tv.onEnded(false)
        playsUntilItIs(Player.STATE_ENDED)

        val goesOn = onMain {
            player.detach()
            player.goesOnElsewhere
        }

        assertEquals(false, goesOn)
    }

    @Test
    fun anItemThatStillPlaysOnTheTvGoesOnWhenTheTvIsLetGo() {
        plays()

        val goesOn = onMain {
            player.detach()
            player.goesOnElsewhere
        }

        assertTrue(goesOn)
    }

    private class ATvAt(private val placeMs: Long) : CastControl {
        override var onEnded: (failed: Boolean) -> Unit = {}
        override var onLost: (reason: String) -> Unit = {}
        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) = Unit
        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override fun volumePercent(): Int? = null
        override fun stop() = Unit
        override fun release() = Unit
        override fun reading() = CastReading(placeMs, LENGTH_MS, playing = true, atMs = System.currentTimeMillis())
        override suspend fun reachable() = true
    }

    private companion object {
        const val LENGTH_MS = 60_000L
        const val WAIT_MS = 10_000L
        const val LOOK_MS = 50L
    }
}
