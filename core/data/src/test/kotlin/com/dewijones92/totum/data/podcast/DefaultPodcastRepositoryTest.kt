package com.dewijones92.totum.data.podcast

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.audiobook.ArchiveBooks
import com.dewijones92.totum.data.bbc.BbcProgrammes
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.subscription.FeedSync
import com.dewijones92.totum.data.subscription.KnownChapters
import com.dewijones92.totum.data.subscription.PublishedItem
import com.dewijones92.totum.data.subscription.SubscriptionStore
import com.dewijones92.totum.data.subscription.fake.publishedSince
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.domain.opensExternally
import com.dewijones92.totum.domain.toPlayableOrNull
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Executors

class DefaultPodcastRepositoryTest {

    private val feedUrl = HttpUrl.of("https://podcast.example.com/feed.xml")
    private val store = InMemoryPodcastStore()
    private val now = Instant.parse("2026-07-12T10:00:00Z")

    private fun repository(fetchResult: FetchResult) = DefaultPodcastRepository(
        fetcher = { fetchResult },
        store = store,
        clock = Clock.fixed(now, ZoneOffset.UTC),
    )

    @Test
    fun `an Internet Archive book previews as its chapters in order, each a book chapter`() = runTest {
        val item = checkNotNull(javaClass.getResource("/archive/war_of_the_worlds_librivox.json")).readText()
        val bookUrl = ArchiveBooks.feedUrl("war_of_the_worlds_librivox")

        val preview = repository(FetchResult.Success(item)).preview(bookUrl) as PreviewResult.Loaded

        assertEquals("The War of the Worlds", preview.source.title)
        assertEquals(3, preview.episodes.size)
        assertTrue(preview.episodes.first().title.endsWith("Chapter 01"))
        assertEquals(setOf(MediaContentKind.AUDIOBOOK), preview.episodes.map { it.contentKind }.toSet())
    }

    @Test
    fun `a BBC programme subscribes like any feed, its episodes opening in iPlayer with their end dates`() = runTest {
        val body = checkNotNull(javaClass.getResource("/bbc/hignfy-episodes.json")).readText()
        val programme = BbcProgrammes.feedUrl("b006mkw3")

        val subscribed = repository(FetchResult.Success(body)).subscribe(programme) as SubscribeResult.Subscribed

        assertEquals("Have I Got News for You", subscribed.source.title)
        assertEquals("BBC One", subscribed.source.publisher)
        val items = checkNotNull(store.saved).second
        assertEquals(4, items.size)
        assertEquals("bbc:m0033v6x", items.first().id.value)
        assertEquals("https://www.bbc.co.uk/iplayer/episode/m0033v6x", items.first().mediaUrl?.value)
        assertEquals(Instant.parse("2027-12-22T00:45:00Z"), items.first().availableUntil)
        assertEquals("Have I Got News for You", items.first().author)
        assertEquals(setOf(MediaContentKind.STANDARD), items.map { it.contentKind }.toSet())
        assertTrue(items.all { it.opensExternally })
        assertTrue(items.all { it.toPlayableOrNull()?.handle is PlayHandle.External })
    }

    @Test
    fun `a refresh of a BBC programme that now has nothing leaves the stored episodes alone`() = runTest {
        val body = checkNotNull(javaClass.getResource("/bbc/hignfy-episodes.json")).readText()
        val programme = BbcProgrammes.feedUrl("b006mkw3")
        repository(FetchResult.Success(body)).subscribe(programme)
        val empty = EMPTY_PROGRAMME

        val report = repository(FetchResult.Success(empty)).refresh()

        assertEquals(1, report.failures.size)
        assertTrue(report.failures.single() is FeedRefreshFailure.Unparseable)
        assertEquals(4, checkNotNull(store.saved).second.size)
    }

    @Test
    fun `an ordinary feed's episodes stay ordinary`() = runTest {
        val xml = checkNotNull(javaClass.getResource("/sample-feed.xml")).readText()

        val preview = repository(FetchResult.Success(xml)).preview(feedUrl) as PreviewResult.Loaded

        assertEquals(setOf(MediaContentKind.STANDARD), preview.episodes.map { it.contentKind }.toSet())
    }

