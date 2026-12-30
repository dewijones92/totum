package com.dewijones92.totum.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

@OptIn(UnstableApi::class)
class AnItemSentAgainForItsSoundTest {

    /** Half of the first 100 s of what the TV was sent was silence, so there it is at half the place. */
    private var timeline: CastTimeline? = CastTimeline(cuts = true) { 600_000_000L }.apply {
        anchor(tvUs = 0, sourceUs = 0)
        anchor(tvUs = 30_000_000, sourceUs = 60_000_000)
        anchor(tvUs = 50_000_000, sourceUs = 100_000_000)
    }
    private val tv = FakeCastControl()
    private val refusals = mutableListOf<NearbyRefusal>()
    private var refuses = false
    private val waiting = mutableListOf<Runnable>()
    private var atOnce = true
    private val nearby = bridge(
        urlFor = { item, _ ->
            NearbyStream("http://192.168.0.5:8765/c/${item.id}/hls.m3u8", direct = false, picture = false)
                .takeUnless { refuses }
        },
        io = Executor { if (atOnce) it.run() else waiting += it },
        onRefused = { refusals += it },
        leaveItsPieces = { _, tvMs ->
            val sourceMs = timeline?.sourceFor(tvMs * 1_000)?.div(1_000) ?: tvMs
            timeline = null
            sourceMs
        },
    )

    private val startedAt: List<Long>
        get() = tv.calls.filter { it.startsWith("load:") }.map { it.substringAfterLast('|').toLong() }

    private fun playsAt(tvMs: Long) {
        nearby.attach(tv)
        nearby.playsFromTheApp("talk")
        tv.hears(nearby, 1_000)
        tv.hears(nearby, tvMs)
    }

    @Test
    fun `it goes on from the same place in the source, though silences were cut from what the TV had`() {
        playsAt(tvMs = 30_000)

        nearby.sendAgain()

        assertEquals(listOf(0L, 60_000L), startedAt)
        assertEquals(60_000L, nearby.positionNow())
        assertTrue(nearby.snapshot().playWhenReady)
    }

    @Test
    fun `sent again twice in a row it does not move on, for the new pieces have a time of their own`() {
        playsAt(tvMs = 30_000)

        nearby.sendAgain()
        nearby.sendAgain()

        assertEquals(listOf(0L, 60_000L, 60_000L), startedAt)
    }

    @Test
    fun `a jump made while it is on its way wins`() {
        playsAt(tvMs = 30_000)
        atOnce = false

        nearby.sendAgain()
        nearby.seek(0, 90_000)
        waiting.toList().forEach(Runnable::run)

        assertEquals("seek:90000", tv.calls.last { it.startsWith("seek") || it.startsWith("load") })
        assertEquals(90_000L, nearby.positionNow())
    }

    @Test
    fun `a paused one plays on when it is told to, and is loaded only once`() {
        playsAt(tvMs = 30_000)
        nearby.setPlayWhenReady(false)
        tv.calls.clear()

        nearby.sendAgain(plays = true)

        assertEquals(listOf(60_000L), startedAt)
        assertFalse("the old sound does not play on first", "pause:false" in tv.calls.takeWhile { "load" !in it })
        assertTrue(nearby.snapshot().playWhenReady)
    }

    @Test
    fun `when that fails the item waits at its place, and the queue does not go on without it`() {
        playsAt(tvMs = 30_000)
        refuses = true

        nearby.sendAgain()

        assertEquals(60_000L, refusals.single().atMs)
        assertFalse(refusals.single().mayMoveOn)
        refuses = false
        nearby.setPlayWhenReady(true)
        assertEquals("play tries it once more, from there", listOf(0L, 60_000L), startedAt)
    }
}
