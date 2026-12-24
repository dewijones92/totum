package com.dewijones92.totum.navigation

import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.subscription.PublishedItem
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class TabNewsTest {
    private val now = Instant.parse("2026-10-31T12:00:00Z")

    private fun episode(id: String, published: String) = PublishedItem(MediaItemId(id), Instant.parse(published))

    private fun stored(id: String, published: Instant?) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed"),
        title = id,
        publishedAt = published,
        duration = null,
    )

    @Test
    fun `counts the episodes that arrived since the tab was last looked at, whenever they were published`() {
        val known = listOf(episode("old", "2026-10-30T08:00:00Z"))
        val seen = TabNews.recentIds(known, now)
        val later = known + listOf(
            episode("published-before-the-look-but-fetched-after", "2026-10-31T08:00:00Z"),
            episode("newer", "2026-10-31T11:00:00Z"),
            episode("from-the-archive", "2024-01-01T00:00:00Z"),
        )

        assertEquals(2, TabNews.newEpisodes(later, seen, now))
    }

    @Test
    fun `a tab never looked at shows no badge, rather than every episode ever`() {
        assertEquals(0, TabNews.newEpisodes(listOf(episode("new", "2026-10-31T10:00:00Z")), null, now))
    }

    /** The database is asked for the window, so what it leaves out must be what the badge never counted (ADR 271). */
    @Test
    fun `only episodes inside the window are read, to the millisecond, and one with no date never is`() = runBlocking {
        val edge = now.minus(Duration.ofDays(60))
        val podcasts = object : PodcastRepository by FakePodcastRepository(
            initialEpisodes = listOf(
                stored("on-the-edge", edge),
                stored("just-inside", edge.plusMillis(1)),
                stored("just-outside", edge.minusMillis(1)),
                stored("undated", null),
                stored("dated-ahead", now.plusSeconds(3_600)),
            ),
        ) {
            override fun observeEpisodes(): Flow<List<MediaItem>> = error("the badge read every whole episode")
        }

        val read = TabNews.recent(podcasts) { now }.first()

        assertEquals(setOf("just-inside", "dated-ahead"), read.map { it.id.value }.toSet())
        assertEquals(2, TabNews.newEpisodes(read, emptySet(), now))
    }

    @Test
    fun `an episode that ages out while the app stays open stops counting`() {
        val aging = listOf(episode("aging", "2026-09-01T12:00:01Z"))

        assertEquals(1, TabNews.newEpisodes(aging, emptySet(), now))
        assertEquals(0, TabNews.newEpisodes(aging, emptySet(), now.plusSeconds(1)))
    }

    @Test
    fun `the tab you are on wears no badge`() {
        val counts = mapOf(TopLevelDestination.Podcasts to 3, TopLevelDestination.Library to 2)

        assertEquals(
            mapOf(TopLevelDestination.Library to 2),
            TabNews.badges(counts, selected = TopLevelDestination.Podcasts),
        )
        assertEquals(
            mapOf(TopLevelDestination.Podcasts to 3, TopLevelDestination.Library to 2),
            TabNews.badges(counts + (TopLevelDestination.Queue to 0), selected = TopLevelDestination.Videos),
        )
    }
}
