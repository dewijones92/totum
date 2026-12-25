package com.dewijones92.totum.reminders.kit

import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_UP
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstTouchesTest {
    private var now = 1_000L
    private val touches = FirstTouches { now }

    @Test
    fun `a touch in the first moments is dropped whole, even when it ends later`() {
        touches.shown()
        now += 1_100
        assertTrue(touches.drops(ACTION_DOWN))
        now += 1_000
        assertTrue(touches.drops(ACTION_UP))
    }

    @Test
    fun `a touch after them goes through whole`() {
        touches.shown()
        now += FirstTouches.SETTLES_MS
        assertFalse(touches.drops(ACTION_DOWN))
        assertFalse(touches.drops(ACTION_UP))
    }

    @Test
    fun `coming back to the page does not start them again`() {
        touches.shown()
        now += 5_000
        touches.shown()
        assertFalse(touches.drops(ACTION_DOWN))
    }

    @Test
    fun `before the page is shown nothing is let through`() {
        assertTrue(touches.drops(ACTION_DOWN))
    }
}
