package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class BackupScheduler(
    private val scope: CoroutineScope,
    private val backUp: suspend (String) -> Unit,
    private val now: () -> Long,
    private val settleMs: Long = SETTLE_MS,
    private val maxWaitMs: Long = MAX_WAIT_MS,
    private val placesMaxWaitMs: Long = PLACES_MAX_WAIT_MS,
) {
    fun follow(changes: Flow<String>): Job = scope.launch {
        val signals = Channel<String>(Channel.UNLIMITED)
        launch { changes.collect { signals.send(it) } }
        while (isActive) {
            val reasons = linkedSetOf(signals.receive())
            val since = now()
            gatherUntilSettled(signals, reasons, since)
            val why = reasons.joinToString()
            Diag.log(
                "backup",
                "dewidebug changes settled ($why, ${now() - since}ms after the first); backing up " +
                    "[onlyPlaces=${reasons.none(::isNoPlace)} settle=${settleMs}ms longest=${maxWaitMs}ms " +
                    "longestForPlaces=${placesMaxWaitMs}ms]",
            )
            backUp(why)
        }
    }

    private suspend fun gatherUntilSettled(signals: Channel<String>, reasons: MutableSet<String>, since: Long) {
        var lastAt = since
        var latest = since + if (reasons.any(::isNoPlace)) maxWaitMs else placesMaxWaitMs
        do {
            val wait = minOf(lastAt + settleMs, latest) - now()
            val more = if (wait > 0) withTimeoutOrNull(wait) { signals.receive() } else null
            if (more != null) {
                reasons += more
                lastAt = now()
                if (isNoPlace(more)) latest = minOf(latest, lastAt + maxWaitMs)
            }
        } while (more != null)
    }

    private fun isNoPlace(change: String): Boolean = change != BackupService.PLACES

    companion object {
        const val SETTLE_MS = 30_000L
        const val MAX_WAIT_MS = 300_000L
        const val PLACES_MAX_WAIT_MS = 1_800_000L
    }
}
