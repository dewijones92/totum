package com.dewijones92.totum.uploads

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.channel.ChannelFeedParser
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.PreviewResult
import com.dewijones92.totum.data.podcast.subscribedSources
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.shuffle.SourcePages
import com.dewijones92.totum.data.shuffle.SourcePart
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.queue.GroupSpot
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.video.AccountSubscriptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.io.File

class LatestUploads(
    private val fetcher: HttpTextFetcher,
    private val podcasts: PodcastRepository,
    private val pages: SourcePages,
    private val notForMe: NotForMe = NotForMe(),
) {
    suspend fun of(
        source: MediaSource
    ): List<MediaItem>? = listed(source)?.let { notForMe.without(it, "latest of \"${source.title}\"") }

    suspend fun lookAt(source: MediaSource): UploadsLook {
        val channelId = (source as? MediaSource.VideoChannel)?.youTubeChannelId
        return when {
            source !is MediaSource.VideoChannel -> of(source)?.let(UploadsLook::Feed) ?: UploadsLook.NotRead
            channelId == null -> pageOf(source)
            else -> when (val look = feed(source, channelId)) {
                is UploadsLook.Feed -> UploadsLook.Feed(notForMe.without(look.items, "latest of \"${source.title}\""))
                else -> look
            }
        }
    }

    suspend fun pageOf(source: MediaSource): UploadsLook = page(source)
        ?.let { UploadsLook.Page(notForMe.without(it, "uploads page of \"${source.title}\"")) }
        ?: UploadsLook.NotRead

    private suspend fun page(source: MediaSource) = pages.page(source, SourcePart.UPLOADS, after = null)?.items

    private suspend fun listed(source: MediaSource): List<MediaItem>? = when (source) {
        is MediaSource.VideoChannel -> feedOf(source) ?: page(source)
        is MediaSource.PodcastFeed -> when (val preview = podcasts.preview(source.feedUrl)) {
            is PreviewResult.Loaded -> preview.episodes
            is PreviewResult.Failed -> null.also { Diag.warn(TAG, "\"${source.title}\" feed: ${preview.detail}") }
        }
    }

    suspend fun feedOf(source: MediaSource.VideoChannel): List<MediaItem>? =
        source.youTubeChannelId?.let { (feed(source, it) as? UploadsLook.Feed)?.items }

    private suspend fun feed(source: MediaSource.VideoChannel, channelId: String): UploadsLook =
        when (val fetched = fetcher.fetch(ChannelFeedParser.feedUrlFor(channelId))) {
            is FetchResult.Failure -> {
                Diag.warn(TAG, "\"${source.title}\" feed: ${fetched.detail}")
                if (fetched.httpStatus in NO_SUCH_FEED) UploadsLook.FeedGone else UploadsLook.NotRead
            }
            is FetchResult.Success -> ChannelFeedParser.uploads(fetched.body)?.let(UploadsLook::Feed)
                ?: UploadsLook.NotRead.also {
                    Diag.warn(TAG, "\"${source.title}\": the reply was not a channel feed")
                }
        }
}

class QueueForUploads(private val queue: PlaybackQueue) : UploadsQueue {
    override suspend fun ready() {
        if (withTimeoutOrNull(QUEUE_WAIT_MS) { queue.hydrated.first { it } } == null) {
            Diag.warn(TAG, "the saved queue had not loaded after ${QUEUE_WAIT_MS}ms; checking against what is there")
        }
    }

    override fun groupIds(): Set<String> = queue.state.value.entries.mapNotNullTo(mutableSetOf()) { it.group?.id }
    override fun add(
        group: QueueGroup,
        items: List<PlayableItem>,
        spot: GroupSpot
    ): Int = queue.addToGroup(group, items, spot, byYou = false)
}

class FileUploadsStore(private val file: File) : UploadsStore {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(): UploadsState = withContext(Dispatchers.IO) {
        runCatching { if (file.exists()) json.decodeFromString(UploadsState.serializer(), file.readText()) else null }
            .onFailure {
                Diag.warn(TAG, "uploads state unreadable; starting afresh", it)
                file.keepAsideUnreadable(TAG, "uploads state")
            }
            .getOrNull() ?: UploadsState()
    }

    override suspend fun save(state: UploadsState): Unit = withContext(Dispatchers.IO) {
        runCatching { file.writeTextReplacing(json.encodeToString(UploadsState.serializer(), state)) }
            .onFailure { Diag.warn(TAG, "uploads state could not be saved; kept the old one", it) }
        Unit
    }
}

fun newUploadsOf(c: AppContainer, latest: LatestUploads, file: File): NewUploads = NewUploads(
    latest = latest::lookAt,
    page = latest::pageOf,
    queue = QueueForUploads(c.playbackQueue),
    inboxSources = { inboxSourcesOf(c.appPreferences.settings.value, c.podcastRepository, c.accountSubscriptions) },
    store = FileUploadsStore(file),
    adopt = { groupId -> adoptShuffleGroup(c, groupId) },
)

private suspend fun adoptShuffleGroup(c: AppContainer, groupId: String): WatchedGroup? {
    val pin = c.recentActions.recent.value.filterIsInstance<Pin.ShuffleAllOf>()
        .firstOrNull { "shuffle:${it.target}" == groupId } ?: return null
    val queued = c.playbackQueue.state.value.entries.map { it.item.item.id.value }
    val played = c.playHistoryStore.observe().first().map { it.item.id.value }
    val started = c.playbackProgressStore.observeStates().first().keys.map { it.value }
    return WatchedGroup(groupId, pin, (queued + played + started).toSet())
}

internal suspend fun inboxSourcesOf(
    settings: AppPreferences.Settings,
    podcasts: PodcastRepository,
    account: AccountSubscriptions,
): InboxSources {
    if (!settings.inboxAll && settings.inboxSources.isEmpty()) return InboxSources(emptyList(), complete = true)
    val loaded = withTimeoutOrNull(SUBSCRIPTIONS_WAIT_MS) { account.loaded.first { it } } != null
    if (!loaded) {
        Diag.warn(
            TAG,
            "inbox: YouTube subscriptions not loaded after ${SUBSCRIPTIONS_WAIT_MS}ms; podcasts only this time"
        )
    }
    val subscribed = subscribedSources(podcasts, account.channels).first()
    val whole = loaded && account.channelsComplete
    if (loaded && !whole) Diag.log(TAG, "inbox: only part of the YouTube subscriptions could be read this time")
    if (settings.inboxAll) return InboxSources(subscribed, whole)
    val chosen = subscribed.filter { inboxKeyOf(it) in settings.inboxSources || it.id.value in settings.inboxSources }
    val matched = chosen.flatMap { listOf(inboxKeyOf(it), it.id.value) }.toSet()
    val missing = settings.inboxSources - matched
    if (missing.isNotEmpty()) {
        val why = if (whole) "are not among your subscriptions" else "could not be matched: subscriptions not all read"
        Diag.log(TAG, "inbox: ${missing.size} chosen source(s) $why, not checked: $missing")
    }
    return InboxSources(chosen, whole)
}

fun inboxKeyOf(source: MediaSource): String =
    (source as? MediaSource.VideoChannel)?.youTubeChannelId?.let { "yt:$it" } ?: source.id.value

private val NO_SUCH_FEED = setOf(404, 410)
private const val SUBSCRIPTIONS_WAIT_MS = 30_000L
private const val QUEUE_WAIT_MS = 60_000L
private const val TAG = "uploads"
