package com.dewijones92.totum.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SwipesSwitchTest {

    @Test
    fun `the countdown starts at five and never says zero`() {
        assertEquals(5, swipesHoldSecondsLeft(0f))
        assertEquals(5, swipesHoldSecondsLeft(0.1f))
        assertEquals(3, swipesHoldSecondsLeft(0.5f))
        assertEquals(1, swipesHoldSecondsLeft(0.95f))
        assertEquals(1, swipesHoldSecondsLeft(1f))
    }
}
