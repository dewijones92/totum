package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JumpsWhileItOpensTest {

    private val jumps = JumpsDuringRestarts()
    private val whileItOpens = JumpsWhileItOpens(jumps)

    @Test
    fun `an item goes to the last jump once, when it has opened`() {
        whileItOpens.refused(ITEM, 30_000)
        whileItOpens.refused(ITEM, 60_000)
        assertNull("it has not opened", whileItOpens.dueIn(ITEM, isOpen = false))
        assertEquals("what is shown meanwhile", 60_000L, jumps.of(ITEM)?.toMs)

        assertEquals(60_000L, whileItOpens.dueIn(ITEM, isOpen = true))
        assertNull("once", whileItOpens.dueIn(ITEM, isOpen = true))
        assertNull("nothing is left for a later start", jumps.of(ITEM))
    }

    @Test
    fun `an item that never opens is started again where the person jumped to`() {
        whileItOpens.refused(ITEM, 30_000)

        jumps.began(ITEM, "recovery of its stream")
        assertEquals(30_000L, jumps.of(ITEM)?.toMs)

        whileItOpens.areOver()
        jumps.ended(ITEM)
        assertNull("that start went there, so opening moves nothing", whileItOpens.dueIn(ITEM, isOpen = true))
        assertNull(jumps.of(ITEM))
    }

    @Test
    fun `another item in the player ends it, and is not moved`() {
        whileItOpens.refused(ITEM, 30_000)

        assertNull(whileItOpens.dueIn(OTHER, isOpen = false))
        assertNull(jumps.of(ITEM))
        assertNull(whileItOpens.dueIn(ITEM, isOpen = true))
    }

    private companion object {
        val ITEM = MediaItemId("item")
        val OTHER = MediaItemId("other")
    }
}
