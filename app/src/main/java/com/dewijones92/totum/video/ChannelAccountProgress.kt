package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.innertube.feeds.FeedResult
import com.dewijones92.totum.innertube.feeds.SeenProgress
import com.dewijones92.totum.innertube.feeds.YouTubeFeeds

class ChannelAccountProgress(private val feeds: YouTubeFeeds) {

    enum class Part { UPLOADS, SHORTS }

    data class Ask(
        val channel: MediaSource.VideoChannel,
        val part: Part = Part.UPLOADS,
        val after: PageToken? = null,
    )

    suspend fun read(channel: MediaSource.VideoChannel) {
        readPage(Ask(channel))
    }

    suspend fun readPage(ask: Ask): PageToken? {
        val page = if (ask.after == null) "first page" else "next page"
        val what = "\"${ask.channel.title}\" ${ask.part.name.lowercase()}, $page"
        val channelId = ask.channel.youTubeChannelId
        if (channelId == null) {
            Diag.log(TAG, "$what: no channel id in ${ask.channel.channelUrl}, account progress not asked")
            return null
        }
        val result = when (ask.part) {
            Part.UPLOADS -> feeds.channel(channelId, ask.after)
            Part.SHORTS -> feeds.channelShorts(channelId, ask.after)
        }
        return when (result) {
            is FeedResult.Success -> {
                val ids = result.page.items.map { it.videoId }
                val seen = SeenProgress.positions.value
                val withProgress = ids.filter { it in seen }
                Diag.log(
                    TAG,
                    "$what: account tiles=${ids.size} progressKnown=${withProgress.size} more=${result.page.hasMore} " +
                        withProgress.joinToString(" ") { id ->
                            seen.getValue(id).let { "$id=${it.positionMs / MS}s/${it.durationMs / MS}s" }
                        },
                )
                result.page.next
            }
            FeedResult.SignedOut -> {
                Diag.log(TAG, "$what: signed out, account progress not asked")
                null
            }
            is FeedResult.Failure -> {
                Diag.warn(TAG, "$what: account progress failed: ${result.detail}")
                ask.after
            }
        }
    }

    private companion object {
        const val TAG = "account-progress"
        const val MS = 1_000
    }
}
