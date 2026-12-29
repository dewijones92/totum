package com.dewijones92.totum.extractors

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import com.dewijones92.totum.common.Diag

@UnstableApi
internal class TracksFromTheSeekHead(inner: Extractor) : DelegatingExtractor(inner) {
    private enum class Phase { START, HEAD, TRACKS, DONE }

    private var phase = Phase.START
    private var clusterAt = 0L
    private var tracksAt = 0L
    private var tracksEnd = 0L
    private var detourStartedNs = 0L
    private var tracksReported = false

    override fun init(output: ExtractorOutput) = inner.init(
        object : ForwardingExtractorOutput(output) {
            override fun endTracks() {
                tracksReported = true
                super.endTracks()
            }
        },
    )

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = try {
        when (phase) {
            Phase.START -> begin(input, seekPosition)
            Phase.HEAD -> head(input, seekPosition)
            Phase.TRACKS -> tracks(input, seekPosition)
            Phase.DONE -> inner.read(input, seekPosition)
        }
    } catch (e: ParserException) {
        if (phase == Phase.DONE) throw e
        giveUp("the extractor refused it: ${e.message}", input, seekPosition)
    }

    override fun seek(position: Long, timeUs: Long) {
        if (phase != Phase.DONE && (phase != Phase.START || position != 0L)) {
            Diag.log("mkv", "dewidebug Tracks detour dropped: a seek to $position arrived in phase=$phase")
            phase = Phase.DONE
        }
        inner.seek(position, timeUs)
    }

    private fun begin(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (input.position != 0L) return skipDetour("the load began at ${input.position}, not 0", input, seekPosition)
        val (verdict, peeked) = decide(input)
        return when (verdict) {
            is MatroskaHead.TracksLate -> {
                clusterAt = verdict.clusterAt
                tracksAt = verdict.tracksAt
                phase = Phase.HEAD
                Diag.log(
                    "mkv",
                    "dewidebug Tracks come after the first Cluster: cluster at ${verdict.clusterAt}, " +
                        "Tracks at ${verdict.tracksAt} of ${input.length}; reading the Tracks first " +
                        "(decided after peeking $peeked bytes)",
                )
                head(input, seekPosition)
            }
            is MatroskaHead.TracksFirst ->
                skipDetour("Tracks at ${verdict.tracksAt} come before the first Cluster", input, seekPosition, peeked)
            is MatroskaHead.Unreadable -> skipDetour(verdict.why, input, seekPosition, peeked)
            MatroskaHead.NeedMore -> skipDetour("the head was never decided", input, seekPosition, peeked)
        }
    }

    private fun decide(input: ExtractorInput): Pair<MatroskaHead, Int> {
        var window = MatroskaHead.FIRST_WINDOW_BYTES
        while (true) {
            val asked = headWindow(input, window)
            val head = peekUpTo(input, asked)
            val complete = head.second < asked || asked >= MatroskaHead.WINDOW_BYTES || asked.toLong() == input.length
            val verdict = MatroskaHead.read(head.first, head.second, complete)
            if (verdict != MatroskaHead.NeedMore) return verdict to head.second
            window = minOf(window * MatroskaHead.WINDOW_GROWTH, MatroskaHead.WINDOW_BYTES)
        }
    }

    private fun head(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val result = inner.read(BoundedInput(input, clusterAt), seekPosition)
        return when {
            result == Extractor.RESULT_SEEK -> result
            input.position >= clusterAt -> {
                phase = Phase.TRACKS
                detourStartedNs = System.nanoTime()
                seekPosition.position = tracksAt
                Extractor.RESULT_SEEK
            }
            result == Extractor.RESULT_END_OF_INPUT -> giveUp(
                "the head ended at ${input.position}, before the first Cluster at $clusterAt",
                input,
                seekPosition,
            )
            else -> result
        }
    }

    private fun tracks(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (tracksEnd == 0L) {
            tracksEnd = tracksElementEnd(input)
                ?: return giveUp("no Tracks element at $tracksAt, where the SeekHead put it", input, seekPosition)
            if (tracksEnd - tracksAt > MAX_TRACKS_BYTES) {
                return giveUp("a Tracks element of ${tracksEnd - tracksAt} bytes", input, seekPosition)
            }
        }
        val result = inner.read(BoundedInput(input, tracksEnd), seekPosition)
        return when {
            tracksReported -> {
                phase = Phase.DONE
                seekPosition.position = clusterAt
                val tookMs = (System.nanoTime() - detourStartedNs) / NANOS_PER_MS
                Diag.log(
                    "mkv",
                    "dewidebug Tracks read from $tracksAt in $tookMs ms; back to the first Cluster at $clusterAt",
                )
                Extractor.RESULT_SEEK
            }
            result == Extractor.RESULT_END_OF_INPUT ->
                giveUp("the Tracks element at $tracksAt ended without the tracks being reported", input, seekPosition)
            else -> result
        }
    }

    private fun tracksElementEnd(input: ExtractorInput): Long? {
        val header = peekUpTo(input, ELEMENT_HEADER_BYTES)
        val cursor = EbmlCursor(header.first, header.second)
        if (cursor.id() != MatroskaHead.ID_TRACKS) return null
        val length = cursor.length()
        return if (length < 0) null else input.position + cursor.pos + length
    }

    private fun headWindow(input: ExtractorInput, window: Int): Int {
        val known = input.length
        return if (known == C.LENGTH_UNSET.toLong()) window else minOf(known, window.toLong()).toInt()
    }

    private fun peekUpTo(input: ExtractorInput, limit: Int): Pair<ByteArray, Int> {
        val buffer = ByteArray(limit)
        var read = 0
        while (read < limit) {
            val got = input.peek(buffer, read, limit - read)
            if (got == C.RESULT_END_OF_INPUT) break
            read += got
        }
        input.resetPeekPosition()
        return buffer to read
    }

    private fun skipDetour(why: String, input: ExtractorInput, seekPosition: PositionHolder, peeked: Int = 0): Int {
        phase = Phase.DONE
        Diag.log("mkv", "dewidebug no Tracks detour: $why (decided after peeking $peeked bytes)")
        return inner.read(input, seekPosition)
    }

    private fun giveUp(why: String, input: ExtractorInput, seekPosition: PositionHolder): Int {
        Diag.log(
            "mkv",
            "dewidebug Tracks detour abandoned: $why (position=${input.position} cluster=$clusterAt " +
                "tracks=$tracksAt tracksReported=$tracksReported); carrying on from the first Cluster",
        )
        phase = Phase.DONE
        inner.seek(clusterAt, 0)
        seekPosition.position = clusterAt
        return Extractor.RESULT_SEEK
    }

    private companion object {
        const val MAX_TRACKS_BYTES = 8L * 1024 * 1024
        const val ELEMENT_HEADER_BYTES = 12
        const val NANOS_PER_MS = 1_000_000L
    }
}
