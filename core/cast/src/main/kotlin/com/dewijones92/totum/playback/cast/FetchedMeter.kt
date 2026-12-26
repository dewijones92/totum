package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Fetched
import java.io.FilterInputStream
import java.io.InputStream

/**
 * Counts what a device fetches of one item, and [tell]s it every [TELL_MS] while something comes. The speed is of that
 * last stretch only. Once nothing comes any more the amount is told a last time, without a speed.
 */
internal class FetchedMeter(
    private val later: (Long, () -> Unit) -> Unit,
    private val now: () -> Long,
    private val tell: (Fetched) -> Unit,
) {
    private var bytes = 0L
    private var toldBytes = 0L
    private var stretchBeganAt = 0L
    private var willTell = false

    fun counting(reply: HttpReply, request: HttpRequest): HttpReply {
        if (request.method == "HEAD") return reply
        return when (reply) {
            is HttpReply.Bytes -> reply.also { add(it.body.size.toLong()) }
            is HttpReply.Stream ->
                HttpReply.Stream(reply.status, reply.type, reply.length, reply.extra) { Counted(reply.open()) }
        }
    }

    @Synchronized
    private fun add(more: Long) {
        bytes += more
        if (willTell || more == 0L) return
        willTell = true
        stretchBeganAt = now()
        later(TELL_MS, ::tellNow)
    }

    private fun tellNow() = tell(nextStretch())

    @Synchronized
    private fun nextStretch(): Fetched {
        val came = bytes - toldBytes
        val tookMs = (now() - stretchBeganAt).coerceAtLeast(1)
        toldBytes = bytes
        stretchBeganAt = now()
        willTell = came > 0
        if (willTell) later(TELL_MS, ::tellNow)
        return Fetched(bytes, (came * BITS * Http.MILLIS / tookMs).takeIf { came > 0 })
    }

    private inner class Counted(from: InputStream) : FilterInputStream(from) {
        override fun read(): Int = super.read().also { if (it >= 0) add(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) add(it.toLong()) }
    }

    companion object {
        const val TELL_MS: Long = 5_000L
        private const val BITS = 8L
    }
}
