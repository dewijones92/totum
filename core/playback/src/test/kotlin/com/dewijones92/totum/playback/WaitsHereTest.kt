package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Between the news that a device is gone and the player's word that it is paused, nobody may see it play. */
class WaitsHereTest {
    private var now = 0L
    private val waits = WaitsHere { now }
    private val item = MediaItemId("ep:1")
    private val stale = PlaybackState(
        itemId = item,
        title = "An episode",
        artist = null,
        artworkUrl = null,
        kind = MediaKind.PODCAST,
        isPlaying = true,
        positionMs = 60_100,
        durationMs = null,
        speed = 1f,
        wantsToPlay = true,
    )

    private fun aDeviceGoes() = waits.since(WentAway("A page", item, atMs = 60_000, wasOver = false, count = 1))

    @Test
    fun `however often it is asked, it waits at its place until the player says so`() {
        aDeviceGoes()

        repeat(3) {
            val seen = waits.seen(stale)!!
            assertEquals(listOf(false, false, 60_000L), listOf(seen.isPlaying, seen.wantsToPlay, seen.positionMs))
        }
    }

    @Test
    fun `once the player has paused, what it says counts`() {
        aDeviceGoes()
        val paused = stale.copy(isPlaying = false, wantsToPlay = false)

        assertEquals(paused, waits.seen(paused))
        assertEquals("the person pressed play", stale, waits.seen(stale))
    }

    @Test
    fun `another item, or another device, is not held`() {
        aDeviceGoes()
        val other = stale.copy(itemId = MediaItemId("ep:2"))
        assertEquals(other, waits.seen(other))

        aDeviceGoes()
        waits.since(null)
        assertEquals(stale, waits.seen(stale))
    }

    @Test
    fun `Play that is pressed here before the player says that it is paused ends the wait`() {
        aDeviceGoes()
        assertTrue("Play is what the button offers, and not pause", waits.holds("ep:1"))
        assertFalse(waits.holds("ep:2"))

        waits.isOver()

        assertFalse(waits.holds("ep:1"))
        assertEquals(stale, waits.seen(stale))
    }

    @Test
    fun `it is not held for ever`() {
        aDeviceGoes()
        now = WaitsHere.SETTLES_WITHIN_MS + 1

        assertEquals(stale, waits.seen(stale))
        assertFalse(waits.holds("ep:1"))
    }
}
