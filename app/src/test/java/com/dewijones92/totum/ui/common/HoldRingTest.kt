package com.dewijones92.totum.ui.common

import com.dewijones92.totum.ui.player.SWIPES_HOLD_MS
import org.junit.Assert.assertEquals
import org.junit.Test

class HoldRingTest {

    @Test
    fun `the countdown of the swipes button starts at five and never says zero`() {
        assertEquals(5, holdSecondsLeft(0f, SWIPES_HOLD_MS))
        assertEquals(5, holdSecondsLeft(0.1f, SWIPES_HOLD_MS))
        assertEquals(3, holdSecondsLeft(0.5f, SWIPES_HOLD_MS))
        assertEquals(1, holdSecondsLeft(0.95f, SWIPES_HOLD_MS))
        assertEquals(1, holdSecondsLeft(1f, SWIPES_HOLD_MS))
    }

    @Test
    fun `the countdown of the unlock icon starts at three and never says zero`() {
        assertEquals(3, holdSecondsLeft(0f, UNLOCK_HOLD_MS))
        assertEquals(2, holdSecondsLeft(0.5f, UNLOCK_HOLD_MS))
        assertEquals(1, holdSecondsLeft(1f, UNLOCK_HOLD_MS))
    }
}
