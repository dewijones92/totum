package com.dewijones92.totum.notifications

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.content.SourceUpdate
import com.dewijones92.totum.data.content.SubscriptionItemsSource
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.feeds.FeedResult
import com.dewijones92.totum.innertube.feeds.YouTubeFeeds
import com.dewijones92.totum.ui.common.toMediaItem
import java.io.IOException

/**
 * The YouTube pillar's contribution to the refresh. The TV-OAuth token can't
 * reach a real per-channel notification feed, so — like the in-app bell — this
 * reads the aggregate subscriptions feed and reports it as one synthetic
 * "YouTube subscriptions" source. New-video detection is left to
 * [com.dewijones92.totum.data.content.ContentRefresher]. Signed out ⇒ nothing; a feed that could not be
 * read throws, which the refresher counts as a failed source rather than as "nothing new".
 */
public class YouTubeSubscriptionItemsSource(
    private val feeds: YouTubeFeeds,
) : SubscriptionItemsSource {

    override suspend fun currentItems(): List<SourceUpdate> {
        val videos = when (val feed = feeds.subscriptionsFeed()) {
            is FeedResult.Success -> feed.page.items
            FeedResult.SignedOut -> {
                Diag.log("content", "dewidebug the YouTube subscriptions were not checked: signed out")
                return emptyList()
            }
            is FeedResult.Failure -> throw IOException("the YouTube subscriptions could not be read: ${feed.detail}")
        }
        if (videos.isEmpty()) return emptyList()
        return listOf(SourceUpdate(SUBSCRIPTIONS_SOURCE, videos.map { it.toMediaItem(SUBSCRIPTIONS_SOURCE.id) }))
    }

    public companion object {
        /** The single synthetic source the aggregate YouTube subscriptions feed reports under. */
        public val SUBSCRIPTIONS_SOURCE: MediaSource.VideoChannel = MediaSource.VideoChannel(
            id = SourceId("yt:subscriptions"),
            title = "YouTube subscriptions",
            channelUrl = HttpUrl.of("https://www.youtube.com/feed/subscriptions"),
        )
    }
}
