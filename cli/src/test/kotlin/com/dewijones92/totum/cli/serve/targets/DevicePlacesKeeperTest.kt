package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.DevicePlacesAsk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

class DevicePlacesKeeperTest {

    private val dir = Files.createTempDirectory("places").toFile()
    private val file = File(dir, "places.jsonl")
    private var now = 1_700_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun open() = DevicePlacesKeeper.open(file) { now }

    private fun DevicePlacesKeeper.reach(id: String, ms: Long, finished: Boolean = false, phone: String = "me") =
        reached(phone, PlaceReached(id, "🔈 Bar", ms, 3_600_000, finished))

    private fun DevicePlacesKeeper.places(phone: String = "me", after: Long = 0) =
        answer(DevicePlacesAsk(phone, after)).places.map { it.itemId to it.positionMs }

    @Test
    fun `a place is kept for its own phone only, with its length, its device and its time`() {
        val keeper = open()

        keeper.reach("a", 2_400_000)
        keeper.reach("b", 60_000, phone = "you")

        val place = keeper.answer(DevicePlacesAsk("me", 0)).places.single()
        assertEquals("a" to 2_400_000L, place.itemId to place.positionMs)
        assertEquals(3_600_000L, place.durationMs)
        assertEquals("🔈 Bar", place.label)
        assertEquals(now, place.atMs)
        assertEquals(listOf("b" to 60_000L), keeper.places("you"))
        assertEquals(emptyList<Pair<String, Long>>(), keeper.places("somebody"))
    }

    @Test
    fun `nothing is written while the place stands still, nor for the first seconds`() {
        val keeper = open()
        keeper.reach("a", 4_000)
        assertEquals(1, file.readLines().size)

        keeper.reach("a", 60_000)
        repeat(20) { keeper.reach("a", 60_400) }

        assertEquals("a header and one place", 2, file.readLines().size)
    }

    @Test
    fun `going back to the start is a place too, and playing a finished item a moment is not`() {
        val keeper = open()
        keeper.reach("a", 60_000)
        keeper.reach("a", 0)
        assertEquals(listOf("a" to 0L), keeper.places())

        keeper.reach("a", 3_599_000, finished = true)
        keeper.reach("a", 2_000)

        assertTrue(keeper.answer(DevicePlacesAsk("me", 0)).places.single().finished)
    }

    @Test
    fun `where and when the device began the item goes to the phone and survives a restart`() {
        open().reached("me", PlaceReached("a", "🔈 Bar", 900_000, 3_600_000, false, ItemStart(720_000, 780_000, now)))

        val place = open().answer(DevicePlacesAsk("me", 0)).places.single()

        assertEquals(720_000L, place.beganFromMs)
        assertEquals(780_000L, place.wentOnFromMs)
        assertEquals(now, place.wentOnAtMs)
    }

    @Test
    fun `a phone that asks after the last number is told only what is new`() {
        val keeper = open()
        keeper.reach("a", 60_000)
        keeper.reach("b", 60_000)
        val seen = keeper.answer(DevicePlacesAsk("me", 0)).latest

        keeper.reach("a", 90_000)

        assertEquals(listOf("a" to 90_000L), keeper.places(after = seen))
    }

    @Test
    fun `a restart keeps the places, the numbers and the epoch`() {
        val before = open().apply {
            reach("a", 60_000)
            reach("a", 90_000)
        }.answer(DevicePlacesAsk("me", 0))

        val after = open()

        assertEquals(before, after.answer(DevicePlacesAsk("me", 0)))
        after.reach("a", 120_000)
        assertEquals(before.latest + 1, after.answer(DevicePlacesAsk("me", 0)).latest)
    }

    @Test
    fun `a lost file starts a new epoch, so a phone reads it from its start`() {
        val before = open().apply { reach("a", 60_000) }.answer(DevicePlacesAsk("me", 0))
        file.delete()

        val after = open().answer(DevicePlacesAsk("me", before.latest))

        assertNotEquals(before.epoch, after.epoch)
        assertEquals(0L, after.latest)
    }

    @Test
    fun `an item sent again marks the place it had, until it moves`() {
        val keeper = open()
        keeper.reach("a", 60_000)
        keeper.sentAgain("me", listOf("a", "b"))

        assertTrue(open().answer(DevicePlacesAsk("me", 0)).places.single().beforeItWasSentAgain)
        keeper.reach("a", 2_000)
        assertEquals("the first seconds say nothing yet", listOf("a" to 60_000L), keeper.places())
        keeper.reach("a", 60_300)

        val place = keeper.answer(DevicePlacesAsk("me", 0)).places.single()
        assertEquals(60_300L, place.positionMs)
        assertEquals(false, place.beforeItWasSentAgain)
    }

    @Test
    fun `five hundred places at most, thirty days at most, and the file does not grow without end`() {
        val keeper = open()
        repeat(620) { keeper.reach("i$it", 60_000) }
        assertEquals(500, keeper.places().size)
        assertEquals("i120", keeper.places().first().first)

        repeat(4_000) { keeper.reach("i619", 60_000L + it * 2_000) }
        assertTrue("${file.readLines().size} lines", file.readLines().size <= 3_002)

        now += 31 * day
        keeper.reach("new", 60_000)
        assertEquals(listOf("new" to 60_000L), keeper.places())
    }

    @Test
    fun `only the service itself may read the file`() {
        open().reach("a", 60_000)

        assertEquals(
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            Files.getPosixFilePermissions(file.toPath()),
        )
    }
}
