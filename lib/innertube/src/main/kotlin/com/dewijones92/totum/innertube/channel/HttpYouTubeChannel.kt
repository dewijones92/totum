package com.dewijones92.totum.innertube.channel

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.innertube.browse.BrowseTarget
import com.dewijones92.totum.innertube.browse.Continuations
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.InnerTubeResponse
import com.dewijones92.totum.innertube.browse.parsed
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.feeds.LockupParser
import com.dewijones92.totum.innertube.search.SearchResultsParser
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * [YouTubeChannel] over InnerTube's WEB `browse` (no auth — channel content is public).
 *
 * Each tab is the same browse with a stable `params` token, and a later page is the same
 * browse with a continuation instead. That sameness is expressed as one [tab] call rather
 * than three copies of the request-and-map dance, so paging was added in one place.
 */
public class HttpYouTubeChannel(
    private val innerTube: InnerTubeClient,
) : YouTubeChannel {

    override suspend fun videos(channelId: String, after: PageToken?): ChannelVideos =
        when (val r = tab(channelId, ChannelTabParams.VIDEOS, after, LockupParser::videos)) {
            is TabResult.Ok -> ChannelVideos.Success(r.page)
            is TabResult.Err -> ChannelVideos.Failure(r.detail)
        }

    override suspend fun shorts(channelId: String, after: PageToken?): ChannelVideos =
        when (val r = tab(channelId, ChannelTabParams.SHORTS, after, LockupParser::shorts)) {
            is TabResult.Ok -> ChannelVideos.Success(r.page)
            is TabResult.Err -> ChannelVideos.Failure(r.detail)
        }

    override suspend fun streams(channelId: String, after: PageToken?): ChannelVideos {
        if (after == null && liveTab[channelId] == false) {
            val skipped = skippedStreams.incrementAndGet()
            if (skipped % LOG_EVERY == 0) {
                Diag.log(TAG, "dewidebug streams: $skipped first page(s) not asked for, the channel lists no Live tab")
            }
            return ChannelVideos.Success(Page.empty())
        }
        val first = after == null
        val parse = { body: String -> streamsPage(channelId, body, first) }
        return when (val r = tab(channelId, ChannelTabParams.STREAMS, after, parse)) {
            is TabResult.Ok -> ChannelVideos.Success(r.page)
            is TabResult.Err -> ChannelVideos.Failure(r.detail)
        }
    }

    override suspend fun search(channelId: String, query: String, after: PageToken?): ChannelVideos =
        when (val r = tab(channelId, ChannelTabParams.SEARCH, after, ::searchResults, query = query)) {
            is TabResult.Ok -> ChannelVideos.Success(r.page)
            is TabResult.Err -> ChannelVideos.Failure(r.detail)
        }

    override suspend fun playlists(channelId: String, after: PageToken?): ChannelPlaylists =
        when (val r = tab(channelId, ChannelTabParams.PLAYLISTS, after, LockupParser::playlists)) {
            is TabResult.Ok -> ChannelPlaylists.Success(r.page)
            is TabResult.Err -> ChannelPlaylists.Failure(r.detail)
        }

    /**
     * Browses one tab, first page or later. A continuation already encodes which tab it
     * continues, so the params are only sent for the first page.
     */
    private suspend fun <T> tab(
        channelId: String,
        params: String,
        after: PageToken?,
        parse: (String) -> Page<T>,
        query: String? = null,
    ): TabResult<T> {
        val target = after?.let { BrowseTarget.Continuation(it.value) }
            ?: BrowseTarget.Id(channelId, params, query)
        return when (val response = innerTube.browseWeb(target)) {
            is InnerTubeResponse.Success -> TabResult.Ok(
                response.parsed { body ->
                    if (after == null && query == null) noteTabs(channelId, body)
                    parse(body)
                },
            )
            InnerTubeResponse.Unauthorized -> TabResult.Err("Unauthorized")
            is InnerTubeResponse.Failure -> TabResult.Err(response.detail)
        }
    }

    /**
     * Searching within a channel answers with the classic `videoRenderer` tile — the
     * shape the main search uses, not the `lockupViewModel` the other channel tabs do —
     * so it reuses that parser and maps onto [FeedVideo] to keep one list type for the
     * whole channel page.
     */
    private fun searchResults(body: String): Page<FeedVideo> {
        val videos = SearchResultsParser.videos(body).map { found ->
            FeedVideo(
                videoId = found.videoId,
                title = found.title,
                author = found.author,
                publishedText = found.publishedText,
                durationSeconds = found.durationSeconds,
                thumbnailUrl = found.thumbnailUrl,
                watchUrl = found.watchUrl,
                kind = found.kind,
                viewsText = found.viewsText,
                membersOnly = found.membersOnly,
                channelId = found.channelId,
            )
        }
        if (videos.isEmpty()) return Page.last(videos)
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return Page.last(videos)
        return Page(videos, Continuations.find(root))
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val liveTab = ConcurrentHashMap<String, Boolean>()
    private val learned = AtomicInteger()
    private val skippedStreams = AtomicInteger()

    private fun noteTabs(channelId: String, body: String) {
        if (!ChannelTabs.listsTabs(body)) return
        remember(channelId, ChannelTabs.listsLiveTab(body))
    }

    private fun remember(channelId: String, hasLiveTab: Boolean) {
        val before = liveTab.put(channelId, hasLiveTab)
        if (before == hasLiveTab) return
        if (before != null) {
            Diag.log(TAG, "dewidebug $channelId's Live tab changed: ${before.word()} -> ${hasLiveTab.word()}")
            return
        }
        val known = learned.incrementAndGet()
        if (hasLiveTab) Diag.log(TAG, "dewidebug $channelId lists a Live tab ($known channel(s) known)")
        if (known % LOG_EVERY == 0) {
            Diag.log(
                TAG,
                "dewidebug tab lists read for $known channel(s): ${liveTab.values.count { it }} with a Live tab, " +
                    "${skippedStreams.get()} Live first page(s) skipped so far",
            )
        }
    }

    private fun Boolean.word() = if (this) "listed" else "not listed"

    private fun streamsPage(channelId: String, body: String, first: Boolean): Page<FeedVideo> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return Page.empty()
        if (first && !ChannelTabs.liveTabIsSelected(root)) {
            remember(channelId, false)
            Diag.log(TAG, "dewidebug $channelId has no Live tab: YouTube answered with another tab, so no streams")
            return Page.empty()
        }
        if (first) remember(channelId, true)
        return LockupParser.videos(root)
    }

    private sealed interface TabResult<out T> {
        data class Ok<T>(val page: Page<T>) : TabResult<T>
        data class Err(val detail: String) : TabResult<Nothing>
    }

    private companion object {
        const val TAG = "channel"
        const val LOG_EVERY = 50
    }
}
