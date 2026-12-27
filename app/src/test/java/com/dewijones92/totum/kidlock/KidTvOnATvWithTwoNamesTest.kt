package com.dewijones92.totum.kidlock

import com.dewijones92.totum.cast.CastStarts
import com.dewijones92.totum.cast.asTvConnection
import com.dewijones92.totum.cast.isOn
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.PinPlayed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list and the TV's own session can call one TV by two names. The real [CastStarts] says which TV is connected. */
@OptIn(ExperimentalCoroutinesApi::class)
class KidTvOnATvWithTwoNamesTest {

    private val playlist = Pin.Playlist("PL1", "Pimmy", null, music = false)
    private val lock = KidLock()
    private val store = InMemoryKidTvStore(KidTvChoice(playlist.key, LISTED), KidTvRunning())
    private val scopes = mutableListOf<CoroutineScope>()
    private var starts = CastStarts { 0L }
    private var played = 0
    private var connects = 0

    @After
    fun stopWatchers() = scopes.forEach { it.cancel() }

    private fun connectAs(listed: String, session: String) {
        starts.chosen(listed, "route of $listed")
        starts.connected(Any(), session)
    }

    private fun TestScope.kidTv(whileItMovesOver: () -> Unit = {}): KidTv {
        val from = starts
        return KidTv(
            store = store,
            pins = { listOf(playlist) },
            ports = KidTvPorts(
                connector = object : TvConnector {
                    override fun scan(): Flow<List<String>> = flowOf(listOf(LISTED))

                    override suspend fun connect(tvName: String): TvConnection {
                        connects++
                        return from.connect(tvName, CastStarts.WAIT_MS) {
                            connectAs(tvName, SESSION)
                            true
                        }.asTvConnection()
                    }

                    override fun isOn(tvName: String): Boolean = from.isOn(tvName)
                },
                castDevice = from.device,
                play = {
                    played++
                    PinPlayed.Started(showsPicture = true)
                },
                pause = {},
                endCast = from::ended,
                startingLabel = { title, tv -> "Starting $title on $tv" },
                settleHandOver = { whileItMovesOver() },
            ),
            lock = lock,
            operations = null,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + SupervisorJob()).also { scopes += it },
        )
    }

    @Test
    fun `the playlist plays there and kid mode stays on`() = runTest {
        val kidTv = kidTv()

        kidTv.tap("test")
        advanceUntilIdle()

        assertEquals(1, played)
        assertEquals(KidTvStatus.On(LISTED, "Pimmy"), kidTv.status.value)
        assertTrue(lock.modeOn.value)
    }

    @Test
    fun `a TV that is already casting is not connected to again, and kid mode stays on`() = runTest {
        connectAs(LISTED, SESSION)
        val kidTv = kidTv()

        kidTv.tap("test")
        advanceUntilIdle()

        assertEquals(0, connects)
        assertEquals(1, played)
        assertEquals(KidTvStatus.On(LISTED, "Pimmy"), kidTv.status.value)
        assertTrue(lock.modeOn.value)
    }

    @Test
    fun `after a restart its session is known by its own name only, and kid mode comes back and stays`() = runTest {
        kidTv().tap("test")
        advanceUntilIdle()
        scopes.forEach { it.cancel() }
        lock.tvOff("the app was closed")

        starts = CastStarts { 0L }
        starts.connected(Any(), SESSION)
        val kidTv = kidTv()
        advanceUntilIdle()

        assertEquals(KidTvStatus.On(LISTED, "Pimmy"), kidTv.status.value)
        assertTrue(lock.modeOn.value)
    }

    @Test
    fun `a cast that moves to another TV still ends kid mode`() = runTest {
        val kidTv = kidTv()
        kidTv.tap("test")
        advanceUntilIdle()

        connectAs("Bedroom", "Bedroom TV")
        advanceUntilIdle()

        assertEquals(KidTvStatus.Ready, kidTv.status.value)
        assertFalse(lock.modeOn.value)
    }

    @Test
    fun `another TV that takes over while it starts is not taken for the chosen one`() = runTest {
        val kidTv = kidTv(whileItMovesOver = { connectAs("Bedroom", "Bedroom TV") })

        kidTv.tap("test")
        advanceUntilIdle()

        assertEquals(KidTvStatus.Ready, kidTv.status.value)
        assertFalse(lock.modeOn.value)
        assertFalse(store.readRunning().on)
    }

    private companion object {
        const val LISTED = "Living room"
        const val SESSION = "Living room TV"
    }
}
