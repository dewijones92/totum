package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class OrUndoTest {

    private var undone = 0

    @Test
    fun `whatever goes wrong, what was made before it is let go`() {
        listOf(IllegalStateException(), IllegalArgumentException(), IOException()).forEach { wrong ->
            undone = 0

            assertThrows(wrong.javaClass) { orUndo<Unit>({ undone++ }) { throw wrong } }
            assertEquals("$wrong", 1, undone)
        }
    }

    @Test
    fun `what was made stays`() {
        assertEquals("an encoder", orUndo({ undone++ }) { "an encoder" })
        assertEquals(0, undone)
    }
}
