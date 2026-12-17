package com.dewijones92.totum.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FadingControlsInputTest {

    @Test
    fun `a touch that goes down while the controls are shown goes to the controls, fading in or not`() {
        assertEquals(ControlsInput.Taken, controlsInput(shownAtDown = true))
    }

    @Test
    fun `a touch that goes down while they fade out shows them at once and is swallowed`() {
        assertEquals(ControlsInput.ShowAndSwallow, controlsInput(shownAtDown = false))
    }

    @Test
    fun `each swallowed touch is logged when it goes down, with what happens instead and a running count`() {
        val swallowed = SwallowedWhileHiding()

        val first = swallowed.line()
        val second = swallowed.line()

        assertTrue(first, first.startsWith("dewidebug video controls: a touch went down while the controls"))
        assertTrue(first, first.contains("shown again at once"))
        assertTrue(first, first.contains("not the seek bar, not a button, not a drag over the picture"))
        assertTrue(first, first.endsWith("[swallowedSoFar=1]"))
        assertTrue(second, second.endsWith("[swallowedSoFar=2]"))
        assertEquals(2, swallowed.count)
    }
}