    @Test
    fun `subscribe stores feed and episodes`() = runTest {
        val xml = checkNotNull(javaClass.getResource("/sample-feed.xml")).readText()
        val result = repository(FetchResult.Success(xml)).subscribe(feedUrl)

        val subscribed = result as SubscribeResult.Subscribed
        assertEquals("The Test Podcast", subscribed.source.title)
        assertEquals(feedUrl, subscribed.source.feedUrl)

        val stored = checkNotNull(store.saved)
        assertEquals(now, stored.first.subscribedAt)
        assertEquals(3, stored.second.size)
        assertEquals("ep-2-guid", stored.second[0].id.value)
        // No guid -> enclosure URL becomes the stable id.
        assertEquals("https://cdn.example.com/ep1.mp3", stored.second[1].id.value)
        assertEquals("${feedUrl.value}#Broken metadata episode", stored.second[2].id.value)
        assertEquals("https://cdn.example.com/ep2.mp3", stored.second[0].mediaUrl?.value)
        // The SHOW owns the maker line on every episode, whether or not the episode names an
        // author of its own; the episode's author becomes the publisher beside it. This read
        // `author ?: feedTitle`, so episode 0 said "A Guest Author" and the show's name appeared
        // nowhere at all.
        assertEquals("The Test Podcast", stored.second[0].author)
        assertEquals("A Guest Author", stored.second[0].publisher)
        assertEquals("The Test Podcast", stored.second[1].author)
        assertNull(stored.second[1].publisher)
    }

    /**
     * A REFRESH teaches an existing subscription what its feed now says — the publisher especially.
     *
     * This was the bug the emulator found and the code did not show: `toMediaSource` was reached
     * only by `subscribe`, and refresh re-saved the source it had read from storage, so every
     * episode row carried "BBC Radio 5 Live" while `podcast_feeds.publisher` stayed NULL for ever
     * and the show's own page had nothing to name. Read off the stored source, which is the thing
     * the screen reads.
     */
    @Test
    fun `a refresh gives an existing subscription its publisher`() = runTest {
        val xml = feed(channelExtras = "<itunes:author>Gatehanger</itunes:author>", episodeExtras = "")
        // Subscribed BEFORE the publisher was a thing, exactly like a row upgraded to v22.
        store.saveSource(
            Subscription(
                source = MediaSource.PodcastFeed(
                    id = SourceId(feedUrl.value),
                    title = "The Rest Is Potatoes",
                    feedUrl = feedUrl,
                    websiteUrl = null,
                ),
                subscribedAt = now,
            ),
            emptyList(),
        )

        repository(FetchResult.Success(xml)).refresh()

        val source = checkNotNull(store.saved).first.source as MediaSource.PodcastFeed
        assertEquals("Gatehanger", source.publisher)
        assertEquals("the original subscribe date must survive a refresh", now, store.saved!!.first.subscribedAt)
    }

    @Test
    fun `the channel's author is the publisher every episode shares`() = runTest {
        val xml = feed(
            channelExtras = "<itunes:author>Gatehanger</itunes:author>",
            episodeExtras = "",
        )

        repository(FetchResult.Success(xml)).subscribe(feedUrl)

        // Most feeds name the network once, on the channel, and never per episode — so without
        // this fallback the publisher would be absent from exactly the feeds that state it.
        val episode = checkNotNull(store.saved).second.single()
        assertEquals("The Rest Is Potatoes", episode.author)
        assertEquals("Gatehanger", episode.publisher)
    }

    @Test
    fun `an episode's own author beats the channel's`() = runTest {
        val xml = feed(
            channelExtras = "<itunes:author>Gatehanger</itunes:author>",
            episodeExtras = "<itunes:author>A Guest Author</itunes:author>",
        )

        repository(FetchResult.Success(xml)).subscribe(feedUrl)

        val episode = checkNotNull(store.saved).second.single()
        assertEquals("The Rest Is Potatoes", episode.author)
        assertEquals("A Guest Author", episode.publisher)
    }

    /**
     * The diagnostics line has to say which of the two "no publisher" cases happened, because that
     * is the whole reason it exists — and its first version got exactly this case backwards. A feed
     * naming the show again on EVERY episode was reported as "the feed named no publisher", since
     * the reason was reconstructed from the channel-level author instead of recorded per episode.
     */
    @Test
    fun `the log says a publisher was dropped as a repeat, not that none was given`() = runTest {
        Breadcrumbs.clear()
        val xml = feed(channelExtras = "", episodeExtras = "<itunes:author>The Rest Is Potatoes</itunes:author>")

        repository(FetchResult.Success(xml)).subscribe(feedUrl)

        val line = Breadcrumbs.snapshot().map { it.message }.single { it.startsWith("names ") }
        assertTrue("should count the repeat: $line", line.contains("droppedAsRepeatOfTheShow=1"))
        assertTrue("and show nothing: $line", line.contains("shown=0"))
        assertTrue("and not claim nobody was named: $line", line.contains("named-nobody=0"))
    }

