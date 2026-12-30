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
    private val told = ConcurrentHashMap<String, Told>()

    private class Told(val why: Why, var failedLastAt: Long)

    /** Told after [threshold] failures, but at the first when the file is gone: asking again does not bring it back. */
    public fun failed(mediaId: String, what: String, cause: Throwable): Boolean {
        val isNews = noted(mediaId, what, cause)
        if (cause.has<SourceGone>()) tvs.fileGone(mediaId)
        return isNews
    }

    @Synchronized
    private fun noted(mediaId: String, what: String, cause: Throwable): Boolean {
        val at = now()
        val recent = seen.getOrPut(mediaId) { mutableListOf() }
        recent.removeAll { at - it > windowMs }
        recent += at
        val enough = if (cause.has<SourceGone>()) 1 else threshold
        Diag.warn(
            "cast",
            "$mediaId: $what failed (${recent.size} of $enough before the user is told): $cause",
            cause,
        )
        told[mediaId]?.failedLastAt = at
        if (recent.size < enough || told.containsKey(mediaId)) return false
        val reason = reasonOf(cause)
        Diag.warn("cast", "$mediaId: ${recent.size} failure(s) in ${windowMs / MS_PER_S}s; telling the user: $reason")
        tvs.failed(mediaId, reason)
        tell(mediaId, what, whyOf(cause))
        return true
    }

    @Synchronized
    public fun unreachable(mediaId: String, what: String, cause: SourceUnreachable): Boolean {
        val before = told[mediaId]
        if (before != null) {
            before.failedLastAt = now()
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
        tell(mediaId, what, Why(Reason.SOURCE_NOT_REACHED, cause.reason))
        return true
    }

    private fun tell(mediaId: String, what: String, why: Why) {
        told[mediaId] = Told(why, failedLastAt = now())
        facts.failed(mediaId, what, why)
    }

    @Synchronized
    public fun worked(mediaId: String) {
        seen.remove(mediaId)
        val over = told.remove(mediaId) ?: return
        Diag.log("cast", "$mediaId: it works now; the failure notice is cleared")
        tvs.failed(mediaId, null)
        facts.overcome(mediaId, over.why)
    }

    /**
     * Some piece came through. That alone does not say that all is well: the sound can fail again and again while the
     * picture comes. So it works again only once nothing has failed for [QUIET_MS].
     */
    @Synchronized
    public fun goesOn(mediaId: String) {
        val failedLastAt = told[mediaId]?.failedLastAt ?: return
        if (now() - failedLastAt >= QUIET_MS) worked(mediaId)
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
        public const val QUIET_MS: Long = 10_000L
        private const val MS_PER_S = 1_000L
        public val trackListAtTheEnd: String
            get() = "this file's track list is at its end, so ${DeviceWord.thisDevice} can't read it"

        /** For a person. What the system said can hold a path, and goes to the log only. */
        public fun reasonOf(cause: Throwable): String = when {
            cause.has<SourceGone>() -> SourceGone.WORDS
            else -> ownWordsFor(cause) ?: "it could not be read"
        }

        public fun whyOf(cause: Throwable): Why = when {
            cause.has<SourceGone>() -> Why(Reason.FILE_IS_GONE)
            else -> ownWordsFor(cause)?.let { Why(Reason.CANNOT_BE_READ, it) } ?: Why(Reason.CANNOT_BE_READ)
        }

        private fun ownWordsFor(cause: Throwable): String? = when {
            cause.has<NoReadableTracks>() -> trackListAtTheEnd
            cause.has<NoSoundInIt>() -> "it has no sound, and its picture cannot be sent"
            else -> (cause as? SourceSaidNo)?.message
        }

        private inline fun <reified T : Throwable> Throwable.has(): Boolean =
            generateSequence(this) { it.cause }.any { it is T }
    }
}
