package com.dewijones92.totum.domain

import java.io.File

public const val STREAM_COPY_SUFFIX: String = ".tee"

public sealed interface TeeOutcome {
    /** [teeNetworkBytes] is what the copy itself fetched; what the player had already put in the cache is not in it. */
    public data class Completed(val bytes: Long, val teeNetworkBytes: Long, val streamNetworkBytes: Long) : TeeOutcome {
        public val bytesFromThePlayer: Long get() = (bytes - teeNetworkBytes).coerceAtLeast(0)
    }

    public data class Failed(val why: String) : TeeOutcome

    public data class NotOnThisNetwork(val heldBytes: Long, val totalBytes: Long) : TeeOutcome
}

public fun interface TeeProgress {
    public fun held(bytes: Long, ofBytes: Long, behindThePlayer: Boolean)
}

public interface StreamTee {

    public fun canTee(itemId: String): Boolean

    public suspend fun complete(
        itemId: String,
        target: File,
        mayFetch: () -> Boolean,
        progress: TeeProgress,
    ): TeeOutcome
}
