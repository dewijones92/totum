package com.dewijones92.totum.innertube.player

import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.InnerTubeResponse
import com.dewijones92.totum.innertube.browse.parsed

public sealed interface ChannelCreditsResult {
    public data class Success(val credits: List<ChannelCredit>) : ChannelCreditsResult

    public data class Failure(val detail: String) : ChannelCreditsResult
}

public fun interface YouTubeChannelCredits {
    public suspend fun creditsOf(videoId: String): ChannelCreditsResult
}

public class HttpYouTubeChannelCredits(private val innerTube: InnerTubeClient) : YouTubeChannelCredits {

    override suspend fun creditsOf(videoId: String): ChannelCreditsResult =
        when (val result = innerTube.next(videoId)) {
            is InnerTubeResponse.Success ->
                ChannelCreditsResult.Success(result.parsed { WatchNextParser.channelCredits(it) })
            InnerTubeResponse.Unauthorized -> ChannelCreditsResult.Failure("Unauthorized")
            is InnerTubeResponse.Failure -> ChannelCreditsResult.Failure(result.detail)
        }
}
