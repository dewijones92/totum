package com.dewijones92.totum.playback.cast

/**
 * Where a page is, from what it reports each second. Between two reports the clock goes on, but not past the page's
 * goodbye and not for more than [COUNTS_ON_MS] of silence: nobody hears what a page that is gone would have played
 * (ADR 336).
 */
internal class PagePlace(
    private val now: () -> Long,
    private val goodbyeAtMs: () -> Long?,
) {
    var latest: ScreenReport? = null
        private set
    private var askedMs = 0L
    private var countsFromMs = 0L
    private var leftAtMs: Long? = null

    /** A page that reloads takes its goodbye back when it says hello, and plays on only once it has loaded again. */
    private val leftAt: Long? get() = leftAtMs ?: goodbyeAtMs()

    val isUnheard: Boolean get() = leftAt != null || latest?.let { now() - it.atMs > COUNTS_ON_MS } == true

    fun askFor(positionMs: Long) {
        askedMs = positionMs.coerceAtLeast(0)
        forget()
    }

    fun forget() {
        latest = null
        leftAtMs = null
        countsFromMs = now()
    }

    fun heard(report: ScreenReport) {
        if (report.atMs < countsFromMs) return
        latest = report
        // One that was on its way when the page said goodbye is not the word of a page that is back.
        if (goodbyeAtMs() == null) leftAtMs = null
    }

    fun saidGoodbye(atMs: Long) {
        leftAtMs = atMs
    }

    fun reachedMs(speed: Float, lengthMs: Long?): Long {
        val last = latest ?: return askedMs
        val until = minOf(now(), last.atMs + COUNTS_ON_MS, leftAt ?: Long.MAX_VALUE)
        val moves = last.playing && !last.buffering
        val ran = if (moves) ((until - last.atMs).coerceAtLeast(0) * speed).toLong() else 0L
        val end = lengthMs?.takeIf { it > 0 }?.coerceAtLeast(last.positionMs) ?: Long.MAX_VALUE
        return (last.positionMs + ran).coerceIn(0L, end)
    }

    /** It is gone for good. It stays where it was at its goodbye, or at its last report when it only fell silent. */
    fun staysWhereItWasHeard(speed: Float, lengthMs: Long?): String {
        val last = latest ?: return "no report since ${askedMs}ms was asked for"
        val kept = if (leftAt == null) last.positionMs else reachedMs(speed, lengthMs)
        latest = last.copy(positionMs = kept.coerceAtLeast(0), playing = false)
        return "last report ${last.positionMs}ms, ${now() - last.atMs}ms ago, playing=${last.playing}"
    }

    companion object {
        const val COUNTS_ON_MS = 5_000L
    }
}
