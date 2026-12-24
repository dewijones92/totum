package com.dewijones92.totum.database

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/**
 * A group page, a pinned show and a shuffled show each want one feed's episodes, and the Podcasts badge wants ids and
 * dates. Each read every feed's whole episodes to get them (ADR 271). The queries themselves are proved against real
 * SQLite in RoomSubscriptionStoreTest.
 */
class OneFeedIsReadByItselfTest {
    private val dao = FakePodcastDao()
    private val store = RoomSubscriptionStore(dao, RoomSubscriptionStore.SourceType.PODCAST)

    private fun episode(feed: Int, n: Int) = MediaItem(
        id = MediaItemId("episode-$feed-$n"),
        sourceId = SourceId("feed-$feed"),
        title = "Episode $n",
        // Out of order on purpose, two alike and one with no date.
        publishedAt = if (n == 0) null else Instant.ofEpochSecond((n * 7L) % 5),
        duration = null,
    )

    private suspend fun follow(feeds: Int) = repeat(feeds) { feed ->
        val source = MediaSource.PodcastFeed(
            SourceId("feed-$feed"),
            "Show $feed",
            HttpUrl.of("https://example.com/$feed.xml"),
        )
        store.saveSource(Subscription(source, Instant.EPOCH), List(EPISODES) { episode(feed, it) })
    }

    @Test
    fun `one feed's episodes are read without anybody else's`() = runTest {
        follow(FEEDS)

        val read = store.itemsOf(SourceId("feed-3"))

        assertEquals(EPISODES, read.size)
        assertEquals(EPISODES, dao.episodeRowsRead.get())
    }

    @Test
    fun `they come in the order the whole list gives them`() = runTest {
        follow(FEEDS)
        val id = SourceId("feed-3")

        assertEquals(store.observeItems().first().filter { it.sourceId == id }, store.itemsOf(id))
    }

    @Test
    fun `a feed that is not followed, or is the other pillar's, has none`() = runTest {
        follow(1)
        val channels = RoomSubscriptionStore(dao, RoomSubscriptionStore.SourceType.CHANNEL)

        assertEquals(emptyList<MediaItem>(), store.itemsOf(SourceId("nobody")))
        assertEquals(emptyList<MediaItem>(), channels.itemsOf(SourceId("feed-0")))
    }

    @Test
    fun `the badge's question reads no whole episode at all`() = runTest {
        follow(FEEDS)

        val recent = store.observePublishedSince(Instant.ofEpochSecond(3)).first()

        assertEquals(store.observeItems().first().count { it.publishedAt == Instant.ofEpochSecond(4) }, recent.size)
        assertEquals("only the comparison above reads them", FEEDS * EPISODES, dao.episodeRowsRead.get())
    }

    private companion object {
        const val FEEDS = 200
        const val EPISODES = 12
    }
}
