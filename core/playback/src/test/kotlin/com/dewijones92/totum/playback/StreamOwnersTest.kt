package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamOwnersTest {

    private fun address(stream: String) =
        "https://rr1.googlevideo.com/videoplayback?id=$stream&itag=251&clen=100&mime=audio%2Fwebm"

    private fun StreamOwners.ownerOfAddress(url: String) = StreamOwners.youTubeKey(url)?.let { ownerOf(it) }

    @Test
    fun `the oldest streams are forgotten, and one still in use is not`() {
        val owners = StreamOwners(kept = 2)
        owners.handed("a", address("o-a"))
        owners.handed("b", address("o-b"))
        owners.ownerOfAddress(address("o-a"))

        owners.handed("c", address("o-c"))

        assertEquals("a", owners.ownerOfAddress(address("o-a")))
        assertNull(owners.ownerOfAddress(address("o-b")))
        assertEquals("c", owners.ownerOfAddress(address("o-c")))
    }

    @Test
    fun `handing the same stream over for another item says whose it was`() {
        val owners = StreamOwners()

        assertNull(owners.handed("a", address("o-a")))
        assertNull(owners.handed("a", address("o-a")))
        assertEquals("a", owners.handed("b", address("o-a")))
        assertEquals("b", owners.ownerOfAddress(address("o-a")))
    }

    @Test
    fun `nothing is remembered without an item, an address or a YouTube stream`() {
        val owners = StreamOwners()

        assertNull(owners.handed("", address("o-a")))
        assertNull(owners.handed("a", null))
        assertNull(owners.handed("a", "file:///data/a.media"))

        assertNull(owners.ownerOfAddress(address("o-a")))
    }
}
