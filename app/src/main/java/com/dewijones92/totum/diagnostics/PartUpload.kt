package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** What an upload is part of: how long it may still take, and what to do between its parts. */
internal class Trip(
    val leftMs: () -> Long = { Long.MAX_VALUE },
    val online: () -> Boolean = { true },
    val betweenParts: suspend () -> Unit = {},
    val moved: () -> Unit = {},
)

/** A reply with the two headers that matter to an upload in parts. */
internal class SinkAnswer(val reply: SinkReply, val part: String? = null, val retryAfter: String? = null)

/** An empty slice asks how much is held. */
internal data class Slice(val offset: Int, val length: Int)

internal sealed interface PartAnswer {
    class Have(val bytes: Long, val tooBig: Boolean) : PartAnswer
    class Over(val reply: SinkReply) : PartAnswer
    class Wait(val reply: SinkReply, val ms: Long) : PartAnswer
    class Trouble(val reply: SinkReply) : PartAnswer
    class NoParts(val code: Int) : PartAnswer

    companion object {
        const val FINAL = "final"
        const val WAIT_MS = 12_000L
        private const val MAX_WAIT_S = 60L
        private const val MS_PER_SECOND = 1000L
        private const val TOO_LARGE = 413
        private const val SERVER_ERROR = 500
        private const val REQUEST_TIMEOUT = 408
        private val SLOW_DOWN = setOf(429, 503)
        private val WHO_ARE_YOU = setOf(401, 403)
        private val HAVE = Regex("have=(\\d{1,10})")

        /**
         * A sink from before parts is known ONLY by an answer with no word about them. A 503 or 429 is nginx or the
         * sink asking for a pause, a 401 is a sign-in, and silence is the link: none of them says a word about parts.
         */
        fun of(answer: SinkAnswer): PartAnswer {
            val code = answer.reply.code ?: return Trouble(answer.reply)
            val have = HAVE.matchEntire(answer.part.orEmpty())?.groupValues?.get(1)?.toLongOrNull()
            return when {
                code in SLOW_DOWN -> Wait(answer.reply, waitMs(answer.retryAfter))
                code >= SERVER_ERROR || code == REQUEST_TIMEOUT -> Trouble(answer.reply)
                answer.part == FINAL || code in WHO_ARE_YOU -> Over(answer.reply)
                have != null -> Have(have, tooBig = code == TOO_LARGE)
                else -> NoParts(code)
            }
        }

        private fun waitMs(retryAfter: String?): Long =
            retryAfter?.trim()?.toLongOrNull()?.coerceIn(1, MAX_WAIT_S)?.times(MS_PER_SECOND) ?: WAIT_MS
    }
}

internal sealed interface PartsEnd {
    data class Answered(val reply: SinkReply) : PartsEnd
    data class Stopped(val reply: SinkReply) : PartsEnd
    data class NotTaken(val why: String) : PartsEnd
}

internal data class PartsResult(val end: PartsEnd, val moved: Boolean, val resumedFrom: Long)

/** What every upload from this phone shares: the part size and the pace learnt so far, and the clock. */
internal class PartPace(
    val sizer: PartSizer,
    val pacer: PartPacer,
    val now: () -> Long,
    val pause: suspend (Long) -> Unit,
)

/**
 * Sends one body a slice at a time, one after another, and goes on from whatever the sink says it holds.
 *
 * Knows nothing of HTTP: [post] makes the one request. An upload an earlier try left part-sent begins by asking;
 * after a slice with no reply it asks too, because the slice may have landed.
 */
