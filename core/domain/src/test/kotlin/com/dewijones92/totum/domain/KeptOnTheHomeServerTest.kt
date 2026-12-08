package com.dewijones92.totum.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeptOnTheHomeServerTest {

    private fun item(id: String, source: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId(source),
        title = id,
        publishedAt = null,
        duration = null,
    )

    @Test
    fun `a Jellyfin item is kept on the home server, film or episode`() {
        assertTrue(item("jellyfin:abcd", "jellyfin:films").keptOnTheHomeServer)
        assertTrue(item("jellyfin:ef01", "jellyfin:Bluey").keptOnTheHomeServer)
    }

    @Test
    fun `a torrent item is kept on the home server`() {
        assertTrue(item("torrent:abc:0", "torrent").keptOnTheHomeServer)
    }

    @Test
    fun `a video and a podcast episode are not`() {
        assertFalse(item("yt:abc", "youtube:chan").keptOnTheHomeServer)
        assertFalse(item("ep-1", "feed").keptOnTheHomeServer)
    }
}
