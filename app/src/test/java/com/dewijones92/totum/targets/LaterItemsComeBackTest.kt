package com.dewijones92.totum.targets

import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LaterItemsComeBackTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val bar = "🔈 Bar"
    private val b = MediaItemId("b")

    private inner class Case(private val noted: Begun = Begun.LATER, private val began: Long? = 12 * minute) {
        private var now = 1_700_000_000_000L
        private var seq = 0L
        private var wentOnFromMs = began
        private var wentOnAtMs = now
        private val rows = RowsInMemory { now }
        private val places = PlacesFromDevices(rows, { null }, clock = { now })

        suspend fun sentAt12() = apply {
            places.arrived(DevicePlacesAnswer("e", 0, now))
            phoneAt(12)
            places.sent(places.asTheyStand(listOf("b")) { noted })
        }

        fun phoneAt(minutes: Long) = phone(PlayState.InProgress(minutes * minute, hour))

        fun phone(state: PlayState) {
            now += minute
            rows.put("b", state)
        }

        fun deviceGoesOn(fromMinutes: Long? = began?.div(minute)) {
            now += minute
            wentOnFromMs = fromMinutes?.times(minute)
            wentOnAtMs = now
        }

        suspend fun deviceAt(minutes: Long, finished: Boolean = false) {
            now += minute
            val row = DevicePlace(
                ++seq,
                "b",
                bar,
                minutes * minute,
                hour,
                finished,
                atMs = now,
                beganFromMs = began,
                wentOnFromMs = wentOnFromMs,
                wentOnAtMs = wentOnAtMs.takeIf { wentOnFromMs != null },
            )
            places.arrived(DevicePlacesAnswer("e", seq, now, listOf(row)))
        }

        suspend fun state() = rows.playState(b)

        suspend fun at() = rows.resumePositionMs(b)?.div(minute)

        fun other() = places.others.value["b"]?.let { it.device to it.positionMs / minute }
    }

    @Test
    fun `D1, the device began at the phone's place and only it moved, so it is taken, also wound back`() = runTest {
        val case = Case().sentAt12()
        case.deviceGoesOn()

        case.deviceAt(14)
        assertEquals(14L, case.at())
        assertEquals(null to 12L, case.other())

        case.deviceAt(8)
        assertEquals("D6, wound back after it was taken", 8L, case.at())
        assertEquals("the phone's own", null to 12L, case.other())
    }

    @Test
    fun `without a word on where it began the phone's note decides, as with an older Pi`() = runTest {
        val case = Case(began = null).sentAt12()

        case.deviceAt(8)

        assertEquals(12L, case.at())
        assertEquals(bar to 8L, case.other())
    }

    @Test
    fun `D2 and D3, the phone went past it before the device began, so it stays until the device is past it`() =
        runTest {
            listOf(Begun.LATER, Begun.TOLD).forEach { noted ->
                val case = Case(noted).sentAt12()
                case.phoneAt(30)
                case.deviceGoesOn()

                case.deviceAt(14)
                assertEquals("$noted", 30L, case.at())
                assertEquals("$noted", bar to 14L, case.other())

                case.deviceAt(31)
                assertEquals("$noted", 31L, case.at())
                assertEquals("$noted", null to 30L, case.other())
            }
        }

    @Test
    fun `D4, heard to its end on the phone it keeps its mark, and the device's place is the other one`() = runTest {
        val case = Case().sentAt12()
        case.phone(PlayState.Played)
        case.deviceGoesOn()

        case.deviceAt(14)
        assertEquals(PlayState.Played, case.state())
        assertEquals(bar to 14L, case.other())

        case.deviceAt(59, finished = true)
        assertEquals(PlayState.Played, case.state())
    }

    @Test
    fun `D5, the phone went back, so the newer one wins`() = runTest {
        val case = Case().sentAt12()
        case.phoneAt(5)
        case.deviceGoesOn()

        case.deviceAt(14)

        assertEquals(14L, case.at())
        assertEquals(null to 5L, case.other())
    }

    @Test
    fun `D7, told its place but begun at its start, the phone's place stays`() = runTest {
        listOf(Begun.LATER, Begun.TOLD).forEach { noted ->
            val case = Case(noted, began = 0).sentAt12()
            case.deviceGoesOn()

            case.deviceAt(2)

            assertEquals("$noted", 12L, case.at())
            assertEquals("$noted", bar to 2L, case.other())
        }
    }

    @Test
    fun `paused at 13, heard to 30 on the phone, gone on from 13 the next day, the phone stays at 30`() = runTest {
        val case = Case(Begun.TOLD).sentAt12()
        case.deviceGoesOn()
        case.deviceAt(13)
        case.phoneAt(30)
        case.deviceGoesOn(fromMinutes = 13)

        case.deviceAt(15)

        assertEquals(30L, case.at())
        assertEquals("one tap away", bar to 15L, case.other())
    }

    @Test
    fun `a pause while the phone's place stood still changes nothing`() = runTest {
        val case = Case(Begun.TOLD).sentAt12()
        case.deviceGoesOn()
        case.deviceAt(13)
        case.deviceGoesOn(fromMinutes = 13)

        case.deviceAt(15)
        assertEquals(15L, case.at())

        case.deviceAt(10)
        assertEquals(10L, case.at())
    }

    @Test
    fun `wound back on the device while it plays, after the phone went on, the device is the newer one`() = runTest {
        val case = Case(Begun.TOLD).sentAt12()
        case.deviceGoesOn()
        case.phoneAt(30)

        case.deviceAt(20)

        assertEquals(20L, case.at())
        assertEquals(null to 30L, case.other())
    }

    @Test
    fun `of 7000 items sent at once the 300 half heard ones keep their notes`() {
        val halfHeard = (0 until 300).map { "i${it * 23}" }.toSet()
        val notes = (0 until 7_000).associate { "i$it" to NotedPlace(if ("i$it" in halfHeard) 720_000 else null, hour) }

        val book = PlaceBook().sent(notes)

        assertEquals(500, book.sentWith.size)
        assertTrue(book.sentWith.keys.containsAll(halfHeard))
    }
}
