package com.dewijones92.totum.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min
import kotlin.math.pow

public class BotBackOff(private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var refusals = 0
    private val pausedUntil = MutableStateFlow<Long?>(null)
    public val until: StateFlow<Long?> = pausedUntil.asStateFlow()
    private val refusing = MutableStateFlow<Long?>(null)

    /** When YouTube last checked for bots. It stays when YouTube serves again. */
    public val refusedAt: StateFlow<Long?> = refusing.asStateFlow()

    public fun allows(what: String): Boolean {
        val until = pausedUntil.value ?: return true
        val left = until - now()
        if (left <= 0) return true
        Vitals.add("polite.botBackOffSkips")
        Diag.log(
            "polite",
            "$what skipped: anonymous YouTube backs off for ${left / MILLIS_PER_SECOND}s more after a bot check"
        )
        return false
    }

    public fun refused(what: String) {
        var previous: Long? = null
        var at = 0L
        val minutes = synchronized(lock) {
            at = now()
            refusing.value = at
            previous = pausedUntil.value
            val current = previous?.takeIf { it > at }
            if (current != null) return@synchronized null
            val m = min(MAX_MINUTES, 2.0.pow(refusals).toLong())
            refusals = min(refusals + 1, MAX_DOUBLINGS)
            pausedUntil.value = at + m * MILLIS_PER_MINUTE
            m
        }
        Vitals.add("polite.botRefusals")
        val ended = previous?.let { Breadcrumbs.formatTime(it) }
        val seen = Breadcrumbs.formatTime(at)
        if (minutes == null) {
            Diag.log(
                "polite",
                "YouTube bot check on $what during a back-off already running; not escalated, its end unchanged; " +
                    "renewed before expiry: same problem (the back-off ends at $ended, after now $seen)",
            )
            return
        }
        val renewal = if (ended == null) {
            "a new problem: no back-off before it"
        } else {
            "renewed after expiry: new problem (the last back-off ended at $ended, at or before now $seen)"
        }
        Diag.warn("polite", "YouTube bot check on $what; anonymous YouTube backs off ${minutes}min; $renewal")
    }

    public fun served(what: String) {
        val wasPaused = synchronized(lock) { (refusals > 0).also { refusals = 0 } }
        if (pausedUntil.value == null && !wasPaused) return
        pausedUntil.value = null
        Diag.log("polite", "anonymous YouTube served $what; bot back-off reset")
    }

    private companion object {
        const val MAX_MINUTES = 60L
        const val MAX_DOUBLINGS = 6
        const val MILLIS_PER_SECOND = 1000L
        const val MILLIS_PER_MINUTE = 60_000L
    }
}