    /** The other case, so the two are actually distinguishable in a report rather than just worded. */
    @Test
    fun `the log says nobody was named when the feed named nobody`() = runTest {
        Breadcrumbs.clear()
        val xml = feed(channelExtras = "", episodeExtras = "")

        repository(FetchResult.Success(xml)).subscribe(feedUrl)

        val line = Breadcrumbs.snapshot().map { it.message }.single { it.startsWith("names ") }
        assertTrue("should count the silence: $line", line.contains("named-nobody=1"))
        assertTrue("and no repeat: $line", line.contains("droppedAsRepeatOfTheShow=0"))
    }

    @Test
    fun `a publisher that merely repeats the show is dropped`() = runTest {
        // What most feeds actually do: `itunes:author` set to the show's own title. Two identical
        // lines under a title say less than one, so there is no publisher to show here.
        val xml = feed(
            channelExtras = "<itunes:author>the rest is POTATOES</itunes:author>",
            episodeExtras = "",
        )

        repository(FetchResult.Success(xml)).subscribe(feedUrl)

        assertNull(checkNotNull(store.saved).second.single().publisher)
    }

    private fun feed(channelExtras: String, episodeExtras: String) = """
        <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
          <channel>
            <title>The Rest Is Potatoes</title>
            $channelExtras
            <item>
              <title>Ep 214</title><guid>ep214</guid>
              $episodeExtras
              <enclosure url="https://cdn.example.com/ep214.mp3"/>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    @Test
    fun `an episode with no picture of its own wears the show's artwork`() = runTest {
        val xml = feed(
            channelExtras = """<itunes:image href="https://img.example.com/show.jpg"/>""",
            episodeExtras = "",
        )

        repository(FetchResult.Success(xml)).subscribe(feedUrl)

        val (subscription, items) = checkNotNull(store.saved)
        assertEquals("https://img.example.com/show.jpg", subscription.source.artworkUrl?.value)
        assertEquals("https://img.example.com/show.jpg", items.single().thumbnailUrl?.value)
    }

    @Test
    fun `an episode's own picture beats the show's`() = runTest {
        val xml = feed(
            channelExtras = """<itunes:image href="https://img.example.com/show.jpg"/>""",
            episodeExtras = """<itunes:image href="https://img.example.com/ep214.jpg"/>""",
        )

        repository(FetchResult.Success(xml)).subscribe(feedUrl)

        assertEquals("https://img.example.com/ep214.jpg", checkNotNull(store.saved).second.single().thumbnailUrl?.value)
    }

    @Test
    fun `a refresh gives an existing subscription its artwork`() = runTest {
        store.saveSource(
            Subscription(MediaSource.PodcastFeed(SourceId(feedUrl.value), "The Rest Is Potatoes", feedUrl), now),
            emptyList(),
        )
        val xml = feed(
            channelExtras = """<itunes:image href="https://img.example.com/show.jpg"/>""",
            episodeExtras = "",
        )

        repository(FetchResult.Success(xml)).refresh()

        assertEquals("https://img.example.com/show.jpg", checkNotNull(store.saved).first.source.artworkUrl?.value)
    }

    @Test
    fun `a preview reads the feed without subscribing to it`() = runTest {
        val xml = feed(
            channelExtras = """<itunes:image href="https://img.example.com/show.jpg"/>""",
            episodeExtras = "",
        )

        val preview = repository(FetchResult.Success(xml)).preview(feedUrl) as PreviewResult.Loaded

        assertEquals("The Rest Is Potatoes", preview.source.title)
        assertEquals("https://img.example.com/show.jpg", preview.source.artworkUrl?.value)
        assertEquals(listOf("Ep 214"), preview.episodes.map { it.title })
        assertNull("a preview must store nothing", store.saved)
    }

    @Test
    fun `a preview fetches the feed once and no remote chapter files`() = runTest {
        val fetched = mutableListOf<HttpUrl>()
        val xml = """
            <rss version="2.0"><channel><title>Chaptered</title>
              <item><title>Ep</title><guid>ep1</guid>
                <enclosure url="https://cdn.example.com/ep.mp3"/>
                <podcast:chapters url="https://chapters.example.com/ep.json" type="application/json+chapters"/>
              </item>
            </channel></rss>
        """.trimIndent()
        val repository = DefaultPodcastRepository(
            fetcher = { url ->
                fetched += url
                FetchResult.Success(xml)
            },
            store = store,
        )

        repository.preview(feedUrl)

        assertEquals(listOf(feedUrl), fetched)
    }

    @Test
    fun `a feed that gives two episodes one guid shows the first of them, once`() = runTest {
        val feed = """
            <rss version="2.0"><channel><title>Doubled</title>
              <item><title>One</title><guid>same</guid><enclosure url="https://cdn.example.com/1.mp3"/></item>
              <item><title>Again</title><guid>same</guid><enclosure url="https://cdn.example.com/2.mp3"/></item>
              <item><title>Two</title><guid>other</guid><enclosure url="https://cdn.example.com/3.mp3"/></item>
            </channel></rss>
        """.trimIndent()

        val preview = repository(FetchResult.Success(feed)).preview(feedUrl) as PreviewResult.Loaded

        assertEquals(listOf("One", "Two"), preview.episodes.map { it.title })
        assertEquals(2, preview.episodes.map { it.id }.toSet().size)
    }

    @Test
    fun `a preview of an unreachable feed says why`() = runTest {
        val preview = repository(FetchResult.Failure("offline")).preview(feedUrl)

        assertEquals(PreviewResult.Failed("offline"), preview)
    }

    @Test
    fun `fetches remote Podcasting 2_0 chapters for an episode that links them`() = runTest {
        val chaptersUrl = "https://chapters.example.com/ep.json"
        val feedXml = """
            <rss version="2.0"><channel><title>Chaptered</title>
              <item><title>Ep</title><guid>ep1</guid>
                <enclosure url="https://cdn.example.com/ep.mp3"/>
                <podcast:chapters url="$chaptersUrl" type="application/json+chapters"/>
              </item>
            </channel></rss>
        """.trimIndent()
        val chaptersJson = """{"chapters":[{"startTime":0,"title":"Intro"},{"startTime":30,"title":"Main"}]}"""
        val repository = DefaultPodcastRepository(
            fetcher = { url ->
                FetchResult.Success(if (url.value == chaptersUrl) chaptersJson else feedXml)
            },
            store = store,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

        repository.subscribe(feedUrl)

        val episode = checkNotNull(store.saved).second.single()
        assertEquals(2, episode.chapters.size)
        assertEquals("Intro", episode.chapters[0].title)
        assertEquals("Main", episode.chapters[1].title)
    }

    @Test
    fun `one malformed chapter costs that chapter, not the feed and the feeds after it`() = runTest {
        val feedXml = """
            <rss version="2.0"><channel><title>Chaptered</title>
              <item><title>Ep</title><guid>ep1</guid>
                <enclosure url="https://cdn.example.com/ep.mp3"/>
                <podcast:chapters url="https://chapters.example.com/ep.json" type="application/json+chapters"/>
              </item>
            </channel></rss>
        """.trimIndent()
        val chaptersJson = """{"chapters":[{"startTime":0,"title":{"en":"Intro"}},{"startTime":30,"title":"Main"}]}"""
        val nextUrl = HttpUrl.of("https://podcast.example.com/the-next-feed.xml")
        val nextXml = checkNotNull(javaClass.getResource("/sample-feed.xml")).readText()
        val repository = DefaultPodcastRepository(
            fetcher = { url ->
                FetchResult.Success(
                    when (url) {
                        feedUrl -> feedXml
                        nextUrl -> nextXml
                        else -> chaptersJson
                    },
                )
            },
            store = store,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )
        repository.subscribe(feedUrl)
        assertEquals(listOf("Main"), checkNotNull(store.saved).second.single().chapters.map { it.title })
        repository.subscribe(nextUrl)

        val report = repository.refresh()

        assertEquals(listOf(SourceId(feedUrl.value), SourceId(nextUrl.value)), report.updated)
    }

    @Test
    fun `subscribing twice reports AlreadySubscribed`() = runTest {
        val xml = checkNotNull(javaClass.getResource("/sample-feed.xml")).readText()
        val repository = repository(FetchResult.Success(xml))

        repository.subscribe(feedUrl)
        assertEquals(
            SubscribeResult.AlreadySubscribed(SourceId(feedUrl.value)),
            repository.subscribe(feedUrl),
        )
    }

    @Test
    fun `network failure is reported as a value`() = runTest {
        val result = repository(FetchResult.Failure("HTTP 503")).subscribe(feedUrl)
        assertEquals(SubscribeResult.Failure.Network("HTTP 503"), result)
    }

    @Test
    fun `unparseable body is reported as InvalidFeed`() = runTest {
        val result = repository(FetchResult.Success("not a feed")).subscribe(feedUrl)
        assertTrue(result is SubscribeResult.Failure.InvalidFeed)
    }

    @Test
    fun `unsubscribe removes the feed from the store`() = runTest {
        val xml = checkNotNull(javaClass.getResource("/sample-feed.xml")).readText()
        val repository = repository(FetchResult.Success(xml))
        repository.subscribe(feedUrl)

        repository.unsubscribe(SourceId(feedUrl.value))
        assertTrue(store.removed.contains(SourceId(feedUrl.value)))
    }
}

private class InMemoryPodcastStore : SubscriptionStore {
    var saved: Pair<Subscription, List<MediaItem>>? = null
    val removed = mutableListOf<SourceId>()

    private val subscriptions = MutableStateFlow<List<Subscription>>(emptyList())
    private val episodes = MutableStateFlow<List<MediaItem>>(emptyList())

    override fun observeSubscriptions(): Flow<List<Subscription>> = subscriptions
    override fun observeItems(): Flow<List<MediaItem>> = episodes
    override fun observePublishedSince(since: Instant): Flow<List<PublishedItem>> =
        episodes.map { it.publishedSince(since) }
    override suspend fun itemsOf(id: SourceId): List<MediaItem> = episodes.value.filter { it.sourceId == id }
    override suspend fun contains(id: SourceId): Boolean =
        subscriptions.value.any { it.source.id == id }

    override suspend fun feedSync(id: SourceId): FeedSync = FeedSync.NONE

    override suspend fun knownChapters(id: SourceId): Map<MediaItemId, KnownChapters> = emptyMap()

    override suspend fun saveSource(subscription: Subscription, items: List<MediaItem>, sync: FeedSync) {
        saved = subscription to items
        // REPLACES by source id, as `@Upsert` does in the real store. It appended, so saving the
        // same feed twice left two rows sharing one id — a fake that cannot fail the way the thing
        // it stands in for fails. Nothing depended on the old behaviour, but a second `refresh()`
        // in any future test would silently have refreshed the same feed twice.
        subscriptions.value = subscriptions.value.filterNot { it.source.id == subscription.source.id } +
            subscription
    }

    override suspend fun saveIfSubscribed(
        subscription: Subscription,
        items: List<MediaItem>,
        sync: FeedSync,
    ): Boolean = contains(subscription.source.id).also { if (it) saveSource(subscription, items, sync) }

    override suspend fun removeSource(id: SourceId) {
        removed += id
        subscriptions.value = subscriptions.value.filterNot { it.source.id == id }
    }
}

class PodcastFeedParsedOffTheCallerTest {

    @Test
    fun `a feed is parsed and mapped off the thread that asked for it`() {
        val xml = checkNotNull(javaClass.getResource("/sample-feed.xml")).readText()
        val main = Executors.newSingleThreadExecutor { Thread(it, "pretend-main") }
        val namedOn = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, tag, _, _ ->
            if (tag == "podcast") synchronized(namedOn) { namedOn += Thread.currentThread().name }
        }
        try {
            runBlocking(main.asCoroutineDispatcher()) {
                DefaultPodcastRepository(fetcher = { FetchResult.Success(xml) }, store = InMemoryPodcastStore())
                    .subscribe(HttpUrl.of("https://podcast.example.com/feed.xml"))
            }
        } finally {
            Diag.sink = previous
            main.shutdown()
        }
        assertTrue("named on $namedOn", namedOn.isNotEmpty() && namedOn.none { it.startsWith("pretend-main") })
    }
}

private const val EMPTY_PROGRAMME =
    "{\"programme_episodes\":{\"page\":1,\"per_page\":50,\"count\":0,\"elements\":[],\"programme\":null}}"
