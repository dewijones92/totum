package com.dewijones92.totum.database

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger

/** The two podcast tables in memory, counting how many whole episode rows each question makes it hand over. */
internal class FakePodcastDao : PodcastDao {
    private data class Tables(val feeds: Map<String, FeedEntity>, val episodes: Map<String, EpisodeEntity>)

    private val tables = MutableStateFlow(Tables(emptyMap(), emptyMap()))

    val episodeRowsRead = AtomicInteger()

    private val newestFirst =
        compareBy<EpisodeEntity, Long?>(nullsLast(reverseOrder())) { it.publishedAtEpochMs }.thenBy { it.id }

    private fun Tables.episodesOfType(sourceType: String) =
        episodes.values.filter { feeds[it.feedId]?.sourceType == sourceType }.sortedWith(newestFirst)

    override fun observeFeeds(sourceType: String): Flow<List<FeedEntity>> = tables.map { now ->
        now.feeds.values.filter { it.sourceType == sourceType }.sortedByDescending { it.subscribedAtEpochMs }
    }

    override fun observeEpisodes(sourceType: String): Flow<List<EpisodeEntity>> =
        tables.map { now -> now.episodesOfType(sourceType).also { episodeRowsRead.addAndGet(it.size) } }

    override fun observePublishedSince(sourceType: String, sinceEpochMs: Long): Flow<List<PublishedEpisode>> =
        tables.map { now ->
            now.episodesOfType(sourceType).mapNotNull { row ->
                row.publishedAtEpochMs?.takeIf { it > sinceEpochMs }?.let { PublishedEpisode(row.id, it) }
            }
        }

    override suspend fun episodesOf(feedId: String, sourceType: String): List<EpisodeEntity> =
        tables.value.episodesOfType(sourceType).filter { it.feedId == feedId }
            .also { episodeRowsRead.addAndGet(it.size) }

    override suspend fun countFeeds(id: String): Int = if (id in tables.value.feeds) 1 else 0

    override suspend fun feed(id: String): FeedEntity? = tables.value.feeds[id]

    override suspend fun episodesWithChapterFiles(feedId: String): List<EpisodeEntity> =
        tables.value.episodes.values.filter { it.feedId == feedId && it.chaptersUrl != null }

    override suspend fun upsertFeed(feed: FeedEntity) {
        tables.update { it.copy(feeds = it.feeds + (feed.id to feed)) }
    }

    override suspend fun upsertEpisodes(episodes: List<EpisodeEntity>) {
        tables.update { it.copy(episodes = it.episodes + episodes.associateBy { row -> row.id }) }
    }

    override suspend fun heldByOtherFeeds(feedId: String, ids: List<String>): List<EpisodesOfFeed> =
        ids.mapNotNull { tables.value.episodes[it] }.filter { it.feedId != feedId }
            .groupBy { it.feedId }.map { (feed, held) -> EpisodesOfFeed(feed, held.size) }

    override suspend fun deleteFeed(id: String) {
        tables.update { now -> Tables(now.feeds - id, now.episodes.filterValues { it.feedId != id }) }
    }
}
