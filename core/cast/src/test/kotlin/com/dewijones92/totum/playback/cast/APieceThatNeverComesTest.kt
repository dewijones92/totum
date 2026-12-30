package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class APieceThatNeverComesTest {

    /** Says that there are two and gives one, and by the time it ends somebody waits for the other. */
    private val endsTooSoon = object : MadeInPieces {
        override val pieces = 2
        override fun placeUs(piece: Int) = piece * 1_000_000L
        override fun askedFor(piece: Int) = placeUs(piece)
        override fun pastTheEnd(piece: Int, last: Int): ByteArray = error("it ends with $last")
        override fun make(first: Int, sourceUs: Long, trustedEndUs: Long?, run: PieceRun) {
            if (first == 0) run.publish(0, byteArrayOf(1))
            Thread.sleep(300)
            run.ended()
        }
    }

    @Test
    fun `whoever waits for a piece hears at once that there is none`() {
        val pieces = PiecesOnDemand("picture", "film", endsTooSoon, waitMs = 20_000)
        assertEquals(1, pieces.get(0).size)
        val began = System.nanoTime()

        val said = assertThrows(IllegalStateException::class.java) { pieces.get(1) }

        assertEquals("it ends with 0", said.message)
        assertTrue((System.nanoTime() - began) / 1_000_000 < 10_000)
        pieces.close()
    }

    /** The first production waits for its decoder until somebody stops it, as it does while old ones are let go. */
    private val waitsForItsDecoder = object : MadeInPieces {
        val waits = CountDownLatch(1)
        val stopped = AtomicReference<Thread>()
        val thrown = AtomicReference<Throwable>()
        override val pieces = 100
        override fun placeUs(piece: Int) = piece * 1_000_000L
        override fun askedFor(piece: Int) = placeUs(piece)
        override fun pastTheEnd(piece: Int, last: Int): ByteArray = error("it ends with $last")
        override fun make(first: Int, sourceUs: Long, trustedEndUs: Long?, run: PieceRun) {
            if (first == 0) {
                stopped.set(Thread.currentThread())
                Thread.currentThread().setUncaughtExceptionHandler { _, e -> thrown.set(e) }
                waits.countDown()
                CountDownLatch(1).await()
            }
            run.publish(first, byteArrayOf(first.toByte()))
        }
    }

    @Test
    fun `a jump while a decoder is waited for is no failure, and the piece jumped to comes`() {
        val pieces = PiecesOnDemand("audio", "film", waitsForItsDecoder, waitMs = 5_000)
        val before = CompletableFuture.runAsync { runCatching { pieces.get(0) } }
        assertTrue(waitsForItsDecoder.waits.await(5, TimeUnit.SECONDS))

        assertEquals(50, pieces.get(50).single().toInt())
        waitsForItsDecoder.stopped.get().join(5_000)
        assertFalse("it stopped", waitsForItsDecoder.stopped.get().isAlive)
        assertNull("on a phone this would end the whole app", waitsForItsDecoder.thrown.get())

        pieces.close()
        before.cancel(true)
    }
}
