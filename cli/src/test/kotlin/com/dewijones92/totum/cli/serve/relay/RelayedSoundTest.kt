package com.dewijones92.totum.cli.serve.relay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException

class RelayedSoundTest {

    private val film = ByteArray(1_000_000) { (it % 251).toByte() }
    private val waits = mutableListOf<Long>()
    private val askedFrom = mutableListOf<Int>()
    private var now = 0L
    private var youTubeAnswers = true
    private val sound = RelayedSound(
        "bar",
        clock = { now },
        sleep = {
            waits += it
            now += it
        },
        mayAskAgain = { youTubeAnswers },
    )

    private inner class BreaksAt(from: Int, private val at: Int, private val why: () -> IOException?) : InputStream() {
        private val bytes = ByteArrayInputStream(film, from, (at - from).coerceAtLeast(0))
        override fun read(): Int = error("read in blocks")
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val got = bytes.read(b, off, len)
            if (got < 0 && at < film.size) why()?.let { throw it }
            return got
        }
    }

    private fun reader(from: Int = 0, why: () -> IOException? = { null }, breaksAt: (nth: Int, from: Int) -> Int) =
        HealingRead(sound, from.toLong(), (film.size - from).toLong(), film.size.toLong()) { at ->
            askedFrom += at.toInt()
            BreaksAt(at.toInt(), breaksAt(askedFrom.size, at.toInt()), why)
        }

    private fun InputStream.readSome(bytes: Int): ByteArray = readNBytes(bytes)

    @Test
    fun `a whole sound is asked for once and is not cut short`() {
        assertArrayEquals(film, reader { _, _ -> film.size }.readAllBytes())

        assertEquals(listOf(0), askedFrom)
        assertNull(sound.cutShort())
    }

    @Test
    fun `a break that heals is one whole sound, asked for from the very byte it stopped at`() {
        val got = reader { nth, _ -> if (nth == 1) 400_000 else film.size }.readAllBytes()

        assertArrayEquals(film, got)
        assertEquals(listOf(0, 400_000), askedFrom)
        assertEquals(listOf(1_000L), waits)
        assertNull(sound.cutShort())
    }

    @Test
    fun `a break that stays is asked for three times, each wait longer, and is then cut short`() {
        val read = reader { _, _ -> 400_000 }

        assertEquals(400_000, read.readSome(400_000).size)
        assertTrue(runCatching { read.read(ByteArray(10)) }.exceptionOrNull() is IOException)

        assertEquals(listOf(1_000L, 2_000L, 4_000L), waits)
        assertEquals(listOf(0, 400_000, 400_000, 400_000), askedFrom)
        assertNotNull(sound.cutShort())
    }

    @Test
    fun `a new reader after a lasting break is not three more tries`() {
        runCatching { reader { _, _ -> 400_000 }.readAllBytes() }
        askedFrom.clear()

        runCatching { reader(from = 400_000) { _, _ -> 400_000 }.readAllBytes() }

        assertEquals(listOf(400_000), askedFrom)
        assertNotNull(sound.cutShort())
    }

    @Test
    fun `a few bytes are no progress, so a source that drips does not start the count again`() {
        runCatching { reader { _, from -> minOf(from + 1_000, film.size) }.readAllBytes() }

        assertEquals(listOf(1_000L, 2_000L, 4_000L), waits)
        assertNotNull(sound.cutShort())
    }

    @Test
    fun `some progress starts the tries again, but after ten heals with little between them it is given up`() {
        val drops = RelayedSound.REAL_PROGRESS_BYTES.toInt() + 1
        val long = ByteArray(drops * 20)
        var asked = 0
        val read = HealingRead(sound, 0, long.size.toLong(), long.size.toLong()) { at ->
            asked++
            ByteArrayInputStream(long, at.toInt(), drops)
        }

        runCatching { read.readAllBytes() }

        assertEquals(1 + RelayedSound.HEALS_AFTER_LITTLE, asked)
        assertTrue(waits.toString(), waits.all { it == RelayedSound.FIRST_WAIT_MS })
        assertNotNull(sound.cutShort())
    }

    private fun askedWhenItBreaksAfter(drops: List<Int>): List<Int> {
        val starts = drops.runningFold(0, Int::plus)
        val length = starts.last().toLong()
        val asked = mutableListOf<Int>()
        val read = HealingRead(sound, 0, length, length) { at ->
            asked += at.toInt()
            ByteArrayInputStream(ByteArray(drops[starts.indexOf(at.toInt())]))
        }
        assertEquals(length, read.transferTo(OutputStream.nullOutputStream()))
        assertEquals(starts.dropLast(1), asked)
        return asked
    }

    @Test
    fun `a long sound that breaks off thirty times with a megabyte in between is one whole sound`() {
        val asked = askedWhenItBreaksAfter(List(31) { RelayedSound.FREE_HEAL_BYTES.toInt() })

        assertEquals(31, asked.size)
        assertNull(sound.cutShort())
    }

    @Test
    fun `ten heals with little between them do not end a sound that then comes well`() {
        val little = List(RelayedSound.HEALS_AFTER_LITTLE) { RelayedSound.REAL_PROGRESS_BYTES.toInt() }

        askedWhenItBreaksAfter(little + List(5) { RelayedSound.FREE_HEAL_BYTES.toInt() })

        assertNull(sound.cutShort())
    }

    @Test
    fun `a source that says the file ends before that byte is not asked again, and refuses nothing else`() {
        runCatching { reader(why = { SourceAnswer.refusalIn(416) }) { _, _ -> 400_000 }.readAllBytes() }

        assertEquals(listOf(0), askedFrom)
        assertNull(sound.standingRefusal())
        assertNotNull(sound.cutShort())
    }

    @Test
    fun `a source that hangs at every try is given up in time for the player to be told`() {
        runCatching {
            reader(
                why = {
                    now += 20_000
                    SocketTimeoutException("timeout")
                },
            ) { _, _ -> 400_000 }.readAllBytes()
        }

        assertEquals("one more try, not three of twenty seconds each", listOf(0, 400_000), askedFrom)
        assertNotNull(sound.cutShort())
    }

    @Test
    fun `a refusal is never asked again`() {
        runCatching { reader(why = { SourceRefused(429) }) { _, _ -> 400_000 }.readAllBytes() }

        assertEquals(listOf(0), askedFrom)
        assertTrue(waits.isEmpty())
        assertEquals(429, sound.standingRefusal())
        now += RelayedSound.REFUSED_FOR_MS
        assertNull(sound.standingRefusal())
    }

    @Test
    fun `while YouTube is left alone a break is not asked for again`() {
        youTubeAnswers = false

        runCatching { reader { _, _ -> 400_000 }.readAllBytes() }

        assertEquals(listOf(0), askedFrom)
        assertNotNull(sound.cutShort())
    }

    @Test
    fun `a reader that leaves early has not been cut short`() {
        val read = reader { _, _ -> 400_000 }
        read.readSome(300_000)

        read.close()

        assertTrue(runCatching { read.read(ByteArray(10)) }.exceptionOrNull() is IOException)
        assertNull(sound.cutShort())
    }

    @Test
    fun `a seek leaves the old reader behind, and its break is not the sound's`() {
        youTubeAnswers = false
        val before = reader { _, _ -> 100_000 }
        before.readSome(100_000)
        reader(from = 600_000) { _, _ -> film.size }.readAllBytes()

        assertTrue(runCatching { before.read(ByteArray(10)) }.exceptionOrNull() is IOException)

        assertNull(sound.cutShort())
    }

    @Test
    fun `a break that a later reader gets past is not a cut`() {
        runCatching { reader { _, _ -> 400_000 }.readAllBytes() }
        assertNotNull(sound.cutShort())

        reader(from = 400_000) { _, _ -> film.size }.readAllBytes()

        assertNull(sound.cutShort())
    }

    @Test
    fun `a source that owed only the last few bytes counts as finished`() {
        val nearTheEnd = film.size - RelayedSound.WORTH_MISSING_BYTES.toInt() + 1

        runCatching { reader { _, _ -> nearTheEnd }.readAllBytes() }

        assertNull(sound.cutShort())
    }

    @Test
    fun `a sound left to the player is never called cut short`() {
        runCatching { reader { _, _ -> 400_000 }.readAllBytes() }

        sound.leaveToThePlayer("a test")

        assertNull(sound.cutShort())
    }
}
