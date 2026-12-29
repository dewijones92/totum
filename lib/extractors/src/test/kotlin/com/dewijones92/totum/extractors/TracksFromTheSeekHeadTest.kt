package com.dewijones92.totum.extractors

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import com.dewijones92.totum.extractors.MkvBytes.Order
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

@OptIn(UnstableApi::class)
class TracksFromTheSeekHeadTest {

    private class Output : ExtractorOutput {
        val tracks = mutableListOf<Pair<Int, Int>>()
        var endTracksCalls = 0
        var seekMapSeen = false
        val prepared get() = endTracksCalls > 0 && seekMapSeen

        override fun track(id: Int, type: Int): TrackOutput {
            tracks += id to type
            return object : TrackOutput {
                override fun format(format: Format) = Unit
                override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int) =
                    C.RESULT_END_OF_INPUT

                override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = Unit
                override fun sampleMetadata(
                    timeUs: Long,
                    flags: Int,
                    size: Int,
                    offset: Int,
                    cryptoData: TrackOutput.CryptoData?,
                ) = Unit
            }
        }

        override fun endTracks() {
            endTracksCalls++
        }

        override fun seekMap(seekMap: SeekMap) {
            seekMapSeen = true
        }
    }

    private class FakeMatroska(private val cuesAt: Long) : Extractor {
        lateinit var output: ExtractorOutput
        val seeks = mutableListOf<Long>()
        private var cuesStarted = false
        private var returnTo = -1L

        override fun sniff(input: ExtractorInput) = true

        override fun init(output: ExtractorOutput) {
            this.output = output
        }

        override fun seek(position: Long, timeUs: Long) {
            seeks += position
        }

        override fun release() = Unit

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            while (true) {
                val first = ByteArray(1)
                if (!input.readFully(first, 0, 1, true)) return Extractor.RESULT_END_OF_INPUT
                val idLength = Integer.numberOfLeadingZeros(first[0].toInt() and 0xFF) - 24 + 1
                val idBytes = ByteArray(idLength).also { it[0] = first[0] }
                if (idLength > 1) input.readFully(idBytes, 1, idLength - 1)
                val id = idBytes.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
                val sizeBytes = ByteArray(SIZE_BYTES).also { input.readFully(it, 0, SIZE_BYTES) }
                val size = (ByteBuffer.wrap(sizeBytes).long and SIZE_MASK).toInt()
                when (id) {
                    MkvBytes.SEGMENT -> Unit
                    MkvBytes.CLUSTER -> {
                        if (!cuesStarted) {
                            cuesStarted = true
                            returnTo = input.position
                            seekPosition.position = cuesAt
                            return Extractor.RESULT_SEEK
                        }
                        input.skipFully(size)
                    }
                    MkvBytes.TRACKS -> {
                        val payload = ByteArray(size).also { input.readFully(it, 0, size) }
                        reportTracks(payload)
                    }
                    MkvBytes.CUES -> {
                        input.skipFully(size)
                        output.seekMap(SeekMap.Unseekable(C.TIME_UNSET))
                        seekPosition.position = returnTo
                        return Extractor.RESULT_SEEK
                    }
                    else -> input.skipFully(size)
                }
            }
        }

        private fun reportTracks(payload: ByteArray) {
            val entries = EbmlCursor(payload, payload.size)
            while (entries.pos < payload.size) {
                entries.id()
                val length = entries.length().toInt()
                val entry = EbmlCursor(payload, entries.pos + length, entries.pos)
                var number = 0
                var type = 0
                while (entry.pos < entry.size) {
                    val childId = entry.id()
                    val childLength = entry.length().toInt()
                    if (childId == TRACK_NUMBER) number = entry.unsigned(childLength).toInt()
                    if (childId == TRACK_TYPE) type = entry.unsigned(childLength).toInt()
                    entry.pos += childLength
                }
                output.track(
                    number,
                    if (type == 1) C.TRACK_TYPE_VIDEO else C.TRACK_TYPE_AUDIO
                ).format(Format.Builder().build())
                entries.pos += length
            }
            output.endTracks()
        }
    }

    private class Counting(private val bytes: ByteArray, start: Long) : DataReader {
        private var cursor = start
        var served = 0L

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (cursor >= bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length.toLong(), bytes.size - cursor).toInt()
            System.arraycopy(bytes, cursor.toInt(), target, offset, count)
            cursor += count
            served += count
            return count
        }
    }

    private class PeekCounting(private val source: ExtractorInput) : ExtractorInput by source {
        private var ahead = 0
        var extent = 0
            private set

        override fun peek(target: ByteArray, offset: Int, length: Int): Int {
            val got = source.peek(target, offset, length)
            if (got > 0) ahead += got
            extent = maxOf(extent, ahead)
            return got
        }

        override fun resetPeekPosition() {
            ahead = 0
            source.resetPeekPosition()
        }
    }

    private fun bytesPeekedByTheFirstRead(bytes: ByteArray): Int {
        val wrapper = TracksFromTheSeekHead(FakeMatroska(cuesAt = 0))
        wrapper.init(Output())
        val input = PeekCounting(DefaultExtractorInput(Counting(bytes, 0), 0, bytes.size.toLong()))
        wrapper.read(input, PositionHolder())
        return input.extent
    }

    private class Prepared(val output: Output, val bytesRead: Long, val reopenedAt: List<Long>, val ended: Boolean)

    private fun prepare(extractor: Extractor, bytes: ByteArray): Prepared {
        val output = Output()
        extractor.init(output)
        val holder = PositionHolder()
        val reopenedAt = mutableListOf<Long>()
        var position = 0L
        var bytesRead = 0L
        var ended = false
        var reads = 0
        while (!output.prepared && !ended && reads < MAX_READS) {
            val reader = Counting(bytes, position)
            val input = DefaultExtractorInput(reader, position, bytes.size.toLong())
            var result = Extractor.RESULT_CONTINUE
            while (result == Extractor.RESULT_CONTINUE && !output.prepared && reads++ < MAX_READS) {
                result = extractor.read(input, holder)
            }
            bytesRead += reader.served
            if (result == Extractor.RESULT_SEEK) {
                position = holder.position
                reopenedAt += position
            } else if (result == Extractor.RESULT_END_OF_INPUT) {
                ended = true
            }
        }
        return Prepared(output, bytesRead, reopenedAt, ended)
    }

    private fun preparedByTheWrapper(layout: MkvBytes.Layout): Pair<Prepared, FakeMatroska> {
        val fake = FakeMatroska(layout.cuesAt)
        return prepare(TracksFromTheSeekHead(fake), layout.bytes) to fake
    }

    @Test
    fun aTrackListAtTheEndIsReadWithoutReadingThroughTheClusters() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        val (prepared, _) = preparedByTheWrapper(layout)

        assertEquals(listOf(1 to C.TRACK_TYPE_VIDEO, 2 to C.TRACK_TYPE_AUDIO), prepared.output.tracks)
        assertTrue(
            "read ${prepared.bytesRead} bytes of a ${layout.clusterRegionBytes} byte cluster region",
            prepared.bytesRead < layout.clusterRegionBytes / 2,
        )
    }

    @Test
    fun theDetourGoesToTheTracksThenBackToTheFirstClusterThenOnToTheCues() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        val (prepared, _) = preparedByTheWrapper(layout)

        assertEquals(listOf(layout.tracksAt, layout.clusterAt, layout.cuesAt), prepared.reopenedAt.take(3))
        assertEquals(1, prepared.output.endTracksCalls)
    }

    @Test
    fun withoutTheDetourTheTracksAreOnlyFoundAfterReadingEveryCluster() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        val prepared = prepare(FakeMatroska(layout.cuesAt), layout.bytes)

        assertTrue(
            "read only ${prepared.bytesRead} bytes before the tracks arrived",
            prepared.bytesRead >= layout.clusterRegionBytes,
        )
    }

    @Test
    fun aTrackListUpFrontTakesNoDetour() {
        val layout = MkvBytes.layout(Order.TRACKS_FIRST)

        val (prepared, fake) = preparedByTheWrapper(layout)

        assertEquals(layout.cuesAt, prepared.reopenedAt.first())
        assertEquals(2, prepared.output.tracks.size)
        assertTrue(fake.seeks.isEmpty())
    }

    @Test
    fun aLateTrackListNoSeekHeadEntryNamesTakesNoDetour() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_UNNAMED)

        val (prepared, fake) = preparedByTheWrapper(layout)

        assertTrue(prepared.bytesRead >= layout.clusterRegionBytes)
        assertTrue(fake.seeks.isEmpty())
        assertFalse(prepared.reopenedAt.contains(layout.tracksAt))
    }

    @Test
    fun aSeekHeadThatPointsAtNothingIsGivenUpOnAndPlaybackCarriesOnFromTheFirstCluster() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED_WRONGLY)

        val (prepared, fake) = preparedByTheWrapper(layout)

        assertEquals(listOf(layout.clusterAt), fake.seeks)
        assertEquals(layout.clusterAt, prepared.reopenedAt.getOrNull(1))
        assertTrue(prepared.output.tracks.isNotEmpty())
    }

    @Test
    fun aTrackListUpFrontIsDecidedFromAFewKilobytesNotTheWholeWindow() {
        val layout = MkvBytes.layout(Order.TRACKS_FIRST)

        val peeked = bytesPeekedByTheFirstRead(layout.bytes)

        assertTrue("peeked $peeked bytes before reading anything", peeked <= FIRST_WINDOW_BYTES)
    }

    @Test
    fun aTrackListAtTheEndIsAlsoDecidedFromAFewKilobytes() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)

        val peeked = bytesPeekedByTheFirstRead(layout.bytes)

        assertTrue("peeked $peeked bytes before reading anything", peeked <= FIRST_WINDOW_BYTES)
    }

    @Test
    fun aHeadWithPaddingBeforeTheFirstClusterIsPeekedFurtherOnlyAsFarAsItNeeds() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED, voidBytes = PADDING_BYTES)

        val peeked = bytesPeekedByTheFirstRead(layout.bytes)
        val (prepared, _) = preparedByTheWrapper(layout)

        assertTrue("peeked only $peeked bytes of a ${layout.clusterAt} byte head", peeked >= layout.clusterAt)
        assertTrue("peeked $peeked bytes", peeked < MatroskaHead.WINDOW_BYTES)
        assertEquals(layout.tracksAt, prepared.reopenedAt.first())
        assertEquals(2, prepared.output.tracks.size)
    }

    @Test
    fun aHeadThatNeverReachesAClusterIsGivenUpOnAtTheCap() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED, voidBytes = MatroskaHead.WINDOW_BYTES * 2)

        val peeked = bytesPeekedByTheFirstRead(layout.bytes)
        val (prepared, fake) = preparedByTheWrapper(layout)

        assertEquals(MatroskaHead.WINDOW_BYTES, peeked)
        assertTrue(fake.seeks.isEmpty())
        assertFalse(prepared.reopenedAt.contains(layout.tracksAt))
    }

    @Test
    fun aSeekBeforeTheDetourHasFinishedDropsIt() {
        val layout = MkvBytes.layout(Order.TRACKS_LAST_NAMED)
        val fake = FakeMatroska(layout.cuesAt)
        val wrapper = TracksFromTheSeekHead(fake)
        wrapper.init(Output())
        val holder = PositionHolder()
        val input = DefaultExtractorInput(Counting(layout.bytes, 0), 0, layout.bytes.size.toLong())

        assertEquals(Extractor.RESULT_SEEK, wrapper.read(input, holder))
        wrapper.seek(layout.clusterAt + 5_000, 0)

        assertEquals(listOf(layout.clusterAt + 5_000), fake.seeks)
        assertEquals(layout.tracksAt, holder.position)
    }

    private companion object {
        const val FIRST_WINDOW_BYTES = 4 * 1024
        const val PADDING_BYTES = 6_000
        const val SIZE_BYTES = 8
        const val SIZE_MASK = 0x00FFFFFFFFFFFFFFL
        const val MAX_READS = 100_000
        const val TRACK_NUMBER = 0xD7L
        const val TRACK_TYPE = 0x83L
    }
}
