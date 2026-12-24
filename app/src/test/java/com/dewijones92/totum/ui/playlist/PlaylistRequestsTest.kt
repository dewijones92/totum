package com.dewijones92.totum.ui.playlist

import com.dewijones92.totum.domain.PlaylistId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistRequestsTest {

    @Test
    fun `a playlist asked for waits until the Library has opened it`() {
        PlaylistRequests.open(PlaylistId("road"), "a test")
        assertEquals(PlaylistId("road"), PlaylistRequests.requested.value)

        PlaylistRequests.consumed()
        assertNull(PlaylistRequests.requested.value)
    }
}
