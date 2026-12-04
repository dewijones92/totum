package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import java.util.concurrent.atomic.AtomicInteger

public class SharedConnectivity(
    private val source: Connectivity,
    scope: CoroutineScope,
    stopAfterMs: Long = STOP_AFTER_MS,
) : Connectivity {

    private val opened = AtomicInteger()

    private val shared: SharedFlow<Signal> = source.changes()
        .onStart {
            Diag.log(
                "network",
                "dewidebug the one shared connectivity watch opened " +
                    "(open #${opened.incrementAndGet()} since launch); " +
                    "every waiting download and screen reads it, so it costs one system callback",
            )
        }
        .onEach { Diag.log("network", "dewidebug connectivity changed: online=${it.online} metered=${it.metered}") }
        .onCompletion { Diag.log("network", "dewidebug the shared connectivity watch closed: nobody is waiting") }
        .shareIn(
            scope,
            SharingStarted.WhileSubscribed(stopTimeoutMillis = stopAfterMs, replayExpirationMillis = 0),
            replay = 1,
        )

    override fun now(): Signal = source.now()

    override fun changes(): Flow<Signal> = shared

    public companion object {
        public const val STOP_AFTER_MS: Long = 5_000L

        public fun of(source: Connectivity, scope: CoroutineScope): Connectivity = when {
            source === Connectivity.ALWAYS_ONLINE -> source
            source is SharedConnectivity -> source
            else -> SharedConnectivity(source, scope)
        }
    }
}
