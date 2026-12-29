package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertEquals
import org.junit.Test

class TheEndIsHeardSoonTest {

    private var now = 50_000L
    private var state = RendererState.PLAYING
    private var placeMs = 0L
    private var lengthMs: Long? = 180_000L
    private val watch = RendererWatch(
        label = "TV",
        clock = { now },
        pollMs = 1_000L,
        polls = false,
        look = { RendererSnapshot(state, placeMs, lengthMs) },
        seekNow = {},
    )

    private fun nextLookAt(place: Long): Long {
        placeMs = place
        watch.poll()
        return watch.untilTheNextLookMs()
    }

    private fun load() {
        watch.beforeLoad()
        watch.loaded(startAtMs = 0)
    }

    @Test
    fun `the device is asked once a second, and five times a second in the last two`() {
        load()
        assertEquals(1_000L, nextLookAt(60_000))
        assertEquals("not past the moment it gets close", 400L, nextLookAt(177_600))
        assertEquals(200L, nextLookAt(178_000))
        assertEquals("a device may name whole seconds only", 200L, nextLookAt(180_000))
    }

    @Test
    fun `the time since the last look counts too`() {
        load()
        nextLookAt(177_000)
        now += 1_000
        assertEquals(200L, watch.untilTheNextLookMs())
    }

    @Test
    fun `without a length, past it, on pause or with nothing loaded it is asked as always`() {
        load()
        assertEquals("a wrong length is no reason to go on asking", 1_000L, nextLookAt(182_500))
        lengthMs = null
        assertEquals(1_000L, nextLookAt(179_000))
        lengthMs = 180_000
        state = RendererState.PAUSED
        assertEquals(1_000L, nextLookAt(179_000))
        watch.beforeLoad()
        assertEquals(1_000L, watch.untilTheNextLookMs())
    }
}
