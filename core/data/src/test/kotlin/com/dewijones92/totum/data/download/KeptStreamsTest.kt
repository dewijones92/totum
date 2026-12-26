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
        kept.countAfresh()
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
    fun `another height asked for counts everything afresh, the same height does not`() = runTest {
        kept.open(asked = 720)
        kept.picture.goesOnAs("itag=136&clen=9")
        holds(kept.picture, 5)
        assertTrue(kept.picture.goesOnAs("itag=136&clen=8"))
        holds(kept.picture, 5)
        repeat(5) { kept.stoppedByTheNetwork() }
        assertTrue(kept.anotherAddressIsWorthIt())
        kept.open(asked = 720)
        assertTrue(kept.pictureGivenUp)
        assertFalse(kept.anotherAddressIsWorthIt())

        kept.open(asked = 1080)

        assertFalse(kept.pictureGivenUp)
        assertTrue(kept.anotherAddressIsWorthIt())
        assertTrue("another height is another file, and no restart", kept.picture.goesOnAs("itag=137&clen=20"))
        holds(kept.picture, 5)
        assertTrue("the one restart is still to be had", kept.picture.goesOnAs("itag=137&clen=21"))
        holds(kept.picture, 5)
        assertFalse("a file that changes by itself is still counted", kept.picture.goesOnAs("itag=399&clen=22"))
    }

    @Test
    fun `a refusal is worth another address after a mebibyte more, and five times for each ask at most`() {
        holds(kept.picture, 5)
        assertTrue(kept.anotherAddressIsWorthIt())
        holds(kept.picture, MIB + 4)
        assertFalse("a byte short of a mebibyte", kept.anotherAddressIsWorthIt())
        for (mebibytes in 2..5) {
            holds(kept.picture, mebibytes * MIB)
            assertTrue("at $mebibytes MiB", KeptStreams(target).apply { open() }.anotherAddressIsWorthIt())
        }
        holds(kept.picture, 9 * MIB)
        assertFalse("the app was restarted between them, and five is still all", kept.anotherAddressIsWorthIt())

        kept.countAfresh()
        assertTrue("a new ask", kept.anotherAddressIsWorthIt())
    }

    @Test
    fun `only the sound from now on holds for the height that was asked for`() {
        kept.open(asked = 720)
        kept.dropForItsSoundOnly()
        kept.open(asked = 720)
        assertTrue(kept.onlyTheSoundFromNowOn)

        kept.open(asked = 1080)

        assertFalse(kept.onlyTheSoundFromNowOn)
    }

    @Test
    fun `the parts that are kept count as space taken by the file they belong to`() {
        target.writeBytes(ByteArray(7))
        kept.open(asked = 720)
        holds(kept.sound, 7)
        holds(kept.picture, 90)

        val noteOfTheHeight = "720".length
        assertEquals(104L + noteOfTheHeight, target.bytesWithItsKeptParts())
        kept.drop()
        assertEquals(7, target.bytesWithItsKeptParts())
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
