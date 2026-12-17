package com.dewijones92.totum.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FadingControlsInputTest {

    private val slop = 18f

    @Test
    fun `a touch that starts while the controls are shown goes to the controls, fading in or not`() {
        assertEquals(ControlsInput.Taken, controlsInput(shownAtTouch = true, travelPx = 0f, slopPx = slop))
        assertEquals(ControlsInput.Taken, controlsInput(shownAtTouch = true, travelPx = 400f, slopPx = slop))
    }

    @Test
    fun `a tap while they fade out is swallowed and shows the controls again`() {
        val outcome = controlsInput(shownAtTouch = false, travelPx = 3f, slopPx = slop)

        assertEquals(ControlsInput.Swallowed(FadeTouch.TAP), outcome)
        assertTrue((outcome as ControlsInput.Swallowed).showsTheControls)
    }

    @Test
    fun `a touch that moves past the slop while they fade out is a drag, swallowed without showing them`() {
        assertEquals(
            ControlsInput.Swallowed(FadeTouch.TAP),
            controlsInput(shownAtTouch = false, travelPx = slop, slopPx = slop),
        )
        val drag = controlsInput(shownAtTouch = false, travelPx = slop + 1f, slopPx = slop)

        assertEquals(ControlsInput.Swallowed(FadeTouch.DRAG), drag)
        assertFalse((drag as ControlsInput.Swallowed).showsTheControls)
    }

    @Test
    fun `each swallowed touch is logged with what happened instead and a running count`() {
        val swallowed = SwallowedWhileHiding()

        val tap = swallowed.line(ControlsInput.Swallowed(FadeTouch.TAP), 3f)
        val drag = swallowed.line(ControlsInput.Swallowed(FadeTouch.DRAG), 120f)

        assertTrue(tap, tap.startsWith("dewidebug video controls: a tap landed while the controls were fading out"))
        assertTrue(tap, tap.contains("not the seek bar, not a button"))
        assertTrue(tap, tap.contains("the controls are shown again, as a tap on the video does"))
        assertTrue(tap, tap.endsWith("[moved=3px swallowedSoFar=1]"))
        assertTrue(drag, drag.contains("a drag landed"))
        assertTrue(drag, drag.contains("nothing happens"))
        assertTrue(drag, drag.endsWith("[moved=120px swallowedSoFar=2]"))
        assertEquals(2, swallowed.count)
    }
}
