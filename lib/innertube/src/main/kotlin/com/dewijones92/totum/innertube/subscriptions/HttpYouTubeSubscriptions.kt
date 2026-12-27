package com.dewijones92.totum.innertube.subscriptions

import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.browse.EveryPage
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.WholeList

/**
 * Fetches subscribed channels by browsing the account's `FEchannels` feed
 * with a live token from [YouTubeAccount] (refreshed transparently), then
 * parsing via [SubscriptionsResponseParser].
 *
 * **Every page, not just the first.** `FEchannels` is a TV grid, and a grid arrives one
 * screenful at a time with a continuation token for the rest. Reading only the first
 * response meant the app's idea of "my subscriptions" was whatever fitted on page one, so a
 * channel further down was invisible to it — and the channel page, finding it absent, offered
 * to Subscribe to something already subscribed (Norvale Media, reported 2026-07-30).
 */
public class HttpYouTubeSubscriptions(
    account: YouTubeAccount,
    innerTube: InnerTubeClient,
) : YouTubeSubscriptions {

    private val everyPage = EveryPage(account, innerTube, tag = "subs", maxPages = MAX_PAGES, mayEndEmpty = true)

    override suspend fun list(): SubscriptionsResult {
        val read = everyPage.of(
            SUBSCRIPTIONS_BROWSE_ID,
            keyOf = SubscribedChannel::channelId,
            parse = SubscriptionsResponseParser::parsePage,
        )
        return when (read) {
            is WholeList.Read -> SubscriptionsResult.Success(read.items, read.complete)
            WholeList.SignedOut -> SubscriptionsResult.SignedOut
            is WholeList.Failure -> SubscriptionsResult.Failure(read.detail)
        }
    }

    private companion object {
        const val SUBSCRIPTIONS_BROWSE_ID = "FEchannels"

        /**
         * A backstop against a continuation that points at itself, not a real limit: at roughly a
         * screenful per page this is thousands of channels.
         */
        const val MAX_PAGES = 40
    }
}
