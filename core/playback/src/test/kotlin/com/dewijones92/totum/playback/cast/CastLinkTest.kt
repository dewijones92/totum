package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who ended a Cast session decides whether the phone goes on with it aloud (ADR 336). */
class CastLinkTest {
    private val link = CastLink().apply {
        starts()
        isBack(playsThere = false)
    }

    @Test
    fun `a session that was ended in Totum is no loss`() {
        link.endsHere()

        assertNull(link.lost(isSuspended = false, isEnding = false))
    }

    @Test
    fun `one that the framework says is ending is no loss either`() {
        assertNull(link.lost(isSuspended = false, isEnding = true))
    }

    @Test
    fun `one that ends without either was ended on the device`() {
        assertEquals("it was ended on the device", link.lost(isSuspended = false, isEnding = false))
    }

    @Test
    fun `the end of the one before says nothing about the next`() {
        link.endsHere()
        link.starts()

        assertEquals("it was ended on the device", link.lost(isSuspended = false, isEnding = false))
    }

    @Test
    fun `a link that broke for a moment comes back to a TV that plays, and it plays on`() {
        assertEquals("the link to it broke", link.lost(isSuspended = true, isEnding = false))

        assertTrue(link.isBack(playsThere = true))
        assertFalse("once", link.isBack(playsThere = true))
    }

    @Test
    fun `a TV that stands still when the link is back, or a new session, does not start by itself`() {
        link.lost(isSuspended = true, isEnding = false)
        assertFalse(link.isBack(playsThere = false))

        link.lost(isSuspended = true, isEnding = false)
        link.starts()
        assertFalse(link.isBack(playsThere = true))
    }
}
