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
        isBack()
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
    fun `a link that broke for a moment is known again when it is back`() {
        assertEquals("the link to it broke", link.lost(isSuspended = true, isEnding = false))

        assertTrue(link.isBack())
        assertFalse("once", link.isBack())
    }

    @Test
    fun `a new session after a link that broke, or after an end, is not that link`() {
        link.lost(isSuspended = true, isEnding = false)
        link.starts()
        assertFalse(link.isBack())

        link.lost(isSuspended = false, isEnding = false)
        assertFalse(link.isBack())
    }
}
