package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentIdsTest {

    @Test
    fun `the hash is what sits between the prefix and the file index`() {
        assertEquals("abc123", TorrentIds.hashOf("torrent:ABC123:7"))
        assertEquals("abc123", TorrentIds.hashOf("torrent:abc123"))
    }

    @Test
    fun `an id that is not a torrent file has no hash`() {
        assertNull(TorrentIds.hashOf("yt-1"))
        assertNull(TorrentIds.hashOf("torrent::3"))
    }
}
