package com.dewijones92.totum.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions")
public interface PodcastDao {

    @Query("SELECT * FROM podcast_feeds WHERE sourceType = :sourceType ORDER BY subscribedAtEpochMs DESC")
    public fun observeFeeds(sourceType: String): Flow<List<FeedEntity>>

    @Query(
        "SELECT e.* FROM podcast_episodes e " +
            "JOIN podcast_feeds f ON e.feedId = f.id " +
            "WHERE f.sourceType = :sourceType " +
            "ORDER BY e.publishedAtEpochMs DESC NULLS LAST, e.id",
    )
    public fun observeEpisodes(sourceType: String): Flow<List<EpisodeEntity>>

    @Query(
        "SELECT e.* FROM podcast_episodes e " +
            "JOIN podcast_feeds f ON e.feedId = f.id " +
            "WHERE e.feedId = :feedId AND f.sourceType = :sourceType " +
            "ORDER BY e.publishedAtEpochMs DESC NULLS LAST, e.id",
    )
    public suspend fun episodesOf(feedId: String, sourceType: String): List<EpisodeEntity>

    @Query(
        "SELECT e.id, e.publishedAtEpochMs FROM podcast_episodes e " +
            "JOIN podcast_feeds f ON e.feedId = f.id " +
            "WHERE f.sourceType = :sourceType AND e.publishedAtEpochMs > :sinceEpochMs",
    )
    public fun observePublishedSince(sourceType: String, sinceEpochMs: Long): Flow<List<PublishedEpisode>>

    @Query("SELECT COUNT(*) FROM podcast_feeds WHERE id = :id")
    public suspend fun countFeeds(id: String): Int

    @Query("SELECT * FROM podcast_feeds WHERE id = :id")
    public suspend fun feed(id: String): FeedEntity?

    @Query("SELECT * FROM podcast_episodes WHERE feedId = :feedId AND chaptersUrl IS NOT NULL")
    public suspend fun episodesWithChapterFiles(feedId: String): List<EpisodeEntity>

    @Upsert
    public suspend fun upsertFeed(feed: FeedEntity)

    @Upsert
    public suspend fun upsertEpisodes(episodes: List<EpisodeEntity>)

    @Query(
        "SELECT feedId, COUNT(*) AS episodes FROM podcast_episodes " +
            "WHERE id IN (:ids) AND feedId != :feedId GROUP BY feedId",
    )
    public suspend fun heldByOtherFeeds(feedId: String, ids: List<String>): List<EpisodesOfFeed>

    @Transaction
    public suspend fun upsertFeedWithEpisodes(feed: FeedEntity, episodes: List<EpisodeEntity>): List<EpisodesOfFeed> {
        val taken = episodes.map { it.id }.chunked(IDS_PER_QUERY).flatMap { heldByOtherFeeds(feed.id, it) }
        upsertFeed(feed)
        upsertEpisodes(episodes)
        return taken
    }

    @Transaction
    public suspend fun upsertIfSubscribed(feed: FeedEntity, episodes: List<EpisodeEntity>): List<EpisodesOfFeed>? =
        if (countFeeds(feed.id) == 0) null else upsertFeedWithEpisodes(feed, episodes)

    @Query("DELETE FROM podcast_feeds WHERE id = :id")
    public suspend fun deleteFeed(id: String)
}

public data class PublishedEpisode(val id: String, val publishedAtEpochMs: Long)

public data class EpisodesOfFeed(val feedId: String, val episodes: Int)

private const val IDS_PER_QUERY = 500
