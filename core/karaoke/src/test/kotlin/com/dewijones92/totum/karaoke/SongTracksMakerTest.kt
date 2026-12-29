package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.CountDownLatch

class SongTracksMakerTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** The parts of a piece are asked for at the same time. */
    private val fetched = Collections.synchronizedList(mutableListOf<String>())
    private var gone = emptySet<String>()
    private var room = Long.MAX_VALUE

    /** What the decoder leaves in before and after each piece. */
    private var silenceLeftIn = false
    private var rate = RATE

    /** The values begin again after [REPEATS] samples. No overlap is as long, so one that is ignored is seen. */
    private fun valueAt(sample: Int, of: SongPart) = (sample % REPEATS + 1) * (of.ordinal + 1)

    private fun track(part: SongPart, song: String = "a") = KaraokeTrack(
        part,
        channels = if (part == SongPart.PIANO) 2 else 1,
        cutAtStart = CUT,
        pieces = listOf(0 to 8_500, 7_500 to 9_000, 15_500 to 4_500).map { (from, samples) ->
            TrackPiece(HttpUrl.of("https://songs.example/$song/$part/$from/$samples"), from, samples)
        },
    )

    private fun song(name: String = "a", parts: List<SongPart> = SongPart.entries) =
        KaraokeTracks(RATE, SAMPLES, parts.map { track(it, name) })

    /** The address says what is in the piece, and "decoding" makes it. */
    private fun decoded(bytes: ByteArray): DecodedSound {
        val (part, from, samples) = bytes.decodeToString().split('/').takeLast(3)
        val of = SongPart.valueOf(part)
        val channels = if (of == SongPart.PIANO) 2 else 1
        val before = if (silenceLeftIn) CUT else 0
        val after = if (silenceLeftIn) 77 else 0
        val sound = ShortArray((before + samples.toInt() + after) * channels) { at ->
            val sample = at / channels - before
            if (sample in 0 until samples.toInt()) valueAt(from.toInt() + sample, of).toShort() else 0
        }
        return DecodedSound(sound, channels, rate)
    }

    private fun maker(decode: (ByteArray) -> DecodedSound? = ::decoded) = SongTracksMaker(
        dir = File(folder.root, "tracks"),
        ending = ".wav",
        fetch = { address ->
            fetched += address.value
            address.value.takeIf { it !in gone }?.toByteArray()
        },
        decode = decode,
        room = { room },
    )

    private fun framesOf(made: MadeTracks): List<List<Int>> {
        val sound = ByteBuffer.wrap((made as MadeTracks.Ready).file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        sound.position(FourTracks.HEADER_BYTES)
        return List(SAMPLES) { List(FourTracks.CHANNELS) { sound.short.toInt() } }
    }

    private fun assertEverySampleInItsPlace(made: MadeTracks) = framesOf(made).forEachIndexed { sample, frame ->
        val piano = valueAt(sample, SongPart.PIANO)
        val expected = listOf(valueAt(sample, SongPart.VOICE), piano, piano, valueAt(sample, SongPart.GUIDE))
        assertEquals("sample $sample", expected, frame)
    }

    @Test
    fun `every sample of every part is in its place, also where two pieces join`() = runTest {
        assertEverySampleInItsPlace(maker().make(song()) {})
    }

    @Test
    fun `the silence that a decoder leaves in is cut`() = runTest {
        silenceLeftIn = true

        assertEverySampleInItsPlace(maker().make(song()) {})
    }

    @Test
    fun `it is made once, and tells how far it is`() = runTest {
        val shares = mutableListOf<Float>()
        val made = maker().make(song()) { shares += it }

        assertEquals(List(9) { (it + 1) / 9f }, shares)
        assertEquals(made, maker().make(song()) {})
        assertEquals(9, fetched.size)
        assertEquals((made as MadeTracks.Ready).file, maker().kept(song()))
    }

    @Test
    fun `one that was cancelled ends before the next begins, and does not take its file away`() = runTest {
        val decoding = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val maker = maker { bytes ->
            decoding.countDown()
            goOn.await()
            decoded(bytes)
        }
        val first = launch(Dispatchers.IO) { maker.make(song()) {} }
        withContext(Dispatchers.IO) { decoding.await() }
        first.cancel()
        val second = async(Dispatchers.IO) { maker.make(song()) {} }
        withContext(Dispatchers.IO) { Thread.sleep(WAITING_MS) }
        assertEquals("the second began while the first still worked", 3, fetched.size)

        goOn.countDown()

        assertEverySampleInItsPlace(second.await())
        assertEquals(3 + 9, fetched.size)
    }

    @Test
    fun `a song without a singer has silence in the place of the voice`() = runTest {
        val made = maker().make(song(parts = listOf(SongPart.PIANO, SongPart.GUIDE))) {}

        assertTrue(framesOf(made).all { it[FourTracks.VOICE] == 0 && it[FourTracks.PIANO_LEFT] != 0 })
    }

    @Test
    fun `what goes wrong is told, and leaves nothing behind`() = runTest {
        gone = setOf(track(SongPart.GUIDE).pieces.last().address.value)
        assertEquals(MadeTracks.Failed(TracksProblem.NOT_FETCHED), maker().make(song()) {})
        gone = emptySet()

        assertEquals(MadeTracks.Failed(TracksProblem.NOT_DECODED), maker { null }.make(song()) {})
        rate = RATE * 2
        assertEquals("another speed", MadeTracks.Failed(TracksProblem.NOT_DECODED), maker().make(song()) {})
        rate = RATE

        room = FourTracks.bytesFor(SAMPLES)
        assertEquals(MadeTracks.Failed(TracksProblem.NO_ROOM), maker().make(song()) {})

        assertNull(maker().kept(song()))
        assertEquals(emptyList<File>(), File(folder.root, "tracks").listFiles().orEmpty().toList())
    }

    @Test
    fun `only the last four songs are kept, and one that is played again counts as new`() = runTest {
        val files = listOf("a", "b", "c", "d").mapIndexed { i, name ->
            (maker().make(song(name)) {} as MadeTracks.Ready).file.also { it.setLastModified(1_000_000L * (i + 1)) }
        }
        maker().kept(song("a"))

        maker().make(song("e")) {}

        assertTrue("a was played again", files[0].exists())
        assertFalse("b is the oldest", files[1].exists())
        assertEquals(4, File(folder.root, "tracks").listFiles().orEmpty().size)
    }

    private companion object {
        const val RATE = 8_000
        const val SAMPLES = 20_000
        const val CUT = 105
        const val REPEATS = 7_919
        const val WAITING_MS = 100L
    }
}
