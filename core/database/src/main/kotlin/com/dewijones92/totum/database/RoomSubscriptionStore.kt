package com.dewijones92.totum.database

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.ChapterJson
import com.dewijones92.totum.data.net.FeedValidators
import com.dewijones92.totum.data.subscription.FeedSync
import com.dewijones92.totum.data.subscription.KnownChapters
import com.dewijones92.totum.data.subscription.PublishedItem
import com.dewijones92.totum.data.subscription.SubscriptionStore
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

/**
 * Room-backed [SubscriptionStore]. One class serves both pillars: [sourceType]
 * selects whether this instance stores/reads podcast feeds or video channels,
 * using the same tables. The only place entities and domain types meet.
 */
public class RoomSubscriptionStore(
    private val dao: PodcastDao,
    private val sourceType: SourceType,
) : SubscriptionStore {

    private val takenLog = LogOnChange("podcast")

    public enum class SourceType(internal val key: String) { PODCAST("podcast"), CHANNEL("channel") }

    override fun observeSubscriptions(): Flow<List<Subscription>> =
        dao.observeFeeds(sourceType.key).map { feeds -> feeds.map { it.toSubscription() } }

    override fun observeItems(): Flow<List<MediaItem>> =
        dao.observeEpisodes(sourceType.key).map { items -> items.map { it.toMediaItem() } }
            .flowOn(Dispatchers.Default).conflate()

    override fun observePublishedSince(since: Instant): Flow<List<PublishedItem>> =
        dao.observePublishedSince(sourceType.key, since.toEpochMilli()).distinctUntilChanged()
            .map { rows -> rows.map { PublishedItem(MediaItemId(it.id), Instant.ofEpochMilli(it.publishedAtEpochMs)) } }
            .flowOn(Dispatchers.Default).conflate()

    override suspend fun itemsOf(id: SourceId): List<MediaItem> = withContext(Dispatchers.Default) {
        dao.episodesOf(id.value, sourceType.key).map { it.toMediaItem() }
    }

    override suspend fun contains(id: SourceId): Boolean = dao.countFeeds(id.value) > 0

    override suspend fun saveSource(subscription: Subscription, items: List<MediaItem>, sync: FeedSync) {
        val taken = dao.upsertFeedWithEpisodes(subscription.toEntity(sync), items.toEntities(sync))
        takenLog.taken(subscription.source.id, taken)
    }

    override suspend fun saveIfSubscribed(
        subscription: Subscription,
        items: List<MediaItem>,
        sync: FeedSync,
    ): Boolean {
        val taken = dao.upsertIfSubscribed(subscription.toEntity(sync), items.toEntities(sync)) ?: return false
        takenLog.taken(subscription.source.id, taken)
        return true
    }

    private fun Subscription.toEntity(sync: FeedSync) = source.toEntity(subscribedAt).copy(
        etag = sync.validators.etag,
        lastModified = sync.validators.lastModified,
        syncGeneration = sync.generation,
    )

    private fun List<MediaItem>.toEntities(sync: FeedSync) =
        map { it.toEntity().copy(chaptersUrl = sync.chapterUrls[it.id]) }

    override suspend fun removeSource(id: SourceId) {
        dao.deleteFeed(id.value)
    }

    override suspend fun feedSync(id: SourceId): FeedSync {
        val feed = dao.feed(id.value) ?: return FeedSync.NONE
        return FeedSync(FeedValidators(feed.etag, feed.lastModified), feed.syncGeneration)
    }

    override suspend fun knownChapters(id: SourceId): Map<MediaItemId, KnownChapters> =
        dao.episodesWithChapterFiles(id.value).associate { row ->
            MediaItemId(row.id) to KnownChapters(checkNotNull(row.chaptersUrl), ChapterJson.decode(row.chapters))
        }

    private fun MediaSource.toEntity(subscribedAt: Instant): FeedEntity = when (this) {
        is MediaSource.PodcastFeed -> FeedEntity(
            id = id.value,
            sourceType = SourceType.PODCAST.key,
            title = title,
            publisher = publisher,
            feedUrl = feedUrl.value,
            websiteUrl = websiteUrl?.value,
            subscribedAtEpochMs = subscribedAt.toEpochMilli(),
            artworkUrl = artworkUrl?.value,
        )
        is MediaSource.VideoChannel -> FeedEntity(
            id = id.value,
            sourceType = SourceType.CHANNEL.key,
            title = title,
            feedUrl = channelUrl.value,
            websiteUrl = null,
            subscribedAtEpochMs = subscribedAt.toEpochMilli(),
            artworkUrl = artworkUrl?.value,
        )
    }

    private fun FeedEntity.toSubscription(): Subscription {
        val source = when (sourceType) {
            SourceType.CHANNEL.key -> MediaSource.VideoChannel(
                id = SourceId(id),
                title = title,
                channelUrl = HttpUrl.of(feedUrl),
                artworkUrl = artworkUrl?.let(HttpUrl::parse),
            )
            else -> MediaSource.PodcastFeed(
                id = SourceId(id),
                title = title,
                feedUrl = HttpUrl.of(feedUrl),
                websiteUrl = websiteUrl?.let(HttpUrl::parse),
                publisher = publisher,
                artworkUrl = artworkUrl?.let(HttpUrl::parse),
            )
        }
        return Subscription(source = source, subscribedAt = Instant.ofEpochMilli(subscribedAtEpochMs))
    }

    private fun EpisodeEntity.toMediaItem() = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId(feedId),
        title = title,
        publishedAt = publishedAtEpochMs?.let(Instant::ofEpochMilli),
        duration = durationSeconds?.seconds,
        author = author,
        publisher = publisher,
        description = description,
        thumbnailUrl = thumbnailUrl?.let(HttpUrl::parse),
        mediaUrl = mediaUrl?.let(::scrubbedRead)?.let(HttpUrl::parse),
        chapters = ChapterJson.decode(chapters),
        availableUntil = availableUntilEpochMs?.let(Instant::ofEpochMilli),
    )

    private fun MediaItem.toEntity() = EpisodeEntity(
        id = id.value,
        feedId = sourceId.value,
        title = title,
        author = author,
        publisher = publisher,
        publishedAtEpochMs = publishedAt?.toEpochMilli(),
        durationSeconds = duration?.inWholeSeconds,
        description = description,
        thumbnailUrl = thumbnailUrl?.value,
        mediaUrl = mediaUrl?.storedValue(),
        chapters = ChapterJson.encode(chapters),
        availableUntilEpochMs = availableUntil?.toEpochMilli(),
    )
}

private fun LogOnChange.taken(by: SourceId, taken: List<EpisodesOfFeed>) {
    if (taken.isEmpty()) return
    val from = taken.groupBy { it.feedId }.toSortedMap()
        .map { (feed, counts) -> "${counts.sumOf { it.episodes }} from $feed" }
    log(
        by.value,
        "dewidebug saving feed ${by.value} took episodes other feeds held under the same id: ${from.joinToString()}",
    )
}
