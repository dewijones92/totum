package com.dewijones92.totum

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AskAgainTest {

    private val shown = MutableStateFlow(false)
    private var refused = true
    private var asked = 0

    private fun TestScope.watch() {
        backgroundScope.launch { askAgainWhenAScreenShows(shown, "test", "the hold", { refused }) { asked++ } }
        runCurrent()
    }

    private fun TestScope.screen(up: Boolean) {
        shown.value = up
        runCurrent()
    }

    @Test
    fun `what was refused is asked for once each time a screen shows`() = runTest {
        watch()
        assertEquals("nothing is asked while no screen shows", 0, asked)

        screen(up = true)
        assertEquals("still refused, and still asked only once", 1, asked)

        screen(up = false)
        screen(up = true)
        assertEquals(2, asked)
    }

    @Test
    fun `what was not refused is left alone`() = runTest {
        refused = false
        watch()

        screen(up = true)

        assertEquals(0, asked)
    }
}
