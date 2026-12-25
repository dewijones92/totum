package com.dewijones92.totum.innertube.playlists

import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.innertube.auth.AccessTokenResult
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.browse.BrowseTarget
import com.dewijones92.totum.innertube.browse.EveryPage
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.InnerTubeResponse
import com.dewijones92.totum.innertube.browse.WholeList
import com.dewijones92.totum.innertube.browse.parsed
import com.dewijones92.totum.innertube.feeds.FeedResult
import com.dewijones92.totum.innertube.feeds.VideoTileParser
// FeedResult.SignedOut is handled below; VideoTileParser never emits it, but the when must be exhaustive.

/**
 * Reads the account's playlists (`FEplaylist_aggregation`) and a playlist's
 * videos (its own "VL" browse id) with a live token from [YouTubeAccount].
 * Playlist videos share the TV tile shape, so [VideoTileParser] parses them.
 */
public class HttpYouTubePlaylists(
    private val account: YouTubeAccount,
    private val innerTube: InnerTubeClient,
) : YouTubePlaylists {

    private val everyPage = EveryPage(account, innerTube, tag = "playlists", maxPages = MAX_PAGES)

    override suspend fun myPlaylists(): PlaylistsResult {
        val read = everyPage.of(
            PLAYLISTS_BROWSE_ID,
            keyOf = Playlist::browseId,
            parse = PlaylistsResponseParser::parsePage,
        )
        return when (read) {
            is WholeList.Read -> PlaylistsResult.Success(read.items, read.complete)
            WholeList.SignedOut -> PlaylistsResult.SignedOut
            is WholeList.Failure -> PlaylistsResult.Failure(read.detail)
        }
    }

    override suspend fun videosIn(browseId: String, after: PageToken?): PlaylistVideosResult {
        val token = when (val result = account.accessToken()) {
            is AccessTokenResult.Available -> result.token
            AccessTokenResult.SignedOut -> return PlaylistVideosResult.SignedOut
            is AccessTokenResult.Failure -> return PlaylistVideosResult.Failure(result.detail)
        }
        val target = after?.let { BrowseTarget.Continuation(it.value) } ?: BrowseTarget.Id(browseId)
        return when (val browsed = innerTube.browse(target, token)) {
            is InnerTubeResponse.Success -> when (val parsed = browsed.parsed { VideoTileParser.parse(it) }) {
                is FeedResult.Success -> PlaylistVideosResult.Success(
                    parsed.page,
                    title = if (after == null) browsed.parsed(PlaylistsResponseParser::titleOfPage) else null,
                )
                FeedResult.SignedOut -> PlaylistVideosResult.SignedOut
                is FeedResult.Failure -> PlaylistVideosResult.Failure(parsed.detail)
            }
            InnerTubeResponse.Unauthorized -> PlaylistVideosResult.SignedOut
            is InnerTubeResponse.Failure -> PlaylistVideosResult.Failure(browsed.detail)
        }
    }

    private companion object {
        const val PLAYLISTS_BROWSE_ID = "FEplaylist_aggregation"
        const val MAX_PAGES = 20
    }
}
