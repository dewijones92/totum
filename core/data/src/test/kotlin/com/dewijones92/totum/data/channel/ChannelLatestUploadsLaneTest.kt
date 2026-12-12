package com.dewijones92.totum.data.channel

import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.net.FetchResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

class ChannelLatestUploadsLaneTest {

    private val realFeed = checkNotNull(javaClass.getResource("/youtube-channel-feed.xml")).readText()
    private val lanes = CopyOnWriteArrayList<Boolean>()

    private fun uploads() = ChannelLatestUploads(
        fetcher = { _ ->
            lanes += PoliteGate.onBackgroundLane()
            FetchResult.Success(realFeed)
        },
        store = InMemoryChannelLatestStore(),
        clock = Clock.fixed(Instant.parse("2026-09-24T12:00:00Z"), ZoneOffset.UTC),
        maxAge = Duration.ofHours(6),
    )

    @Test
    fun `every channel feed is asked for on the background lane, so a tap never queues behind the sweep`() = runTest {
        uploads().refresh(listOf("UCa", "UCb", "UCc"))

        assertEquals(listOf(true, true, true), lanes.toList())
    }

    @Test
    fun `the lane does not leak to the caller once the check is over`() = runTest {
        uploads().refresh(listOf("UCa"))

        assertFalse(PoliteGate.onBackgroundLane())
    }
}
