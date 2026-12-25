package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.RandomStarts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class PlacesWhenPlayIsPressedTest {

    private val second = 1_000L
    private val minute = 60 * second
    private val hour = 60 * minute
    private val bar = "🔈 Bar"
    private val a = MediaItemId("a")

    private var now = 1_700_000_000_000L
    private var loaded: String? = null
    private var playing: String? = null
    private var linedUp: String? = null
    private var moved = false
    private var seq = 0L
    private val lines = mutableListOf<String>()

    private val rows = RowsInMemory { now }
    private val places = PlacesFromDevices(
        rows,
        { loaded },
        { playing },
        clock = { now },
        linedUp = { linedUp },
        movedWhilePaused = { _, _ -> moved },
    )

    private class Account(rows: PlaybackProgressStore) : PlaybackProgressStore by rows {
        var asked = 0
        var furtherAtMs: Long? = null

        override suspend fun watchedFurtherElsewhereMs(
            itemId: MediaItemId,
            playingAtMs: Long,
            pausedMs: Long?,
        ): Long? {
            asked++
            return furtherAtMs
        }
    }

    private val account = Account(rows)
    private val store = DevicePlacesProgressStore(account) { places }

    @Before
    fun quiet() {
        Vitals.clear()
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
    }

    @After
    fun tidy() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
        Vitals.clear()
    }

    private suspend fun arrives(id: String, ms: Long, finished: Boolean = false) =
        places.arrived(answer(DevicePlace(++seq, id, bar, ms, hour, finished, atMs = now)))

    private fun answer(vararg held: DevicePlace) = DevicePlacesAnswer("e", seq, now, held.toList())

    private suspend fun sentAt12AndHeardTo(ms: Long, finished: Boolean = false) {
        places.arrived(answer())
        rows.put("a", PlayState.InProgress(12 * minute, hour))
        loaded = "a"
        places.sent(places.asTheyStand(listOf("a")) { Begun.TOLD })
        now += minute
        arrives("a", ms, finished)
        assertEquals("it waits while it is loaded", 12 * minute, rows.resumePositionMs(a))
        now += minute
    }

    private suspend fun pressPlayAt(ms: Long, pausedMs: Long? = 2 * minute): Long? {
        playing = "a"
        return store.watchedFurtherElsewhereMs(a, ms, pausedMs)
    }

    private fun other() = places.others.value["a"]?.let { it.device to it.positionMs }

    private fun count(name: String) = Vitals.snapshot()["devicePlaces.$name"]

    @Test
    fun `play pressed on the phone after the speaker goes on where the speaker was`() = runTest {
        sentAt12AndHeardTo(40 * minute)

        assertEquals(40 * minute, pressPlayAt(12 * minute))

        assertEquals(40 * minute, rows.resumePositionMs(a))
        assertEquals("the phone's own place is not lost", null to 12 * minute, other())
        assertEquals("one jump at most", 0, account.asked)
        assertEquals("the message can name it", bar, places.deviceOf("a", 40 * minute))
    }

    @Test
    fun `the small step back on a resume, saved just before, does not keep the phone's place`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        rows.put("a", PlayState.InProgress(12 * minute - 15 * second, hour))

        assertEquals(40 * minute, pressPlayAt(12 * minute))
        assertEquals(null to 12 * minute, other())
    }

    @Test
    fun `an item the phone went on with after the speaker stays where the phone is`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        rows.put("a", PlayState.InProgress(15 * minute, hour))
        now += 10 * second

        assertNull(pressPlayAt(15 * minute, pausedMs = 10 * second))

        assertEquals(15 * minute, rows.resumePositionMs(a))
        assertEquals(bar to 40 * minute, other())
        assertEquals("the account is asked as before", 1, account.asked)
    }

    @Test
    fun `an app opened again on the paused item uses the time its place was saved`() = runTest {
        sentAt12AndHeardTo(40 * minute)

        assertEquals(40 * minute, pressPlayAt(12 * minute, pausedMs = null))
    }

    @Test
    fun `what Play will do is said before the press, and it is what Play then does`() = runTest {
        sentAt12AndHeardTo(40 * minute)

        assertEquals(40 * minute, places.playGoesOnFrom("a", 12 * minute)?.positionMs)

        assertEquals("only said", 12 * minute, rows.resumePositionMs(a))
        assertEquals(bar to 40 * minute, other())
        assertEquals(40 * minute, pressPlayAt(12 * minute))
    }

    @Test
    fun `nothing is said before the press when Play would stay at the phone's place`() = runTest {
        sentAt12AndHeardTo(5 * minute)
        assertNull("further back", places.playGoesOnFrom("a", 12 * minute))

        now += minute
        arrives("a", 40 * minute)
        rows.put("a", PlayState.InProgress(15 * minute, hour))
        assertNull("only just paused", places.playGoesOnFrom("a", 15 * minute))
        now += minute
        assertNull("the phone went on last", places.playGoesOnFrom("a", 15 * minute))
        assertNull(pressPlayAt(15 * minute, pausedMs = minute))
    }

    @Test
    fun `nothing is said before the press when the item was moved while paused, as Play then does not ask`() =
        runTest {
            sentAt12AndHeardTo(40 * minute)
            moved = true

            assertNull(places.playGoesOnFrom("a", 12 * minute))
            assertEquals("it is still the other place", bar to 40 * minute, other())
        }

    @Test
    fun `a place that comes for an item already lined up waits, and no start names it`() = runTest {
        val told = mutableListOf<QueueNotice.CarriedOn>()
        places.starts.tell = { told += it }
        places.arrived(answer())
        rows.put("a", PlayState.InProgress(12 * minute, hour))
        places.sent(places.asTheyStand(listOf("a")) { Begun.TOLD })
        now += minute
        assertEquals("lined up here", 12 * minute, store.resumePositionMs(a))
        linedUp = "a"

        arrives("a", 40 * minute)
        assertEquals(12 * minute, rows.resumePositionMs(a))

        linedUp = null
        loaded = "a"
        playing = "a"
        places.starts.starting(a)
        assertEquals("the player is there already", 12 * minute, store.resumePositionMs(a))
        assertEquals(emptyList<QueueNotice>(), told)
        assertEquals("the speaker's place is kept", bar to 40 * minute, other())
    }

    @Test
    fun `a store that fails says nothing and stops nothing`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        val failing = object : PlaybackProgressStore by rows {
            override suspend fun lastSavedAtEpochMs(itemId: MediaItemId): Long? = error("the database is closed")
        }
        val shown = PlacesFromDevices(failing, { loaded }, { playing }, load = { places.book }, clock = { now })

        assertNull(shown.playGoesOnFrom("a", 12 * minute))
        assertEquals("1", count("failed"))
    }

    @Test
    fun `a speaker that was wound back or heard it to the end does not move a resume, and the account is asked`() =
        runTest {
            account.furtherAtMs = 20 * minute
            sentAt12AndHeardTo(5 * minute)
            assertEquals(20 * minute, pressPlayAt(12 * minute))
            assertEquals(bar to 5 * minute, other())

            now += minute
            arrives("a", hour, finished = true)
            assertEquals(20 * minute, pressPlayAt(12 * minute))
            assertEquals(2, account.asked)
            assertEquals(12 * minute, rows.resumePositionMs(a))
        }

    @Test
    fun `a tap on the paused item starts where the speaker was, also further back`() = runTest {
        sentAt12AndHeardTo(5 * minute)

        assertEquals(5 * minute, store.resumePositionMs(a))
        assertEquals(null to 12 * minute, other())
    }

    @Test
    fun `asking where an item resumes moves nothing while the phone plays it`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        playing = "a"

        assertEquals(12 * minute, store.resumePositionMs(a))
        assertEquals(bar to 40 * minute, other())
    }

    @Test
    fun `sent to a device again it starts at the waiting place, and nothing is written on the phone`() = runTest {
        sentAt12AndHeardTo(40 * minute)

        assertEquals(40 * minute, store.resumePointForADevice(a))

        assertEquals(12 * minute, rows.resumePositionMs(a))
        assertEquals(bar to 40 * minute, other())
        val noted = places.asTheyStand(listOf("a")) { Begun.TOLD }["a"]
        assertEquals("noted as the phone's own", NotedPlace(12 * minute, hour, begun = Begun.TOLD), noted)
        assertEquals("the place still waits for play", 40 * minute, pressPlayAt(12 * minute))
    }

    @Test
    fun `sent to a device again after the phone went on, it starts at the phone's place`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        rows.put("a", PlayState.InProgress(15 * minute, hour))

        assertEquals(15 * minute, store.resumePointForADevice(a))
        assertEquals(bar to 40 * minute, other())
    }

    @Test
    fun `sent to a device while the phone plays it, or after the speaker finished it, the phone's place is used`() =
        runTest {
            sentAt12AndHeardTo(40 * minute)
            playing = "a"
            assertEquals(12 * minute, store.resumePointForADevice(a))

            playing = null
            arrives("a", hour, finished = true)
            assertEquals(12 * minute, store.resumePointForADevice(a))
        }

    @Test
    fun `a random start wins over a waiting place when the item is sent`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        val random = RandomStarts(store, null, backgroundScope, Random(3))
        val item = MediaItem(a, SourceId("s"), "a", publishedAt = null, duration = 10.minutes)
        assertEquals(40 * minute, random.startOnADevice(a, store))

        random.assign(listOf(item), "test", atRandom = true)

        assertEquals(checkNotNull(random.peek(a)), random.startOnADevice(a, store))
        assertTrue("inside ten minutes", checkNotNull(random.peek(a)) < 10 * minute)
    }

    @Test
    fun `play does not wait for a long answer from the Pi, and starts at the phone's place`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        val reading = readingThatHangs()
        val before = currentTime

        assertEquals(12 * minute, rows.savedPlaces()[a]?.state?.let { (it as PlayState.InProgress).positionMs })
        assertNull(places.furtherThan("a", 12 * minute, 2 * minute))
        places.aboutToStart("a")

        assertTrue("waited ${currentTime - before}ms for two asks", currentTime - before <= 600)
        assertEquals("2", count("busy"))
        rows.gate?.complete(Unit)
        reading.join()
        assertEquals("the lock was left free", 40 * minute, pressPlayAt(12 * minute))
    }

    private fun TestScope.readingThatHangs() = launch {
        rows.gate = CompletableDeferred()
        arrives("b", 10 * minute)
    }.also { runCurrent() }

    @Test
    fun `a store that fails never stops a start`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        rows.broken = true

        places.aboutToStart("a")

        assertEquals("1", count("failed"))
        rows.broken = false
        assertEquals("it still waits", 40 * minute, pressPlayAt(12 * minute))
    }

    @Test
    fun `the log has both places and both ages, and the jump has its own count`() = runTest {
        sentAt12AndHeardTo(40 * minute)
        pressPlayAt(12 * minute)

        val line = lines.single { "carries on at" in it }
        assertTrue(line, "a carries on at 2400000ms, reached on $bar, not at the phone's 720000ms" in line)
        assertTrue(line, "age=60000ms phoneAge=120000ms" in line)
        assertEquals("1", count("carriedOn"))
    }

    @Test
    fun `an item let go late stays the speaker's when another item saves its old place again`() = runTest {
        places.arrived(answer())
        rows.put("a", PlayState.InProgress(12 * minute, hour))
        places.sent(places.asTheyStand(listOf("a")) { Begun.TOLD })
        val paused = 12 * minute + 20 * second
        rows.put("a", PlayState.InProgress(paused, hour))
        places.paused("a", checkNotNull(NotedPlace.whereItPaused(paused, hour)))
        now += minute
        val heard = DevicePlace(++seq, "a", bar, 40 * minute, hour, atMs = now)
        now += minute
        rows.put("a", PlayState.InProgress(paused, hour))

        places.arrived(answer(heard))

        assertEquals(40 * minute, rows.resumePositionMs(a))
    }

    @Test
    fun `where it paused is noted the way the phone saves it`() {
        assertNull("too soon to be saved", NotedPlace.whereItPaused(4_999, hour))
        assertEquals(NotedPlace(5_000, hour), NotedPlace.whereItPaused(5_000, hour))
        assertEquals(NotedPlace(5_000, null), NotedPlace.whereItPaused(5_000, null))
        assertEquals(NotedPlace(played = true), NotedPlace.whereItPaused(hour - second, hour))
    }
}
