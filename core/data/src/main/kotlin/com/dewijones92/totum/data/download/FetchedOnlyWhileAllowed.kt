package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.ExtractionResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

internal fun Flow<DownloadEvent>.fetchedOnlyWhileAllowed(
    id: String,
    right: () -> FetchRight,
): Flow<DownloadEvent> = channelFlow<Result<DownloadEvent>> {
    var ended = false
    val allBytesIn = AtomicBoolean()
    val fetching = launch {
        runCatching {
            collect { event ->
                ended = event is DownloadEvent.Completed || event is DownloadEvent.Failed
                if (event is DownloadEvent.Progress) allBytesIn.set(event.bytesDownloaded == event.totalBytes)
                send(Result.success(event))
            }
        }.onFailure { error ->
            ensureActive()
            send(Result.failure(error))
        }
    }
    val watching = launch {
        val lost = untilLost { if (allBytesIn.get()) FetchRight.ALLOWED else right() }
        Diag.log("download", "dewidebug $id the fetch is stopped, its bytes are kept: $lost")
        fetching.cancel()
    }
    fetching.join()
    watching.cancel()
    if (!ended && fetching.isCancelled) {
        send(Result.success(DownloadEvent.Failed(ExtractionResult.Failure.Network(WAITS_FOR_ITS_NETWORK))))
    }
}.buffer(Channel.UNLIMITED).map { it.getOrThrow() }

private suspend fun untilLost(right: () -> FetchRight): FetchRight {
    var looksWithNoSignal = 0
    while (true) {
        val now = right()
        looksWithNoSignal = if (now == FetchRight.NO_SIGNAL) looksWithNoSignal + 1 else 0
        if (now == FetchRight.NOT_THIS_NETWORK || looksWithNoSignal > NO_SIGNAL_LOOKS) return now
        delay(LOOK_EVERY_MS)
    }
}

internal const val LOOK_EVERY_MS = 1_000L
internal const val NO_SIGNAL_LOOKS = 10
