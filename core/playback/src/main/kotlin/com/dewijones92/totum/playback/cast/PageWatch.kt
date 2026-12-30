package com.dewijones92.totum.playback.cast

/** Watches the one page that plays, and says when it is gone for good. One that only shows the queue is not watched. */
internal class PageWatch(
    link: ScreenLink,
    now: () -> Long = System::currentTimeMillis,
    private val later: (ms: Long, look: () -> Unit) -> Unit,
    private val onGone: (why: String) -> Unit,
) {
    private val listeners = ScreenListeners(
        link,
        "screen",
        ScreenWords(closed = "its page was closed", silent = "its page stopped answering"),
        now,
        byeGraceMs = RELOADS_WITHIN_MS,
    )
    private var watched: Any? = null
    private var id: String? = null

    /** [looked] is called each second while [id] is watched. */
    fun begin(id: String, looked: () -> Unit) {
        end()
        this.id = id
        listeners.listen(id, onReport = {}, onSeek = {}, onLost = { why ->
            end()
            onGone(why)
        })
        val watching = Any()
        watched = watching
        lookAgain(watching, looked)
    }

    fun end() {
        id?.let(listeners::forget)
        id = null
        watched = null
    }

    private fun lookAgain(watching: Any, looked: () -> Unit): Unit = later(ScreenListeners.SWEEP_MS) {
        if (watched !== watching) return@later
        listeners.sweep()
        if (watched !== watching) return@later
        looked()
        lookAgain(watching, looked)
    }

    companion object {
        /** A page is fetched again over the home server's relay in this time, with its player. */
        const val RELOADS_WITHIN_MS = 6_000L
    }
}
