package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.BYTES_PER_GB
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadRoomTest {

    private val gb = BYTES_PER_GB

    @Test
    fun `the floor is 2 GB and exactly the floor is enough`() {
        assertEquals(2 * gb, DownloadRoom.FLOOR_BYTES)
        assertFalse(DownloadRoom(2 * gb).short)
        assertTrue(DownloadRoom(2 * gb - 1).short)
    }

    @Test
    fun `free space that cannot be read never pauses downloads`() {
        val unknown = DownloadRoom(null)

        assertFalse(unknown.short)
        assertEquals("unknown", unknown.freeText)
        assertTrue(unknown.describe().contains("unreadable"))
    }

    @Test
    fun `it says the free space and the floor in the screen's gigabytes`() {
        val room = DownloadRoom((1.4 * gb).toLong())

        assertEquals("1.4\u00A0GB", room.freeText)
        assertEquals("2\u00A0GB", room.floorText)
        assertTrue(room.describe(), room.describe().startsWith("free=1.4\u00A0GB (1400000000 bytes) floor=2\u00A0GB"))
    }

    @Test
    fun `watching it emits when the answer or the shown size changes, not on every check`() = runTest {
        var free: Long? = 5 * gb
        val seen = mutableListOf<DownloadRoom>()
        DownloadRoom.watch({ free }, everyMs = 1_000).onEach { seen += it }.launchIn(backgroundScope)
        runCurrent()

        free = 5 * gb - 1_000
        advanceTimeBy(1_001)
        free = 1 * gb
        advanceTimeBy(1_000)
        free = 1 * gb + 1_000
        advanceTimeBy(1_000)
        free = 3 * gb
        advanceTimeBy(1_000)

        assertEquals(listOf("5\u00A0GB", "1\u00A0GB", "3\u00A0GB"), seen.map { it.freeText })
        assertEquals(listOf(false, true, false), seen.map { it.short })
    }

    @Test
    fun `the pause is reported only while automatic downloads are on and the room is short`() = runTest {
        val room = MutableStateFlow(DownloadRoom(1 * gb))
        val on = MutableStateFlow(true)
        val seen = mutableListOf<DownloadRoom?>()
        DownloadRoom.pausedWhile(room, on).onEach { seen += it }.launchIn(backgroundScope)
        runCurrent()
        assertTrue(seen.last()?.short == true)

        on.value = false
        runCurrent()
        assertNull(seen.last())

        on.value = true
        room.value = DownloadRoom(3 * gb)
        runCurrent()
        assertNull(seen.last())
    }
}
