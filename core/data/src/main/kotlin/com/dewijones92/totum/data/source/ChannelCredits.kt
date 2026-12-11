package com.dewijones92.totum.data.source

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.youTubeChannelUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.mayCreditSeveralChannels
import com.dewijones92.totum.innertube.player.ChannelCreditsResult
import com.dewijones92.totum.innertube.player.YouTubeChannelCredits
import java.util.concurrent.ConcurrentHashMap

public class ChannelCredits(private val lookup: YouTubeChannelCredits) {

    private val known = ConcurrentHashMap<String, List<MediaSource.VideoChannel>>()

    public fun mayCreditSeveral(item: MediaItem): Boolean = item.mayCreditSeveralChannels()

    public suspend fun channelsOf(item: MediaItem): List<MediaSource.VideoChannel> {
        val videoId = item.mediaUrl?.youTubeVideoId() ?: run {
            Diag.log("nav", "channels of \"${item.title}\": no watch address to ask YouTube about")
            return emptyList()
        }
        known[videoId]?.let { return it }
        return when (val answer = lookup.creditsOf(videoId)) {
            is ChannelCreditsResult.Failure -> {
                Diag.warn(
                    "nav",
                    "channels of $videoId \"${item.author}\": the watch page could not be read (${answer.detail})",
                )
                emptyList()
            }
            is ChannelCreditsResult.Success -> {
                val channels = answer.credits.mapNotNull { credit ->
                    youTubeChannelUrl(credit.channelId)?.let { url ->
                        MediaSource.VideoChannel(id = SourceId(url.value), title = credit.name, channelUrl = url)
                    }
                }
                Diag.log(
                    "nav",
                    "channels of $videoId byline \"${item.author}\": the watch page credits " +
                        "${channels.size} (${channels.joinToString { "${it.title} ${it.channelUrl.value}" }})",
                )
                if (channels.isNotEmpty()) known[videoId] = channels
                channels
            }
        }
    }
}
