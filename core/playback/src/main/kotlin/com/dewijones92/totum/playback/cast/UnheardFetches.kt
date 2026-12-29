package com.dewijones92.totum.playback.cast

/**
 * Notices a device that goes on fetching our pieces and says nothing: it may well play, while the phone shows
 * something else. The fetches come by another way than the answers, so this also sees a device that is not asked.
 */
internal class UnheardFetches(private val now: () -> Long) {
    private var heardAtMs = now()
    private var toldAtMs: Long? = null
    private var bytesBefore = 0L

    fun heard(atMs: Long) {
        if (atMs <= heardAtMs) return
        heardAtMs = atMs
        toldAtMs = null
    }

    /** The line for the log now that [bytes] were fetched in all, or null. While it lasts, one a minute. */
    fun fetched(bytes: Long): String? {
        val more = bytes - bytesBefore
        bytesBefore = bytes
        val quietMs = now() - heardAtMs
        val saidLately = toldAtMs?.let { now() - it < AGAIN_AFTER_MS } == true
        if (more <= 0 || quietMs < LONG_MS || saidLately) return null
        toldAtMs = now()
        return "dewidebug nearby: the device fetched $more bytes more and nothing was heard from it for " +
            "${quietMs}ms, so it may play while the phone does not know it"
    }

    private companion object {
        const val LONG_MS = 20_000L
        const val AGAIN_AFTER_MS = 60_000L
    }
}
