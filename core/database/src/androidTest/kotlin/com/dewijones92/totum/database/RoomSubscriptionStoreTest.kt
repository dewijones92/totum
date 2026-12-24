package com.dewijones92.totum.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.subscription.FeedSync
import com.dewijones92.totum.data.subscription.PublishedItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class RoomSubscriptionStoreTest {

    private lateinit var database: TotumDatabase
    private lateinit var podcasts: RoomSubscriptionStore
    private lateinit var channels: RoomSubscriptionStore

    private val podcastSource = MediaSource.PodcastFeed(
        id = SourceId("feed-1"),
        title = "A podcast",
        feedUrl = HttpUrl.of("https://example.com/feed.xml"),
    )
    private val podcastSub = Subscription(podcastSource, subscribedAt = Instant.parse("2026-07-12T00:00:00Z"))
    private val episode = FakePodcastRepository.sampleEpisode(podcastSource.id)

    private val channelSource = MediaSource.VideoChannel(
        id = SourceId("chan-1"),
        title = "A channel",
        channelUrl = HttpUrl.of("https://example.com/@chan"),
    )
    private val channelSub = Subscription(channelSource, subscribedAt = Instant.parse("2026-07-12T00:00:00Z"))
    private val video = FakePodcastRepository.sampleEpisode(channelSource.id)

    @Before
    fun createStore() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            TotumDatabase::class.java,
        ).build()
        podcasts = RoomSubscriptionStore(database.podcastDao(), RoomSubscriptionStore.SourceType.PODCAST)
        channels = RoomSubscriptionStore(database.podcastDao(), RoomSubscriptionStore.SourceType.CHANNEL)
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun sourceAndItemsRoundTrip() = runTest {
        podcasts.saveSource(podcastSub, listOf(episode))

        assertTrue(podcasts.contains(podcastSource.id))
        assertEquals(listOf(podcastSub), podcasts.observeSubscriptions().first())
        assertEquals(listOf(episode), podcasts.observeItems().first())
    }

    @Test
    fun anEpisodeKeepsWhenItStopsBeingAvailable() = runTest {
        val expiring = episode.copy(availableUntil = Instant.parse("2026-12-04T21:00:00Z"))
        podcasts.saveSource(podcastSub, listOf(expiring, episode.copy(id = MediaItemId("no-end"))))

        val read = podcasts.observeItems().first().associateBy { it.id }

        assertEquals(Instant.parse("2026-12-04T21:00:00Z"), read.getValue(expiring.id).availableUntil)
        assertEquals(null, read.getValue(MediaItemId("no-end")).availableUntil)
    }

    @Test
    fun oneSourcesItemsComeInTheOrderTheWholeListGivesThem() = runTest {
        val other = podcastSource.copy(id = SourceId("feed-2"), feedUrl = HttpUrl.of("https://example.com/2.xml"))
        fun dated(id: String, source: SourceId, at: Instant?) =
            episode.copy(id = MediaItemId(id), sourceId = source, publishedAt = at)
        val day = Instant.parse("2026-12-01T09:00:00Z")
        podcasts.saveSource(
            podcastSub,
            listOf(
                dated("undated", podcastSource.id, null),
                dated("b-same-day", podcastSource.id, day),
                dated("a-same-day", podcastSource.id, day),
                dated("newest", podcastSource.id, day.plusSeconds(60)),
            ),
        )
        podcasts.saveSource(Subscription(other, day), listOf(dated("theirs", other.id, day.plusSeconds(120))))
        channels.saveSource(channelSub, listOf(video))

        val mine = podcasts.itemsOf(podcastSource.id)

        assertEquals(listOf("newest", "a-same-day", "b-same-day", "undated"), mine.map { it.id.value })
        assertEquals(podcasts.observeItems().first().filter { it.sourceId == podcastSource.id }, mine)
        assertEquals(emptyList<Any>(), podcasts.itemsOf(channelSource.id))
    }

    @Test
    fun onlyWhatWasPublishedAfterTheEdgeIsReadForTheBadge() = runTest {
        val edge = Instant.parse("2026-10-25T12:00:00Z")
        fun dated(id: String, at: Instant?) = episode.copy(id = MediaItemId(id), publishedAt = at)
        podcasts.saveSource(
            podcastSub,
            listOf(
                dated("on-the-edge", edge),
                dated("just-inside", edge.plusMillis(1)),
                dated("just-outside", edge.minusMillis(1)),
                dated("undated", null),
            ),
        )
        channels.saveSource(channelSub, listOf(video.copy(publishedAt = edge.plusSeconds(60))))

        val recent = podcasts.observePublishedSince(edge).first()

        assertEquals(listOf(PublishedItem(MediaItemId("just-inside"), edge.plusMillis(1))), recent)
    }

    /**
     * A feed's own publisher survives storage, so the show's page can name the network.
     *
     * Here rather than on the device I was testing on, because that device's `podcast_feeds`
     * predates the column and Room 2.8.4 did not complain: the app opened, read the feeds and
     * reported a null publisher, with a stored identity hash that plainly disagreed with the
     * generated one. An in-memory database is built from the current schema every time, so this
     * cannot pass for the same reason a stale device would fail.
     */
    @Test
    fun aFeedKeepsItsPublisher() = runTest {
        val withNetwork = podcastSource.copy(title = "Football Daily", publisher = "BBC Radio 5 Live")
        podcasts.saveSource(Subscription(withNetwork, podcastSub.subscribedAt), listOf(episode))

        val read = podcasts.observeSubscriptions().first().single().source as MediaSource.PodcastFeed
        assertEquals("Football Daily", read.title)
        assertEquals("BBC Radio 5 Live", read.publisher)
    }

    /** A channel has no second name, and storage must not invent one. */
    @Test
    fun aChannelHasNoPublisher() = runTest {
        channels.saveSource(channelSub, listOf(video))

        val read = channels.observeSubscriptions().first().single().source
        assertEquals(channelSource, read)
    }

    @Test
    fun removeSourceCascadesToItems() = runTest {
        podcasts.saveSource(podcastSub, listOf(episode))

        podcasts.removeSource(podcastSource.id)

        assertFalse(podcasts.contains(podcastSource.id))
        assertTrue(podcasts.observeItems().first().isEmpty())
    }

    @Test
    fun aRefreshSavesOnlyWhatIsStillSubscribed() = runTest {
        podcasts.saveSource(podcastSub, emptyList())
        assertTrue(podcasts.saveIfSubscribed(podcastSub, listOf(episode), FeedSync.NONE))
        assertEquals(listOf(episode), podcasts.observeItems().first())

        podcasts.removeSource(podcastSource.id)

        assertFalse(podcasts.saveIfSubscribed(podcastSub, listOf(episode), FeedSync.NONE))
        assertFalse(podcasts.contains(podcastSource.id))
        assertTrue(podcasts.observeItems().first().isEmpty())
    }

    @Test
    fun aSaveThatTakesEpisodesFromAnotherFeedSaysHowManyAndWhose() = runTest {
        val dao = database.podcastDao()
        val other = podcastSource.copy(id = SourceId("feed-2"), title = "Another podcast")
        podcasts.saveSource(podcastSub, listOf(episode, episode.copy(id = MediaItemId("own"))))
        val lines = mutableListOf<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "podcast") lines += message }
        try {
            podcasts.saveSource(
                Subscription(other, podcastSub.subscribedAt),
                listOf(episode.copy(sourceId = other.id), episode.copy(MediaItemId("theirs"), other.id)),
            )
        } finally {
            Diag.sink = before
        }

        val line = lines.single { "took episodes" in it }
        assertTrue(line, "saving feed feed-2" in line && "1 from feed-1" in line)
        assertFalse("no title may be logged: $line", episode.title in line)
        assertTrue(dao.heldByOtherFeeds("feed-2", listOf("theirs")).isEmpty())
    }

    @Test
    fun podcastAndChannelStoresAreIsolatedByType() = runTest {
        podcasts.saveSource(podcastSub, listOf(episode))
        channels.saveSource(channelSub, listOf(video))

        // Each typed store sees only its own pillar's sources and items.
        assertEquals(listOf(podcastSub), podcasts.observeSubscriptions().first())
        assertEquals(listOf(channelSub), channels.observeSubscriptions().first())
        assertEquals(listOf(episode), podcasts.observeItems().first())
        assertEquals(listOf(video), channels.observeItems().first())

        val roundTrippedChannel = channels.observeSubscriptions().first().single().source
        assertTrue(roundTrippedChannel is MediaSource.VideoChannel)
    }
}
