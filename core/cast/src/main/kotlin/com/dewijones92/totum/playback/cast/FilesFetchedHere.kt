package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** The files that others fetch from here by their address. The phone stays awake for as long as they do. */
internal class FilesFetchedHere(
    private val files: SharedFiles,
    private val host: CastHostPort,
    private val later: (Long, () -> Unit) -> Unit,
    private val now: () -> Long,
    private val baseUrl: () -> String?,
    private val aTvPlays: () -> Boolean,
) {
    private val holding = AtomicBoolean(false)

    fun replyTo(request: HttpRequest): HttpReply? = files.replyTo(request)?.also { holdWhileFetched() }

    fun shareMedia(file: File, token: String): String? =
        share(file, token, Sharing.MEDIA)?.also { holdWhileFetched() }

    fun sharePicture(file: File, token: String): String? = share(file, token, Sharing.PICTURE)

    private fun share(file: File, token: String, what: Sharing): String? {
        val base = baseUrl()
        if (base == null) {
            Diag.warn("cast", "dewidebug ${file.name}: no address a TV can reach (not on Wi-Fi?); not shared as $what")
        }
        return base?.let { files.open(file, it, token, what) }
    }

    private fun holdWhileFetched() {
        if (!holding.compareAndSet(false, true)) return
        host.hold(true)
        Diag.log(
            "cast",
            "dewidebug holding the phone awake while a shared file is fetched; released after " +
                "${QUIET_MS / MINUTE_MS} min with no request",
        )
        later(WATCH_MS) { releaseWhenQuiet() }
    }

    private fun releaseWhenQuiet() {
        val quietMs = now() - files.lastUsedAtMs
        when {
            !holding.get() -> Unit
            quietMs < QUIET_MS -> later(WATCH_MS) { releaseWhenQuiet() }
            aTvPlays() -> {
                holding.set(false)
                Diag.log(
                    "cast",
                    "dewidebug shared files quiet for ${quietMs / MINUTE_MS} min; a TV session still holds the phone",
                )
            }
            else -> {
                holding.set(false)
                host.hold(false)
                Diag.log(
                    "cast",
                    "dewidebug shared files quiet for ${quietMs / MINUTE_MS} min (${files.held()} still shared); " +
                        "the phone may sleep",
                )
            }
        }
    }

    companion object {
        private const val MINUTE_MS = 60_000L
        const val QUIET_MS = 10 * MINUTE_MS
        private const val WATCH_MS = MINUTE_MS
    }
}
