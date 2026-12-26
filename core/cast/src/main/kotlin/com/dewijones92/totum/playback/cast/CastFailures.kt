package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Why
import java.util.concurrent.ConcurrentHashMap

public class NoReadableTracks(public val label: String, public val summary: String) :
    IllegalStateException("no readable tracks in $label ($summary)")

public class CastFailures(
    private val tvs: CastTvPort,
    private val now: () -> Long = System::currentTimeMillis,
    private val threshold: Int = THRESHOLD,
    private val windowMs: Long = WINDOW_MS,
) {
    private val facts = SendingFacts(tvs)
    private val seen = ConcurrentHashMap<String, MutableList<Long>>()
    private val told = ConcurrentHashMap.newKeySet<String>()

    @Synchronized
    public fun failed(mediaId: String, what: String, cause: Throwable): Boolean {
        val at = now()
        val recent = seen.getOrPut(mediaId) { mutableListOf() }
        recent.removeAll { at - it > windowMs }
        recent += at
        val reason = reasonOf(cause)
        Diag.warn(
            "cast",
            "$mediaId: $what failed (${recent.size} of $threshold before the user is told): $reason",
            cause,
        )
        if (recent.size < threshold || !told.add(mediaId)) return false
        Diag.warn("cast", "$mediaId: ${recent.size} failures in ${windowMs / MS_PER_S}s; telling the user: $reason")
        tvs.failed(mediaId, reason)
        facts.failed(mediaId, what, Why(Reason.CANNOT_BE_READ, reason))
        return true
    }

    @Synchronized
    public fun unreachable(mediaId: String, what: String, cause: SourceUnreachable): Boolean {
        if (!told.add(mediaId)) {
            Diag.log("cast", "$mediaId: $what: source still unreachable; the user was already told (${cause.reason})")
            return false
        }
        Diag.warn(
            "cast",
            "$mediaId: $what: ${cause.reason}; telling the user at once (a source that cannot be reached is not " +
                "a flaky read, so there is no wait for $threshold failures)",
            cause,
        )
        tvs.sourceUnreachable(mediaId, cause.reason)
        facts.failed(mediaId, what, Why(Reason.SOURCE_NOT_REACHED, cause.reason))
        return true
    }

    @Synchronized
    public fun worked(mediaId: String) {
        seen.remove(mediaId)
        if (told.remove(mediaId)) {
            Diag.log("cast", "$mediaId: it works now; the failure notice is cleared")
            tvs.failed(mediaId, null)
        }
    }

    @Synchronized
    public fun forget(mediaId: String) {
        seen.remove(mediaId)
        told.remove(mediaId)
    }

    @Synchronized
    public fun clear() {
        seen.clear()
        told.clear()
    }

    public companion object {
        public const val THRESHOLD: Int = 3
        public const val WINDOW_MS: Long = 60_000L
        private const val MS_PER_S = 1_000L
        public val trackListAtTheEnd: String
            get() = "this file's track list is at its end, so ${DeviceWord.thisDevice} can't read it"

        public fun reasonOf(cause: Throwable): String = when {
            generateSequence(cause) { it.cause }.any { it is NoReadableTracks } -> trackListAtTheEnd
            else -> cause.message?.takeIf { it.isNotBlank() } ?: cause::class.java.simpleName
        }
    }
}
