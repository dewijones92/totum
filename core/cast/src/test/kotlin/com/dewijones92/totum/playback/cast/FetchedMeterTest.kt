package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Fetched
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FetchedMeterTest {

    private var clock = 0L
    private val waiting = mutableListOf<Pair<Long, () -> Unit>>()
    private val told = mutableListOf<Fetched>()
    private val meter = FetchedMeter({ ms, work -> waiting += clock + ms to work }, { clock }) { told += it }

    private fun asks(method: String = "GET") = HttpRequest(method, "/c/t/audio/0.m4s", emptyMap(), "192.0.2.9")

    private fun bytes(count: Int) = HttpReply.Bytes(Http.OK, "audio/mp4", ByteArray(count))

    private fun waits(ms: Long) {
        val until = clock + ms
        while (true) {
            val next = waiting.filter { it.first <= until }.minByOrNull { it.first } ?: break
            waiting -= next
            clock = next.first
            next.second()
        }
        clock = until
    }

    @Test
    fun `it is told every five seconds while something comes, and a last time without a speed`() {
        meter.counting(bytes(1_000), asks())
        waits(1_000)
        meter.counting(bytes(4_000), asks())
        waits(3_999)
        assertTrue(told.isEmpty())

        waits(1)
        assertEquals(listOf(Fetched(5_000, bitsPerSecond = 8_000)), told)
        waits(60_000)
        assertEquals(listOf(Fetched(5_000, bitsPerSecond = 8_000), Fetched(5_000)), told)
    }

    @Test
    fun `the speed is of the last stretch only, also after a pause`() {
        meter.counting(bytes(5_000), asks())
        waits(60_000)

        meter.counting(bytes(10_000), asks())
        waits(5_000)

        assertEquals(Fetched(15_000, bitsPerSecond = 16_000), told.last())
    }

    @Test
    fun `a stream counts for what was read of it, and a question about its size for nothing`() {
        val film = HttpReply.Stream(Http.OK, "video/mp4", 9_000, emptyMap()) { ByteArray(9_000).inputStream() }
        meter.counting(film, asks("HEAD"))
        waits(5_000)
        assertTrue(told.isEmpty())

        val counted = meter.counting(film, asks()) as HttpReply.Stream
        counted.open().use { from ->
            from.read()
            from.read(ByteArray(2_999))
        }
        waits(5_000)

        assertEquals(3_000, told.last().bytes)
    }
}
