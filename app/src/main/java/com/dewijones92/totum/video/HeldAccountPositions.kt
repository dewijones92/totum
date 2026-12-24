package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.innertube.feeds.AccountProgress
import com.dewijones92.totum.innertube.history.WatchedPositions
import com.dewijones92.totum.innertube.history.YouTubeWatchHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class HeldAccountPositions(
    private val history: YouTubeWatchHistory,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val staleAfterMs: Long,
) {
    private val guard = Mutex()
    private val _positions = MutableStateFlow<Map<String, AccountProgress>>(emptyMap())
    private var fetchedAtMs = 0L
    private var askAgainAtMs = 0L
    private var signOuts = 0
    private var inFlight: Deferred<Unit>? = null

    val positions: StateFlow<Map<String, AccountProgress>> = _positions.asStateFlow()

    /**
     * The fetch to wait on when what is held is stale, or null when it is fresh. One in flight at a
     * time: a second caller joins the first rather than asking YouTube twice.
     */
    suspend fun refreshing(): Deferred<Unit>? = guard.withLock {
        if (_positions.value.isNotEmpty() && now() - fetchedAtMs <= staleAfterMs) return@withLock null
        if (backingOffMs() > 0) return@withLock null
        inFlight?.takeIf { it.isActive } ?: startReading(signOuts).also { inFlight = it }
    }

    private fun startReading(askedAfterSignOuts: Int): Deferred<Unit> = scope.async {
        val answer = runCatching { history.watchedPositions() }.getOrElse {
            if (it is CancellationException) throw it
            Diag.warn("yt-sync", "could not read YouTube's watched positions", it)
            WatchedPositions.NotRead(it.toString())
        }
        guard.withLock {
            if (askedAfterSignOuts == signOuts) {
                inFlight = null
                land(answer)
            } else {
                Diag.log("yt-sync", "dewidebug watched positions of the account signed out of meanwhile are dropped")
            }
        }
    }

    private fun land(answer: WatchedPositions) {
        val held = _positions.value
        when (answer) {
            is WatchedPositions.Read -> {
                _positions.value = answer.positions
                fetchedAtMs = now()
                askAgainAtMs = 0L
            }
            is WatchedPositions.PartlyRead -> {
                _positions.value = held + answer.positions
                askAgainAfterFailure("only ${answer.positions.size} position(s) read (${answer.reason})", held.size)
            }
            is WatchedPositions.NotRead -> askAgainAfterFailure("not read (${answer.reason})", held.size)
            WatchedPositions.SignedOut -> {
                _positions.value = emptyMap()
                if (held.isNotEmpty()) {
                    Diag.log("yt-sync", "dewidebug signed out: ${held.size} held position(s) dropped")
                }
            }
        }
    }

    private fun askAgainAfterFailure(what: String, held: Int) {
        askAgainAtMs = now() + RETRY_AFTER_FAILURE_MS
        Diag.warn(
            "yt-sync",
            "dewidebug YouTube's watched positions: $what; the $held already held are kept and it is asked " +
                "again in ${RETRY_AFTER_FAILURE_MS}ms at the earliest",
        )
    }

    private fun backingOffMs(): Long = (askAgainAtMs - now()).takeIf { it in 1..RETRY_AFTER_FAILURE_MS } ?: 0L

    suspend fun failedReadNote(): String? = guard.withLock { backingOffMs() }.takeIf { it > 0 }
        ?.let { "the last read of the account failed; what was held is used and it is asked again in ${it}ms" }

    suspend fun signedOut() = guard.withLock {
        signOuts++
        inFlight = null
        Diag.log("yt-sync", "dewidebug signed out: ${_positions.value.size} held account position(s) dropped")
        _positions.value = emptyMap()
        fetchedAtMs = 0L
        askAgainAtMs = 0L
    }

    companion object {
        const val RETRY_AFTER_FAILURE_MS = 30_000L
    }
}
