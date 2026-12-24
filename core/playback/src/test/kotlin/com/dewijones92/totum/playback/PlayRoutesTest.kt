package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayRoutesTest {

    @Test
    fun `the route recorded for an item is the one read back, whatever scrolled out of the trail`() {
        PlayRoutes.record("an-item", "a direct url")

        assertEquals("a direct url", PlayRoutes.of("an-item"))
        assertNull(PlayRoutes.of("never-played"))
    }

    @Test
    fun `a later play of the same item replaces its route`() {
        PlayRoutes.record("replayed", "a direct url")
        PlayRoutes.record("replayed", "a local file")

        assertEquals("a local file", PlayRoutes.of("replayed"))
    }

    @Test
    fun `only a play from a file on the phone counts as playing from this phone`() {
        PlayRoutes.record("from-disk", routeOf("file:/data/downloads/1.media", fromDisk = true))
        PlayRoutes.record("from-the-web", routeOf("https://example.com/a.mp4", fromDisk = false))
        PlayRoutes.record("from-a-torrent", routeOf("http://127.0.0.1:9000/a.mkv", fromDisk = false))

        assertEquals(true, PlayRoutes.playsFromThisPhone("from-disk"))
        assertEquals(false, PlayRoutes.playsFromThisPhone("from-the-web"))
        assertEquals(false, PlayRoutes.playsFromThisPhone("from-a-torrent"))
        assertEquals(false, PlayRoutes.playsFromThisPhone("no-route-recorded"))
    }

    @Test
    fun `a play that has been decided but not handed over does not inherit the route of an earlier play`() {
        PlayRoutes.record("replayed-later", "hls")

        PlayRoutes.forget("replayed-later")

        assertNull(PlayRoutes.of("replayed-later"))
    }

    @Test
    fun `recording a route, and forgetting one, each tell whoever watches the routes`() {
        val before = PlayRoutes.changes.value

        PlayRoutes.record("watched", "sabr")
        val afterRecord = PlayRoutes.changes.value
        PlayRoutes.forget("watched")

        assertEquals(before + 1, afterRecord)
        assertEquals(afterRecord + 1, PlayRoutes.changes.value)
    }

    @Test
    fun `forgetting a route nobody recorded changes nothing`() {
        val before = PlayRoutes.changes.value

        PlayRoutes.forget("never-recorded")

        assertEquals(before, PlayRoutes.changes.value)
    }

    @Test
    fun `only the most recent items are kept`() {
        (1..200).forEach { PlayRoutes.record("bounded-$it", "hls") }

        assertNull(PlayRoutes.of("bounded-1"))
        assertEquals("hls", PlayRoutes.of("bounded-200"))
    }
}
