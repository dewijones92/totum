package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.StreamTee
import com.dewijones92.totum.domain.TeeOutcome
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import java.io.File

public class TeeDownloadStrategy(
    private val fallback: DownloadStrategy,
    private val tee: StreamTee,
) : DownloadStrategy {

    override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
        download(item, target, audioOnly, maxHeight = null)

    override fun download(
        item: PlayableItem,
        target: File,
        audioOnly: Boolean,
        maxHeight: Int?,
    ): Flow<DownloadState> = channelFlow {
        val id = item.item.id.value
        val why = when {
            !audioOnly -> "a video download was chosen, which is not the audio the player streams"
            !tee.canTee(id) -> "no sound of it that a download may be made from is playing through the cache"
            else -> null
        }
        if (why != null) {
            Diag.log("tee", "dewidebug $id: downloading it on its own: $why")
            fallback.download(item, target, audioOnly, maxHeight).collect { send(it) }
            return@channelFlow
        }
        Diag.log("tee", "dewidebug $id: downloading it from the bytes its stream already fetched")
        send(DownloadState.Downloading(0, null))
        val mayFetch = currentFetchPermit()
        val outcome = tee.complete(
            id,
            target,
            mayFetch,
        ) { held, total, behindThePlayer ->
            val phase = if (behindThePlayer) DownloadPhase.BehindThePlayer else DownloadPhase.Receiving
            trySend(DownloadState.Downloading(held, total.takeIf { it >= held }, phase, soundOfTheStream(total)))
        }
        when (outcome) {
            is TeeOutcome.Completed -> {
                Diag.log(
                    "tee",
                    "dewidebug $id: made its download from the stream's bytes: file ${outcome.bytes} bytes, " +
                        "${outcome.teeNetworkBytes} fetched by the download itself and " +
                        "${outcome.bytesFromThePlayer} already there from the player; " +
                        "network bytes of both together ${outcome.streamNetworkBytes} " +
                        "(${ratio(outcome.streamNetworkBytes, outcome.bytes)}x the file)",
                )
                send(DownloadState.Downloaded(target.absolutePath, audioOnly = true))
            }
            is TeeOutcome.NotOnThisNetwork -> {
                Diag.log(
                    "tee",
                    "dewidebug $id: its download stops here, with ${outcome.heldBytes} of " +
                        "${outcome.totalBytes} bytes in the playback cache: there is no connection it may use " +
                        "now, so only the player fetches",
                )
                send(DownloadState.Failed(WAITS_FOR_ITS_NETWORK))
            }
            is TeeOutcome.Failed -> {
                val goesOn = mayFetch()
                Diag.warn(
                    "tee",
                    "dewidebug $id: the stream's bytes could not become its download (${outcome.why}); " +
                        if (goesOn) "downloading it on its own" else "it waits for a connection it may use",
                )
                if (goesOn) {
                    fallback.download(item, target, audioOnly, maxHeight).collect { send(it) }
                } else {
                    send(DownloadState.Failed(WAITS_FOR_ITS_NETWORK))
                }
            }
        }
    }

    private fun soundOfTheStream(bytes: Long) =
        WhatCame(DownloadRoute.FROM_THE_STREAM, FetchedFormat(Carries.SOUND, sizeBytes = bytes))

    private fun ratio(network: Long, file: Long): String =
        if (network < 0 || file <= 0) "unknown" else "%.2f".format(network.toDouble() / file)
}
