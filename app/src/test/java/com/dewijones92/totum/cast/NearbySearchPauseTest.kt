package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.LogOnChange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NearbySearchPauseTest {

    private val kidLocked = MutableStateFlow(false)
    private val castingTo = MutableStateFlow<String?>(null)
    private val nearbyOn = MutableStateFlow<String?>(null)
    private var searches = 0

    @Before
    fun setUp() = Breadcrumbs.clear()

    @After
    fun tearDown() = Breadcrumbs.clear()

    private val searching = flow {
        while (true) {
            searches++
            emit("found in search $searches")
            delay(EVERY_MS)
        }
    }

    private fun TestScope.shownList() = searching
        .pausedUnless(nearbySearchWanted(kidLocked, castingTo, nearbyOn, LogOnChange("cast-discovery")))
        .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), "nothing yet")
        .also { it.onEach { }.launchIn(backgroundScope) }

    private fun TestScope.searchesIn(rounds: Int): Int {
        val before = searches
        advanceTimeBy(rounds * EVERY_MS)
        runCurrent()
        return searches - before
    }

    @Test
    fun `under the kid lock nothing looks for speakers, and the last list stands`() = runTest {
        val shown = shownList()
        assertEquals(4, searchesIn(rounds = 3))

        kidLocked.value = true
        runCurrent()

        assertEquals(0, searchesIn(rounds = 20))
        assertEquals("found in search 4", shown.value)
    }

    @Test
    fun `the search goes on by itself when the lock comes off`() = runTest {
        kidLocked.value = true
        val shown = shownList()
        assertEquals(0, searchesIn(rounds = 5))

        kidLocked.value = false
        runCurrent()

        assertEquals("found in search 1", shown.value)
    }

    @Test
    fun `while something is casting the lock pauses nothing`() = runTest {
        kidLocked.value = true
        castingTo.value = "a TV"
        shownList()
        assertEquals(3, searchesIn(rounds = 2))

        castingTo.value = null
        nearbyOn.value = "a speaker"
        runCurrent()
        assertEquals(2, searchesIn(rounds = 2))

        nearbyOn.value = null
        runCurrent()
        assertEquals(0, searchesIn(rounds = 5))
    }

    @Test
    fun `each change is said once`() = runTest {
        shownList()
        runCurrent()
        kidLocked.value = true
        runCurrent()
        kidLocked.value = false
        runCurrent()

        assertEquals(
            listOf(
                "dewidebug nearby search may run [kidLocked=false casting=false]",
                "dewidebug nearby search is paused [kidLocked=true casting=false]",
                "dewidebug nearby search may run [kidLocked=false casting=false]",
            ),
            Breadcrumbs.snapshot().filter { it.tag == "cast-discovery" }.map { it.message },
        )
    }

    private companion object {
        const val EVERY_MS = 6_000L
    }
}
