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

    private val going = DecodersGoing(most = 2, patienceMs = 1_000)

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
        val old = twoThatGo { Thread.sleep(400) }

        assertTrue("one of the old ones is gone first", going.whenFewAreGoing { going.stillGoing } < 2)
        old.forEach(Thread::join)
    }

    @Test
    fun `decoders that hang hold nobody up for long, and the next one is made all the same`() {
        val opens = CountDownLatch(1)
        val old = twoThatGo { opens.await() }

        val firstMs = msToMakeOne()
        assertTrue("$firstMs ms while they are waited for", firstMs < 5_000)
        old.forEach(Thread::join)
        assertEquals("they are left behind and counted", 2, going.stillGoing)
        val nextMs = msToMakeOne()
        assertTrue("$nextMs ms, and nobody waits for them again", nextMs < 500)

        opens.countDown()
        val limit = System.nanoTime() + 5_000_000_000
        while (going.stillGoing > 0 && System.nanoTime() < limit) Thread.sleep(5)
        assertEquals("they went after all", 0, going.stillGoing)
    }

    private fun msToMakeOne(): Long {
        val began = System.nanoTime()
        assertEquals("made", going.whenFewAreGoing { "made" })
        return (System.nanoTime() - began) / 1_000_000
    }

    @Test
    fun `a production that is stopped while it waits for room makes no decoder`() {
        val old = twoThatGo { Thread.sleep(700) }
        val made = AtomicInteger()

        Thread.currentThread().interrupt()
        assertThrows(InterruptedException::class.java) { going.whenFewAreGoing { made.incrementAndGet() } }

        assertEquals(0, made.get())
        old.forEach(Thread::join)
    }

    private fun twoThatGo(release: () -> Unit): List<Thread> {
        val old = List(2) { thread { going.letGo("old $it", release) } }
        val limit = System.nanoTime() + 5_000_000_000
        while (going.stillGoing < 2 && System.nanoTime() < limit) Thread.sleep(5)
        return old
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
