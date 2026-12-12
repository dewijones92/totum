package com.dewijones92.totum.longones

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.data.channel.ChannelCheckSummary
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.durations.VideoLengths
import com.dewijones92.totum.durations.freeLength
import com.dewijones92.totum.innertube.feeds.AccountFeed
import com.dewijones92.totum.ui.videos.FeedChoice
import com.dewijones92.totum.ui.videos.cacheKey
import com.dewijones92.totum.video.LiveTag
import com.dewijones92.totum.video.liveTagOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

fun longOnesOf(
    c: AppContainer,
    filesDir: File,
    unmetered: () -> Boolean,
    playStates: () -> Map<MediaItemId, PlayState>,
    lengths: VideoLengths,
): LongOnes {
    val sources = LongOnesSources(
        pool = { longOnesPoolOf(c) },
        playStates = { playStates() },
        withoutNotForMe = { items -> c.notForMe.without(items, "long ones") },
        liveStream = { item ->
            when (liveTagOf(item.contentKind, c.liveStates.of(item.id.value))) {
                is LiveTag.Live, is LiveTag.StartsSoon, LiveTag.WasLive -> true
                null -> false
            }
        },
        freeLength = { item -> freeLength(c, item) },
    )
    return LongOnes(sources, lengths, KnownStreams(File(filesDir, "known_streams.json")), unmetered)
}

private suspend fun longOnesPoolOf(c: AppContainer): LongOnesPool {
    val channels = withTimeoutOrNull(CHANNELS_WAIT_MS) { c.accountSubscriptions.channels.first { it.isNotEmpty() } }
        .orEmpty()
    val channelIds = channels.mapNotNull { it.youTubeChannelId }.toSet()
    val shows = c.podcastRepository.observeSubscriptions().first().map { it.source.id.value }.toSet()
    val feed = c.feedCache.items(FeedChoice.Account(AccountFeed.SUBSCRIPTIONS).cacheKey())
        .filter { channelIds.isEmpty() || it.sourceUrl?.youTubeChannelId?.let { id -> id in channelIds } != false }
    val uploads = c.channelLatestUploads.latest().first()
        .filter { it.sourceUrl?.youTubeChannelId in channelIds }
    val episodes = c.podcastRepository.observeEpisodes().first().filter { it.sourceId.value in shows }
    val stale = c.channelLatestUploads.staleCount(channelIds.toList())
    Diag.log(
        TAG,
        "dewidebug pool read: subscribedChannels=${channelIds.size} subscribedShows=${shows.size} " +
            "feed=${feed.size} uploads=${uploads.size} episodes=${episodes.size} " +
            "channelsNotCheckedInTheLast6h=$stale",
    )
    return LongOnesPool(feed = feed, uploads = uploads, episodes = episodes, staleChannels = stale)
}

suspend fun freshenChannels(c: AppContainer, why: String) = freshenChannels(
    ids = c.accountSubscriptions.channels.value.mapNotNull { it.youTubeChannelId },
    why = why,
    staleCount = c.channelLatestUploads::staleCount,
    refresh = { ids -> c.channelLatestUploads.refresh(ids) },
)

internal suspend fun freshenChannels(
    ids: List<String>,
    why: String,
    staleCount: suspend (List<String>) -> Int,
    refresh: suspend (List<String>) -> ChannelCheckSummary,
) {
    if (ids.isEmpty()) {
        return Diag.log(TAG, "dewidebug channel freshen ($why): no subscribed channels known yet; nothing checked")
    }
    val before = staleCount(ids)
    val summary = withTimeoutOrNull(FRESHEN_BUDGET_MS) { refresh(ids) }
    val after = staleCount(ids)
    val outcome = summary?.let { "finished: $it" }
        ?: "stopped at the ${FRESHEN_BUDGET_MS / MS_PER_MINUTE}-minute budget; the rest are checked next run"
    Diag.log(
        TAG,
        "dewidebug channel freshen ($why): ${ids.size} channels, stale before=$before after=$after, $outcome",
    )
    FirstUses.note(
        FirstUses.Feature.LONG_ONES_CHANNELS_FRESHENED,
        "why=$why channels=${ids.size} staleBefore=$before",
        "staleAfter=$after, $outcome",
    )
}

private const val FRESHEN_BUDGET_MS = 8 * 60_000L
private const val MS_PER_MINUTE = 60_000L

private const val CHANNELS_WAIT_MS = 10_000L
private const val TAG = "longones"
