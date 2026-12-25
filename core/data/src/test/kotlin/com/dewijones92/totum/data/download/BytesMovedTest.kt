package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Test

class BytesMovedTest {

    private fun movedBy(vararg reports: Pair<Long, Long?>): Long {
        var told = 0
        val moved = BytesMoved { _, _ -> told++ }
        reports.forEach { (place, total) -> moved.seen(DownloadState.Downloading(place, total)) }
        assertEquals("the first move is told once, and only when there was one", if (moved.inAll > 0) 1 else 0, told)
        return moved.inAll
    }

    @Test
    fun `bytes that were here before the attempt are not moved by it`() {
        assertEquals(0, movedBy(0L to null, 500L to 900L))
        assertEquals(100, movedBy(0L to null, 500L to 900L, 600L to 900L))
    }

    @Test
    fun `a file that is found whole moves nothing, and the file after it is counted by itself`() {
        assertEquals(0, movedBy(0L to null, 900L to 900L, 60L to 60L))
        assertEquals(30, movedBy(0L to null, 900L to 900L, 10L to 60L, 40L to 60L))
        assertEquals(1, movedBy(0L to null, 60L to 60L, 500L to 900L, 501L to 900L))
    }

    @Test
    fun `the end of a file may be told twice`() {
        assertEquals(400, movedBy(500L to 900L, 900L to 900L, 900L to 900L))
    }

    @Test
    fun `how far an attempt got counts every file once, also one that was here already`() {
        val attempt = BytesMoved { _, _ -> }
        val reached = listOf(0L to null, 900L to 900L, 900L to 900L, 10L to 60L, 40L to 60L, 20L to 60L, 60L to 60L)
            .map { (place, total) ->
                attempt.seen(DownloadState.Downloading(place, total))
                attempt.reached
            }

        assertEquals(listOf(0L, 900L, 900L, 910L, 940L, 940L, 960L), reached)
    }

    @Test
    fun `a file that starts again at its beginning moves nothing until it is past where it was`() {
        assertEquals(400, movedBy(0L to 900L, 400L to 900L, 100L to 900L, 300L to 900L))
        assertEquals(450, movedBy(0L to 900L, 400L to 900L, 100L to 900L, 450L to 900L))
    }
}
