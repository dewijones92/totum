package com.dewijones92.totum.cast

import com.dewijones92.totum.R
import com.dewijones92.totum.kidlock.TvConnection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CastStartsTest {

    private var now = 1_000L
    private val starts = CastStarts { now }
    private val session = Any()

    private fun refusedOnce(session: Any = Any(), afterMs: Long = 55) {
        starts.chosen(TV, ROUTE)
        starts.sessionStarting(session, null)
        now += afterMs
        starts.failed(session, "code 2278")
    }

    @Test
    fun `a start that fails at once is there to be said, with the TV's name, though the session has none`() {
        refusedOnce()

        val said = starts.toSay.value!!
        assertEquals(TV, said.device)
        assertEquals(ROUTE, said.routeId)
        assertEquals(CastTrouble.FAILED, said.trouble)
        assertFalse(starts.underWay)
        assertNull(starts.device.value)
    }

    @Test
    fun `a start that fails late is said as well`() {
        refusedOnce(afterMs = 15_000)

        assertEquals(CastTrouble.FAILED, starts.toSay.value?.trouble)
    }

    @Test
    fun `a TV that connects has nothing to say and is the device`() {
        starts.chosen(TV, ROUTE)
        starts.sessionStarting(session, null)
        starts.connected(session, TV)

        assertNull(starts.toSay.value)
        assertEquals(TV, starts.device.value)
    }

    @Test
    fun `a connected TV is known by both its names, also after a short break, until it is gone`() {
        starts.chosen(TV, ROUTE)
        starts.sessionStarting(session, null)
        starts.connected(session, "$TV by the window")
        assertTrue(starts.isOn(TV))
        assertTrue(starts.isOn("$TV by the window"))
        assertFalse(starts.isOn(OTHER))

        starts.connected(session, "$TV by the window")
        assertTrue("its session came back, and nobody chose it again", starts.isOn(TV))

        starts.ended()
        assertFalse(starts.isOn(TV))
        starts.connected(Any(), OTHER)
        assertFalse("another TV does not take the name over", starts.isOn(TV))
    }

    @Test
    fun `tries that fail in a row are counted, and one that works starts the count again`() {
        refusedOnce()
        assertEquals(1, starts.toSay.value?.inARow)
        refusedOnce()
        assertEquals(2, starts.toSay.value?.inARow)

        starts.chosen(TV, ROUTE)
        starts.sessionStarting(session, null)
        starts.connected(session, TV)
        assertNull("a TV that is connected now has no trouble left to say", starts.toSay.value)
        starts.ended()
        refusedOnce()

        assertEquals(1, starts.toSay.value?.inARow)
    }

    @Test
    fun `the first failure, the next one and a lost cast have their own words`() {
        refusedOnce()
        assertEquals(R.string.cast_start_failed, castStartWords(starts.toSay.value!!))
        refusedOnce()
        assertEquals(R.string.cast_start_failed_again, castStartWords(starts.toSay.value!!))
        starts.connected(session, TV)
        starts.notPickedUp(TV, ROUTE, "code 2005")
        assertEquals(R.string.cast_start_lost, castStartWords(starts.toSay.value!!))
    }

    @Test
    fun `the failure of a session that is not waited for any more says nothing about the next one`() {
        val old = Any()
        starts.chosen(TV, ROUTE)
        starts.sessionStarting(old, null)
        starts.chosen(OTHER, "other-route")
        starts.failed(old, "code 2005")

        assertNull(starts.toSay.value)
        assertTrue("the one chosen last is still under way", starts.underWay)
    }

    @Test
    fun `a start that is let go does not speak when its session fails a moment later`() {
        starts.chosen(TV, ROUTE)
        starts.sessionStarting(session, null)
        starts.letGo(TV, "cancelled")
        starts.failed(session, "code 2002")

        assertNull(starts.toSay.value)
    }

    @Test
    fun `a session that begins before its route is reported chosen is still the same start`() {
        starts.sessionStarting(session, null)
        starts.chosen(TV, ROUTE)
        starts.failed(session, "code 2278")

        assertEquals(TV, starts.toSay.value?.device)
        assertEquals(ROUTE, starts.toSay.value?.routeId)
    }

    @Test
    fun `an old cast that is not picked up again is only logged when nothing was cast since the app was opened`() {
        starts.notPickedUp(TV, ROUTE, "code 2005")

        assertNull(starts.toSay.value)
    }

    @Test
    fun `a cast that was lost while the app was open says so`() {
        starts.connected(session, TV)
        starts.notPickedUp(null, ROUTE, "code 2005")

        assertEquals(CastTrouble.NOT_PICKED_UP, starts.toSay.value?.trouble)
        assertEquals(TV, starts.toSay.value?.device)
        assertNull(starts.device.value)
    }

    @Test
    fun `a failure waits for a screen, is taken once, and is not said when it is old`() {
        refusedOnce()
        val first = starts.toSay.value!!
        now += CastStarts.WORTH_SAYING_MS
        assertTrue(starts.take(first))
        assertFalse("said once", starts.take(first))

        refusedOnce()
        val second = starts.toSay.value!!
        now += CastStarts.WORTH_SAYING_MS + 1
        assertFalse("too long ago", starts.take(second))
        assertNull(starts.toSay.value)
    }

    @Test
    fun `whoever waits hears of a failure at once, not after the whole wait`() = runTest {
        val clocked = CastStarts { currentTime }
        val end = async {
            clocked.connect(TV, WAIT_MS) {
                clocked.chosen(TV, ROUTE)
                clocked.sessionStarting(session, null)
                true
            }
        }
        advanceTimeBy(100)
        clocked.failed(session, "code 2278")
        runCurrent()

        assertTrue("still waiting ${currentTime}ms after the tap", end.isCompleted)
        assertEquals(CastTrouble.FAILED, (end.await() as CastStartEnd.Problem).trouble)
    }

    @Test
    fun `a TV that says nothing ends the wait, once`() = runTest {
        val clocked = CastStarts { currentTime }
        val end = async { clocked.connect(TV, WAIT_MS) { true.also { clocked.chosen(TV, ROUTE) } } }
        advanceTimeBy(5_000)
        clocked.saidNothing(TV)
        runCurrent()

        assertEquals(CastTrouble.SAID_NOTHING, (end.await() as CastStartEnd.Problem).trouble)
        assertEquals(1, clocked.toSay.value?.inARow)
    }

    @Test
    fun `a session that starts and is never heard of again ends when the wait is over`() = runTest {
        val clocked = CastStarts { currentTime }
        val end = clocked.connect(TV, WAIT_MS) {
            clocked.chosen(TV, ROUTE)
            clocked.sessionStarting(session, null)
            true
        }

        assertEquals(CastTrouble.SAID_NOTHING, (end as CastStartEnd.Problem).trouble)
        assertEquals(WAIT_MS, currentTime)
    }

    @Test
    fun `a TV that is gone from the list is said to be gone at once`() = runTest {
        val clocked = CastStarts { currentTime }
        val end = clocked.connect(TV, WAIT_MS) { false }

        assertEquals(CastTrouble.NOT_THERE, (end as CastStartEnd.Problem).trouble)
        assertEquals(0L, currentTime)
    }

    @Test
    fun `choosing another TV ends the wait for the first, with nothing said about it`() = runTest {
        val clocked = CastStarts { currentTime }
        val end = async { clocked.connect(TV, WAIT_MS) { true.also { clocked.chosen(TV, ROUTE) } } }
        runCurrent()
        clocked.chosen(OTHER, "other-route")
        runCurrent()

        assertEquals(CastStartEnd.LeftForAnother(TV, OTHER), end.await())
        assertNull(clocked.toSay.value)
    }

    @Test
    fun `Kid TV fails at once and says it itself, so it is not said twice`() = runTest {
        val clocked = CastStarts { currentTime }
        val connection = failedFor(clocked, saysItself = true).asTvConnection()

        assertEquals(TvConnection.Failed("the connection failed"), connection)
        assertEquals(0L, currentTime)
        assertNull(clocked.toSay.value)

        failedFor(clocked, saysItself = false)
        assertEquals("a tap elsewhere is said again", TV, clocked.toSay.value?.device)
    }

    private suspend fun TestScope.failedFor(clocked: CastStarts, saysItself: Boolean): CastStartEnd =
        async {
            clocked.connect(TV, WAIT_MS, saysItself) {
                val mine = Any()
                clocked.chosen(TV, ROUTE)
                clocked.sessionStarting(mine, null)
                clocked.failed(mine, "code 2278")
                true
            }
        }.await()

    private companion object {
        const val TV = "Living Room"
        const val OTHER = "Kitchen"
        const val ROUTE = "route-living-room"
        const val WAIT_MS = 20_000L
    }
}
