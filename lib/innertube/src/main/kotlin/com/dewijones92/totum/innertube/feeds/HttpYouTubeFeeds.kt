package com.dewijones92.totum.innertube.feeds

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.innertube.auth.AccessTokenResult
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.browse.BrowseTarget
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.InnerTubeResponse
import com.dewijones92.totum.innertube.browse.parsed
import com.dewijones92.totum.innertube.channel.ChannelTabParams

/**
 * Fetches account video feeds by browsing the matching InnerTube id with a live token
 * from [YouTubeAccount], parsing via [VideoTileParser]. One code path per feed; the feed
 * differs only by its [AccountFeed] browse id, and a later page only by carrying a
 * continuation token instead.
 */
public class HttpYouTubeFeeds(
    private val account: YouTubeAccount,
    private val innerTube: InnerTubeClient,
) : YouTubeFeeds {

    override suspend fun recommended(after: PageToken?): FeedResult = fetch(AccountFeed.RECOMMENDED, after)
    override suspend fun subscriptionsFeed(after: PageToken?): FeedResult =
        fetch(AccountFeed.SUBSCRIPTIONS, after, leaveOutShelves = setOf(MOST_RELEVANT))
    override suspend fun watchLater(after: PageToken?): FeedResult = fetch(AccountFeed.WATCH_LATER, after)
    override suspend fun history(after: PageToken?): FeedResult = fetch(AccountFeed.HISTORY, after)
    override suspend fun channel(channelId: String, after: PageToken?): FeedResult =
        browse(after.orFirst(BrowseTarget.Id(channelId)))
    override suspend fun channelShorts(channelId: String, after: PageToken?): FeedResult =
        browse(after.orFirst(BrowseTarget.Id(channelId, ChannelTabParams.SHORTS)))

    private suspend fun fetch(
        feed: AccountFeed,
        after: PageToken?,
        leaveOutShelves: Set<String> = emptySet(),
    ): FeedResult =
        browse(after.orFirst(BrowseTarget.Id(feed.browseId)), leaveOutShelves)

    private fun PageToken?.orFirst(first: BrowseTarget.Id): BrowseTarget =
        this?.let { BrowseTarget.Continuation(it.value) } ?: first

    private suspend fun browse(target: BrowseTarget, leaveOutShelves: Set<String> = emptySet()): FeedResult {
        val token = when (val result = account.accessToken()) {
            is AccessTokenResult.Available -> result.token
            AccessTokenResult.SignedOut -> return FeedResult.SignedOut
            is AccessTokenResult.Failure -> return FeedResult.Failure(result.detail)
        }
        return when (val browsed = innerTube.browse(target, token)) {
            is InnerTubeResponse.Success -> browsed.parsed { VideoTileParser.parse(it, leaveOutShelves) }
            InnerTubeResponse.Unauthorized -> {
                Diag.warn("feeds", "dewidebug YouTube refused the token for a feed, so it reads as signed out")
                FeedResult.SignedOut
            }
            is InnerTubeResponse.Failure -> FeedResult.Failure(browsed.detail)
        }
    }
}

private const val MOST_RELEVANT = "Most relevant"
