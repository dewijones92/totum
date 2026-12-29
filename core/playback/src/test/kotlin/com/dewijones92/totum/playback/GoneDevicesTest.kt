package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The session tells of a loss again with everything else it tells, and to whoever connects later (ADR 336). */
class GoneDevicesTest {
    private val gone = GoneDevices { 0L }

    private fun loss(count: Int, wasOver: Boolean = false) =
        WentAway("A page", MediaItemId("ep:$count"), atMs = 60_000, wasOver = wasOver, count = count)

    @Test
    fun `each loss is saved once, however often it is told`() {
        gone.told(null, count = 0)

        assertEquals(loss(1), gone.told(loss(1), count = 1))
        assertNull(gone.told(loss(1), count = 1))
        assertEquals(loss(2), gone.told(loss(2), count = 2))
        assertEquals(loss(2), gone.last.value)
    }

    @Test
    fun `whoever connects after a loss knows of it, and neither saves its place nor holds the item`() {
        assertNull(gone.told(loss(1), count = 1))

        assertEquals(loss(1), gone.last.value)
        assertFalse("it may have been played here since", gone.waits.holds("ep:1"))
    }

    @Test
    fun `an item that was over there is known, and no place is saved`() {
        gone.told(null, count = 0)

        assertNull(gone.told(loss(1, wasOver = true), count = 1))
        assertEquals(loss(1, wasOver = true), gone.last.value)
    }

    @Test
    fun `when it plays on a device again nothing is gone and nothing waits`() {
        gone.told(null, count = 0)
        gone.told(loss(1), count = 1)
        assertTrue(gone.waits.holds("ep:1"))

        assertNull(gone.told(null, count = 1))

        assertNull(gone.last.value)
        assertFalse(gone.waits.holds("ep:1"))
    }
}
