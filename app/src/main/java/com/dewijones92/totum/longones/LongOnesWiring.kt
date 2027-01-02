package com.dewijones92.totum.longones

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.data.channel.ChannelCheckSummary
import com.dewijones92.totum.data.channel.CheckAges
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.durations.VideoLengths
import com.dewijones92.totum.durations.freeLength
import com.dewijones92.totum.innertube.feeds.AccountFeed
import com.dewijones92.totum.queue.watchFactsOf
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
        viewsOf = { item -> c.youTubeRelated.watchFactsOf(item.id)?.viewsText },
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
    refresh = { ids, atMost -> c.channelLatestUploads.refresh(ids, atMost = atMost) },
    checkAges = c.channelLatestUploads::checkAges,
)

internal suspend fun freshenChannels(
    ids: List<String>,
    why: String,
    staleCount: suspend (List<String>) -> Int,
    refresh: suspend (List<String>, Int) -> ChannelCheckSummary,
    checkAges: suspend (List<String>) -> CheckAges,
) {
    if (ids.isEmpty()) {
        return Diag.log(TAG, "dewidebug channel freshen ($why): no subscribed channels known yet; nothing checked")
    }
    val before = staleCount(ids)
    val agesBefore = checkAges(ids)
    val summary = withTimeoutOrNull(FRESHEN_BUDGET_MS) { refresh(ids, CHANNELS_PER_RUN) }
    val after = staleCount(ids)
    val agesAfter = checkAges(ids)
    val outcome = when (summary) {
        null -> "stopped at the ${FRESHEN_BUDGET_MS / MS_PER_MINUTE}-minute budget; the rest are checked next run"
        is ChannelCheckSummary.HeldAfterServerErrors ->
            "not run: the channel feeds answered a wall of server errors at ${summary.since}, " +
                "so nothing is asked before ${summary.until}"
        else -> "finished: $summary"
    }
    val cycle = (ids.size + CHANNELS_PER_RUN - 1) / CHANNELS_PER_RUN
    val position = ((ids.size - before) / CHANNELS_PER_RUN + 1).coerceAtMost(cycle)
    Diag.log(
        TAG,
        "dewidebug channel freshen ($why): slice $position of $cycle (at most $CHANNELS_PER_RUN channels a run, " +
            "the stalest first): checked ${before - after} of ${ids.size} channels, stale before=$before " +
            "after=$after, oldest check age before=${agesBefore.said()}, after=${agesAfter.said()}, $outcome",
    )
    FirstUses.note(
        FirstUses.Feature.LONG_ONES_CHANNELS_FRESHENED,
        "why=$why channels=${ids.size} staleBefore=$before",
        "staleAfter=$after, $outcome",
    )
}

private fun CheckAges.said(): String =
    "${oldest?.let { "${it.toHours()}h" } ?: "none yet"} ($neverChecked never checked)"

internal const val CHANNELS_PER_RUN = 400
private const val FRESHEN_BUDGET_MS = 8 * 60_000L
private const val MS_PER_MINUTE = 60_000L

private const val CHANNELS_WAIT_MS = 10_000L
private const val TAG = "longones"
