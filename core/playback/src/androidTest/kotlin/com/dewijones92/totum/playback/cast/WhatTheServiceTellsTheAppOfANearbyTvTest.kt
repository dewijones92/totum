package com.dewijones92.totum.playback.cast

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.NearbyConnection
import com.dewijones92.totum.playback.NearbyMiss
import com.dewijones92.totum.playback.PlaybackEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class WhatTheServiceTellsTheAppOfANearbyTvTest {

    private val told = LinkedBlockingQueue<Bundle>()
    private val status = CastStatus { told.add(it) }

    private fun next(): Bundle = checkNotNull(told.poll(WAIT_S, TimeUnit.SECONDS)) { "nothing was told" }

    @Test
    fun aConnectionAndAFailedOneAreReadBackWithTheirDeviceAndTheirNumber() {
        status.nearby("Living room", deviceId = "tv-1")
        assertEquals(NearbyConnection("tv-1", 1), next().nearbyConnection())

        status.nearby("Living room", deviceId = "tv-1")
        val again = next()
        assertEquals("the same TV again is a new connection", NearbyConnection("tv-1", 2), again.nearbyConnection())
        assertEquals("and no failed one", null, again.nearbyMiss())

        status.nearbyMissed("tv-2", "it did not answer")
        assertEquals(NearbyMiss("tv-2", 1), next().nearbyMiss())

        status.nearby(null)
        assertEquals("let go", null, next().nearbyConnection())
    }

    @Test
    fun aRefusalIsReadBackOnceThoughTheNewsIsToldAgain() {
        val counted = RisingCount()
        status.nearby("Living room", deviceId = "tv-1")
        assertEquals("nothing refused yet", null, next().newRefusalThere(counted))

        status.nearbyRefused(NearbyRefusal("zib", "cannot play this", 12_000L, true, fileIsGone = true))
        assertEquals(
            PlaybackEvent.RefusedThere(MediaItemId("zib"), 12_000L, "Living room", "cannot play this", true, true),
            next().newRefusalThere(counted),
        )

        status.nearbyRefused(NearbyRefusal("zib", "it ran out", 9_000L, false, wantsANewAddress = true))
        val ranOut = next().newRefusalThere(counted)
        assertEquals(listOf(true, false), listOf(ranOut?.wantsANewAddress, ranOut?.isPaused))

        status.nearbyRefused(
            NearbyRefusal("zib", "it ran out", 9_000L, false, wantsANewAddress = true, isPaused = true),
        )
        assertEquals(true, next().newRefusalThere(counted)?.isPaused)

        status.nearbyVolume(5)
        assertEquals("other news does not tell it again", null, next().newRefusalThere(counted))
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
