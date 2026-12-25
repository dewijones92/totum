package com.dewijones92.totum.domain

public class StreamTeeFiller(
    private val plan: StreamTeePlan,
    private val held: () -> List<ByteRange>,
    private val spot: () -> PlayerSpot?,
    private val fetch: suspend (ByteRange) -> Unit,
    private val wait: suspend () -> Unit,
    private val mayFetch: () -> Boolean = { true },
    private val log: (String) -> Unit = {},
    private val progress: (heldBytes: Long, behindThePlayer: Boolean) -> Unit = { _, _ -> },
) {
    public enum class End { WHOLE, PARTS_KEPT_VANISHING, NETWORK_NOT_ALLOWED }

    public data class Outcome(val end: End, val chunksFetched: Int, val bytesFetched: Long, val waits: Int) {
        public val complete: Boolean get() = end == End.WHOLE
    }

    public suspend fun run(): Outcome {
        var chunks = 0
        var bytes = 0L
        var waits = 0
        var everHeld = emptyList<ByteRange>()
        var fetchedAgain = 0L
        while (true) {
            val now = held()
            everHeld = plan.merged(everHeld + now)
            val holes = plan.holes(now)
            val chunk = plan.nextChunk(now, spot())
            progress(now.sumOf { it.length }, chunk == null && holes.isNotEmpty())
            if (holes.isEmpty()) {
                log(
                    "the stream is whole in the cache: asked for $bytes bytes in $chunks chunk(s), " +
                        "waited $waits time(s) between them",
                )
                return Outcome(End.WHOLE, chunks, bytes, waits)
            }
            if (chunk == null) {
                waits++
                if (waits == 1 || waits % LOG_WAITS_EVERY == 0) {
                    log(
                        "leaving ${holes.sumOf { it.length }} bytes to the player (it is playing near them); " +
                            "wait $waits",
                    )
                }
                wait()
                continue
            }
            if (!mayFetch()) return Outcome(End.NETWORK_NOT_ALLOWED, chunks, bytes, waits)
            fetchedAgain += chunk.lengthWithin(everHeld)
            if (fetchedAgain > plan.length / MOST_FETCHED_AGAIN) {
                log(
                    "giving up: the cache keeps dropping parts of the stream while it is filled, so $fetchedAgain " +
                        "bytes would be fetched twice [length=${plan.length} fetched=$bytes chunks=$chunks]",
                )
                return Outcome(End.PARTS_KEPT_VANISHING, chunks, bytes, waits)
            }
            fetch(chunk)
            everHeld = plan.merged(everHeld + chunk)
            chunks++
            bytes += chunk.length
        }
    }

    private fun ByteRange.lengthWithin(ranges: List<ByteRange>): Long = ranges.sumOf {
        (minOf(it.endExclusive, endExclusive) - maxOf(it.start, start)).coerceAtLeast(0)
    }

    private companion object {
        const val MOST_FETCHED_AGAIN = 10
        const val LOG_WAITS_EVERY = 30
    }
}
