package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class ADecoderIsLetGoInPeaceTest {

    /** It waits for its own thread and frees its memory as Media3 and the library do: an interrupt ends the wait. */
    private class ADecoder(worksMs: Long) {
        @Volatile var freed = false

        @Volatile var usedAfterItWasFreed = false

        private val decodes = thread {
            Thread.sleep(worksMs)
            usedAfterItWasFreed = freed
        }

        fun release() {
            try {
                decodes.join()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            freed = true
        }

        fun end() = decodes.join()
    }

    private val going = DecodersGoing(most = 2, waitsMs = 300)

    @Test
    fun `a decoder is freed after its last packet, also when its production was stopped by an interrupt before`() {
        val decoder = ADecoder(worksMs = 200)

        Thread.currentThread().interrupt()
        going.letGo("one", decoder::release)

        assertTrue("the caller still has its interrupt", Thread.interrupted())
        assertFreedInTime(decoder)
    }

    @Test
    fun `an interrupt while it is let go frees nothing too early either`() {
        val decoder = ADecoder(worksMs = 400)
        val producer = Thread.currentThread()
        val stops = thread {
            repeat(3) {
                Thread.sleep(80)
                producer.interrupt()
            }
        }

        going.letGo("one", decoder::release)

        assertTrue("the caller still has its interrupt", Thread.interrupted())
        stops.join()
        Thread.interrupted()
        assertFreedInTime(decoder)
    }

    @Test
    fun `quick jumps never leave more than so many decoders behind`() {
        val hangs = CountDownLatch(1)
        val old = List(2) { thread { going.letGo("old $it") { hangs.await() } } }
        val until = System.nanoTime() + 5_000_000_000
        while (going.stillGoing < 2 && System.nanoTime() < until) Thread.sleep(5)
        val made = AtomicInteger()

        assertThrows(IllegalStateException::class.java) { going.whenFewAreGoing { made.incrementAndGet() } }
        assertEquals("none was made", 0, made.get())

        hangs.countDown()
        old.forEach(Thread::join)
        assertEquals(1, going.whenFewAreGoing { made.incrementAndGet() })
        assertEquals(0, going.stillGoing)
    }

    @Test
    fun `a decoder that fails while it is let go ends nothing else and is not counted for ever`() {
        going.letGo("broken") { error("it broke") }

        assertEquals(0, going.stillGoing)
    }

    private fun assertFreedInTime(decoder: ADecoder) {
        decoder.end()
        assertTrue("it is freed", decoder.freed)
        assertFalse("its thread worked in memory that was freed", decoder.usedAfterItWasFreed)
    }
}
