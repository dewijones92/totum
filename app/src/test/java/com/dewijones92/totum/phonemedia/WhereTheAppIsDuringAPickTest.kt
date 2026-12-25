package com.dewijones92.totum.phonemedia

import com.dewijones92.totum.ScreensShown
import com.dewijones92.totum.common.Breadcrumbs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class WhereTheAppIsDuringAPickTest {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val screens = ScreensShown()
    private val front = InFrontDuringAPick(screens.shown, scope)

    @Before
    fun oneScreenIsShown() {
        Breadcrumbs.clear()
        screens.count(1)
    }

    @After
    fun stop() = scope.cancel()

    private fun said() = Breadcrumbs.snapshot().map { it.message }.filter { "while a pick was running" in it }

    @Test
    fun `each trip to the browser and back is logged at once, however quick`() {
        front.begin()

        repeat(3) {
            screens.count(-1)
            screens.count(1)
        }

        val trip = listOf(
            "the app went to the background while a pick was running",
            "the app came to the front while a pick was running",
        )
        assertEquals(trip + trip + trip, said())
    }

    @Test
    fun `one Totum screen over another says nothing, as the app stays in front`() {
        front.begin()

        screens.count(1)
        screens.count(-1)

        assertEquals(emptyList<String>(), said())
        assertEquals("the app is in front", front.words())
    }

    @Test
    fun `nothing is logged once the pick is over, and the next pick knows where the app is by then`() {
        front.begin()
        screens.count(-1)
        front.end()
        screens.count(1)

        assertEquals(1, said().size)
        assertEquals("the app is in front", front.words())

        front.begin()
        screens.count(-1)

        assertEquals(2, said().size)
        assertEquals("the app is in the background", front.words())
    }
}
