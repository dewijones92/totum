package com.dewijones92.totum.data.download

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class KeptStreamsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val target by lazy { File(temp.root, "film.media") }
    private val kept by lazy { KeptStreams(target).apply { open() } }

    private fun holds(stream: KeptStream, bytes: Int) = stream.file.writeBytes(ByteArray(bytes))

    @Test
    fun `only tries that brought too little new ground count, and one good try starts the count again`() = runTest {
        holds(kept.picture, MIB)
        kept.stoppedByTheNetwork()
        repeat(3) { kept.stoppedByTheNetwork() }
        assertFalse(kept.pictureGivenUp)

        holds(kept.picture, 2 * MIB)
        kept.stoppedByTheNetwork()
        repeat(3) { kept.stoppedByTheNetwork() }
        assertFalse("a mebibyte further began the count again", kept.pictureGivenUp)

        kept.stoppedByTheNetwork()
        assertTrue(kept.pictureGivenUp)
        kept.countTriesAfresh()
        assertFalse(kept.pictureGivenUp)
    }

    @Test
    fun `bytes fetched a second time are no new ground`() = runTest {
        holds(kept.picture, 4 * MIB)
        kept.stoppedByTheNetwork()
        repeat(4) { round ->
            holds(kept.picture, (round / 2 + 1) * MIB)
            kept.stoppedByTheNetwork()
        }

        assertTrue(kept.pictureGivenUp)
    }

    @Test
    fun `a try that ended because there is no signal does not count`() = runTest {
        holds(kept.picture, MIB)
        kept.stoppedByTheNetwork()
        withContext(FetchPermit { FetchRight.NO_SIGNAL }) { repeat(9) { kept.stoppedByTheNetwork() } }
        withContext(FetchPermit { FetchRight.NOT_THIS_NETWORK }) { repeat(9) { kept.stoppedByTheNetwork() } }

        assertFalse(kept.pictureGivenUp)
    }

    @Test
    fun `a stream goes on as the same file only, and may start afresh once`() {
        assertTrue(kept.picture.goesOnAs("itag=137&clen=9"))
        holds(kept.picture, 5)
        assertTrue(kept.picture.goesOnAs("itag=137&clen=9"))
        assertEquals(5, kept.picture.bytes)

        assertTrue(kept.picture.goesOnAs("itag=137&clen=8"))
        assertEquals(0, kept.picture.bytes)

        holds(kept.picture, 5)
        assertFalse(kept.picture.goesOnAs("itag=399&clen=8"))
        assertEquals(0, kept.picture.bytes)
    }

    @Test
    fun `an upgrade goes on with the parts of the first try, and parts untouched for a week are dropped`() {
        holds(kept.picture, 5)
        val upgrade = File(temp.root, "film.upgrade.media")

        assertEquals(5, KeptStreams(upgrade).apply { open() }.picture.bytes)

        val week = 7 * 24 * 3_600_000L
        val later = KeptStreams(target) { System.currentTimeMillis() + week + 60_000 }.apply { open() }
        assertEquals(0, later.picture.bytes)
    }

    private companion object {
        const val MIB = 1024 * 1024
    }
}
