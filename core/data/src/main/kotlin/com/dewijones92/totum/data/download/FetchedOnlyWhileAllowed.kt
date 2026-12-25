package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.ExtractionResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

internal fun Flow<DownloadEvent>.fetchedOnlyWhileAllowed(
    id: String,
    right: () -> FetchRight,
): Flow<DownloadEvent> = channelFlow {
    var ended = false
    val fetching = launch {
        collect { event ->
            ended = event is DownloadEvent.Completed || event is DownloadEvent.Failed
            send(event)
        }
    }
    val watching = launch {
        val lost = untilLost(right)
        Diag.log("download", "dewidebug $id the fetch is stopped, its bytes are kept: $lost")
        fetching.cancel()
    }
    fetching.join()
    watching.cancel()
    if (!ended && fetching.isCancelled) {
        send(DownloadEvent.Failed(ExtractionResult.Failure.Network(WAITS_FOR_ITS_NETWORK)))
    }
}.buffer(Channel.UNLIMITED)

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
