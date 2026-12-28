package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.innertube.related.RelatedResult
import com.dewijones92.totum.innertube.related.YouTubeRelated
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.common.toMediaItem

internal suspend fun playRelatedAfterQueue(
    playbackQueue: PlaybackQueue,
    youTubeRelated: YouTubeRelated,
    notForMe: NotForMe,
) {
    val playing = playbackQueue.nowPlaying.value ?: return
    if (playing.handle !is PlayHandle.Video) {
        Diag.log(
            "advance",
            "dewidebug no related video after ${playing.item.id.value}: handle=${playing.handle.label}",
        )
        return
    }
    val askedAtPlay = playbackQueue.plays
    val related = youTubeRelated.relatedTo(playing.item.id.value)
    if (playbackQueue.plays != askedAtPlay) {
        Diag.log(
            "advance",
            "dewidebug related-after-queue for ${playing.item.id.value} dropped: " +
                "${playbackQueue.nowPlaying.value?.item?.id?.value} started while the related list was fetched " +
                "(play #$askedAtPlay then #${playbackQueue.plays})",
        )
        return
    }
    if (related !is RelatedResult.Success) {
        Diag.warn("advance", "no related videos to fall back on")
        return
    }
    val next = notForMe.without(related.videos, "related after the queue ran out") { MediaItemId(it.videoId) }
        .firstOrNull { it.videoId != playing.item.id.value }
        ?.toMediaItem(SourceId("ytrelated"))
        ?.toPlayableOrNull()
    if (next == null) {
        Diag.warn("advance", "related list had nothing playable")
        return
    }
    Diag.log("advance", "queue empty — playing related \"${next.item.title}\"")
    playbackQueue.playNow(
        next,
        quiet = true,
        byYou = false,
        reason = PlayReason.RelatedAfterQueue(playing.item.title),
    )
}
