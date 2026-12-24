package com.dewijones92.totum.data.group

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PublishedAge
import com.dewijones92.totum.domain.atChannelId
import com.dewijones92.totum.domain.youTubeChannelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.LocalDate

/**
 * The video pillar's members, through the same [ChannelRepository] a channel page uses —
 * so a group shows exactly what opening each channel would show, including shorts and
 * live, and there is one fetch path to keep working rather than two.
 */
public class ChannelSourceItems(
    private val pageOf: suspend (MediaSource.VideoChannel) -> ChannelPage,
    private val feedOf: suspend (MediaSource.VideoChannel) -> List<MediaItem>?,
    private val dayOf: suspend (MediaItemId) -> LocalDate? = { null },
    private val clock: () -> Instant = Instant::now,
    private val accountProgressOf: suspend (MediaSource.VideoChannel) -> Unit = {},
) : SourceItems {

    public constructor(
        channels: ChannelRepository,
        feedOf: suspend (MediaSource.VideoChannel) -> List<MediaItem>?,
        dayOf: suspend (MediaItemId) -> LocalDate?,
        accountProgressOf: suspend (MediaSource.VideoChannel) -> Unit,
    ) : this(
        pageOf = { channel -> pageOf(channels, channel) },
        feedOf = feedOf,
        dayOf = dayOf,
        accountProgressOf = accountProgressOf,
    )

    private val lookups = Semaphore(LOOKUPS_AT_ONCE)

    private suspend fun dayOrNull(id: MediaItemId): LocalDate? = try {
        dayOf(id)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
        Diag.warn("group", "publish day of ${id.value} could not be found", failure)
        null
    }

    private suspend fun readAccountProgress(channel: MediaSource.VideoChannel) = try {
        accountProgressOf(channel)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
        Diag.warn(
            "group",
            "\"${channel.title}\" account progress could not be read; rows show local progress only",
            failure,
        )
    }

    override suspend fun itemsFor(source: MediaSource): List<MediaItem> = coroutineScope {
        val channel = source as? MediaSource.VideoChannel ?: return@coroutineScope emptyList()
        val early = if (channel.youTubeChannelId != null) async { readAccountProgress(channel) } else null
        val page = pageOf(channel)
        val progress = early ?: async { readAccountProgress(channel.atChannelId(page.channelId)) }
        val items = itemsOf(channel, page.items)
        progress.await()
        items
    }

    private suspend fun itemsOf(channel: MediaSource.VideoChannel, page: List<MediaItem>): List<MediaItem> {
        val feed = runCatching { feedOf(channel) }
            .onFailure { Diag.warn("group", "\"${channel.title}\" feed could not be read; page dates only", it) }
            .getOrNull()
        val fed = feed.orEmpty().mapTo(mutableSetOf()) { it.id }
        val days = coroutineScope {
            page.filter { it.id !in fed }.take(LOOKUPS_PER_CHANNEL)
                .map { item -> async { item to lookups.withPermit { dayOrNull(item.id) } } }
                .awaitAll()
        }
        val byDay = days.mapNotNull { (item, day) ->
            day?.let {
                item.copy(publishedAt = PublishedAge.ofDay(it))
            }
        }
        val dated = datedChannelItems(feed.orEmpty() + byDay, page, clock())
        Diag.log(
            "group",
            "\"${channel.title}\": page=${page.size} feed=${feed?.size ?: "unread"} " +
                "dayLookups=${days.size} found=${byDay.size} -> ${dated.size} item(s), " +
                "${dated.count { it.publishedAt == null }} undated",
        )
        return dated
    }
}

public class ChannelPage(public val items: List<MediaItem>, public val channelId: String? = null)

private const val LOOKUPS_AT_ONCE = 4
private const val LOOKUPS_PER_CHANNEL = 25

private suspend fun pageOf(channels: ChannelRepository, channel: MediaSource.VideoChannel): ChannelPage =
    when (val result = channels.fetchChannelVideos(channel.channelUrl)) {
        is ChannelVideosResult.Success -> ChannelPage(result.videos, result.channelId)
        is ChannelVideosResult.Failure -> throw GroupMemberUnreadable(result.toString())
    }

/** A member that could not be read. Carries the reason so the group can log whose it was. */
public class GroupMemberUnreadable(detail: String) : Exception(detail)