internal class PartUpload(
    private val what: String,
    private val total: Int,
    private val trip: Trip,
    private val pace: PartPace,
    private val onHave: (Long) -> Unit,
    private val post: suspend (Slice) -> SinkAnswer,
) {
    private val sizer = pace.sizer
    private val startedMs = pace.now()
    private var held: Long? = null
    private var ask = true
    private var resumedFrom = 0L
    private var moved = false
    private var landed = 0
    private var failed = 0
    private var failedInARow = 0
    private var waits = 0
    private var waitsInARow = 0
    private var lost = 0
    private val sizes = mutableListOf<Int>()

    suspend fun run(resuming: Boolean): PartsResult {
        if (!resuming) {
            held = 0
            ask = false
        }
        while (true) {
            trip.betweenParts()
            currentCoroutineContext().ensureActive()
            val turn = pace.pacer.waitMs()
            if (trip.leftMs() - turn < LEAST_CALL_MS) return stop("the pass has no time left", SinkReply.NOT_POSTED)
            if (turn > 0) pace.pause(turn)
            val slice = next()
            pace.pacer.started()
            val began = pace.now()
            val answer = PartAnswer.of(post(slice))
            settle(slice, answer, pace.now() - began)?.let { return it }
        }
    }

    private fun next(): Slice {
        val from = held?.toInt()
        if (ask || from == null) return Slice(0, 0)
        val left = total - from
        val size = if (left <= sizer.size + sizer.size / TAIL_SHARE) left else sizer.size
        if (sizes.lastOrNull() != size) sizes += size
        return Slice(from, size)
    }

    private suspend fun settle(slice: Slice, answer: PartAnswer, tookMs: Long): PartsResult? = when (answer) {
        is PartAnswer.Over -> end(PartsEnd.Answered(answer.reply), "answered HTTP ${answer.reply.code}")
        is PartAnswer.NoParts ->
            "HTTP ${answer.code} with no word about parts".let { end(PartsEnd.NotTaken(it), it) }
        is PartAnswer.Wait -> toldToWait(answer)
        is PartAnswer.Trouble -> trouble(slice, answer.reply)
        is PartAnswer.Have -> has(slice, answer, tookMs)
    }

    private suspend fun has(slice: Slice, answer: PartAnswer.Have, tookMs: Long): PartsResult? {
        if (answer.bytes > total) {
            return "the sink says it holds ${answer.bytes} of $total bytes".let { end(PartsEnd.NotTaken(it), it) }
        }
        val before = held
        held = answer.bytes
        ask = false
        if (before != answer.bytes) onHave(answer.bytes)
        return when {
            before == null -> {
                resumedFrom = answer.bytes
                null
            }
            answer.bytes > before -> {
                moved = true
                landed++
                failedInARow = 0
                waitsInARow = 0
                if (slice.length > 0) sizer.took(slice.length, tookMs)
                trip.moved()
                null
            }
            answer.bytes < before || refusedWhole(slice, answer) -> {
                lost++
                val why = "the sink lost what it held $lost times"
                if (lost > MAX_LOST) end(PartsEnd.NotTaken(why), why) else null
            }
            slice.length == 0 && answer.bytes < total -> null
            else -> {
                if (answer.tooBig) sizer.failed(slice.length)
                missed(SinkReply.NOT_POSTED, "the sink took nothing from a part")
            }
        }
    }

    /** A body that went in one slice and is not held at all failed its hash, the same as one the sink let go of. */
    private fun refusedWhole(slice: Slice, answer: PartAnswer.Have): Boolean =
        slice.length == total && answer.bytes == 0L

    private suspend fun trouble(slice: Slice, reply: SinkReply): PartsResult? {
        if (reply.code == null) {
            if (slice.length > 0) sizer.failed(slice.length)
            ask = true
        }
        return missed(reply, reply.code?.let { "HTTP $it" } ?: "no reply")
    }

    private suspend fun missed(reply: SinkReply, why: String): PartsResult? {
        failed++
        if (!trip.online()) return stop("$why, and the phone has no network", reply)
        val wait = WAITS_MS.getOrNull(failedInARow++) ?: return stop("$why, $failedInARow times in a row", reply)
        if (trip.leftMs() <= wait) return stop("$why, and the pass has no time left", reply)
        pace.pause(wait)
        return null
    }

    private suspend fun toldToWait(answer: PartAnswer.Wait): PartsResult? {
        waits++
        if (++waitsInARow > MAX_WAITS) return stop("told to wait $waitsInARow times in a row", answer.reply)
        if (trip.leftMs() <= answer.ms) return stop("told to wait, and the pass has no time left", answer.reply)
        pace.pause(answer.ms)
        return null
    }

    private fun stop(why: String, reply: SinkReply): PartsResult = end(PartsEnd.Stopped(reply), "stopped: $why")

    private fun end(end: PartsEnd, why: String): PartsResult {
        Diag.log(
            "diagnostics",
            "dewidebug $what in parts: $total bytes, went on from $resumedFrom, the sink last said it holds " +
                "${held ?: "nothing known"}; $landed part(s) landed, $failed failed, $waits told to wait, part sizes " +
                "${sizes.take(SIZES_LOGGED).joinToString { "${it / BYTES_PER_KB} KB" }.ifEmpty { "none" }}" +
                "${if (sizes.size > SIZES_LOGGED) " and ${sizes.size - SIZES_LOGGED} more changes" else ""}, " +
                "${pace.now() - startedMs} ms; $why",
        )
        return PartsResult(end, moved, resumedFrom)
    }

    companion object {
        const val LEAST_CALL_MS = 5_000L
        val WAITS_MS = listOf(3_000L, 8_000L, 15_000L, 30_000L)
        private const val MAX_WAITS = 10
        private const val MAX_LOST = 2
        private const val TAIL_SHARE = 4
        private const val SIZES_LOGGED = 10
        private const val BYTES_PER_KB = 1024
    }
}
