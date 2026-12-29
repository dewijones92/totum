package com.dewijones92.totum.data.podcast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.labels.MakersWords
import com.dewijones92.totum.data.net.ConditionalFetch
import com.dewijones92.totum.data.net.FeedValidators
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ConditionalPodcastRefreshTest {

    private class FeedServer {
        var episodes: List<Pair<String, String?>> = emptyList()
        var title = "Chaptered"
        var validators = FeedValidators("\"v1\"", "Mon, 07 Dec 2026 10:00:00 GMT")
        var down = false
        var sameIdForAll = false
        val chapterFiles = mutableMapOf<String, String>()
        val feedAsked = mutableListOf<FeedValidators>()
        val chapterFetched = mutableListOf<String>()

        fun xml(): String {
            val items = episodes.joinToString("\n") { (guid, chapters) ->
                val tag = chapters
                    ?.let { """<podcast:chapters url="$it" type="application/json+chapters"/>""" }
                    .orEmpty()
                val id = if (sameIdForAll) "one-id" else guid
                """<item><title>Ep $guid</title><guid>$id</guid>
                   <enclosure url="https://cdn.example.com/$guid.mp3"/>$tag</item>"""
            }
            return """<rss version="2.0"><channel><title>$title</title>$items</channel></rss>"""
        }

        val fetcher = object : HttpTextFetcher {
            override suspend fun fetch(url: HttpUrl): FetchResult {
                val file = chapterFiles[url.value]
                chapterFetched += url.value
                return if (file != null) FetchResult.Success(file) else FetchResult.Failure("HTTP 404", 404)
            }

            override suspend fun fetchIfChanged(url: HttpUrl, known: FeedValidators): ConditionalFetch {
                feedAsked += known
                return when {
                    down -> ConditionalFetch.Failed(FetchResult.Failure("HTTP 503", 503))
                    !known.isEmpty && known.etag == validators.etag -> ConditionalFetch.NotModified
                    else -> ConditionalFetch.Changed(xml(), validators)
                }
            }
        }
    }

    private val feedUrl = HttpUrl.of("https://podcast.example.com/feed.xml")
    private val id = SourceId(feedUrl.value)
    private val server = FeedServer()
    private val store = InMemorySubscriptionStore()
    private val lines = mutableListOf<String>()
    private lateinit var before: Diag.Sink

    private val repository = DefaultPodcastRepository(
        fetcher = server.fetcher,
        store = store,
        clock = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC),
    )

    @Before
    fun capture() {
        before = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "podcast") lines += message }
    }

    @After
    fun release() {
        Diag.sink = before
    }

    private fun chapters(vararg titles: String) =
        """{"chapters":[${titles.mapIndexed { i, t -> """{"startTime":${i * 60},"title":"$t"}""" }.joinToString(
            ","
        )}]}"""

    private suspend fun stored() = store.observeItems().first().associateBy { it.id.value }

    @Test
    fun `the validators the server gave are kept and sent back on the next refresh`() = runTest {
        server.episodes = listOf("a" to null)

        repository.subscribe(feedUrl)
        repository.refresh()

        assertEquals(listOf(FeedValidators.NONE, server.validators), server.feedAsked)
        val sync = store.feedSync(id)
        assertEquals(server.validators, sync.validators)
        assertEquals(DefaultPodcastRepository.PARSE_GENERATION, sync.generation)
    }

    @Test
    fun `a 304 means nothing new, leaves the stored feed alone and is logged with the feed`() = runTest {
        server.episodes = listOf("a" to null)
        repository.subscribe(feedUrl)
        server.title = "Renamed behind a 304"
        server.episodes = listOf("a" to null, "b" to null)

        val report = repository.refresh()

        assertEquals(listOf(id), report.updated)
        assertTrue(report.failures.isEmpty())
        assertEquals(listOf("a"), stored().keys.toList())
        assertEquals("Chaptered", store.observeSubscriptions().first().single().source.title)
        val said = lines.single { it.startsWith("feed ") && "not modified" in it }
        assertTrue(said, "\"Chaptered\"" in said && "304" in said && "\"v1\"" in said && feedUrl.value in said)
        assertTrue(lines.toString(), lines.any { "1 not modified" in it })
    }

    @Test
    fun `a changed feed is read in full and its new validators replace the old`() = runTest {
        server.episodes = listOf("a" to null)
        repository.subscribe(feedUrl)
        server.episodes = listOf("a" to null, "b" to null)
        server.validators = FeedValidators("\"v2\"", "Tue, 08 Dec 2026 10:00:00 GMT")

        repository.refresh()

        assertEquals(setOf("a", "b"), stored().keys)
        assertEquals(server.validators, store.feedSync(id).validators)
    }

    @Test
    fun `a feed read by an older parser is read in full once, even though the server would say 304`() = runTest {
        server.episodes = listOf("a" to null)
        repository.subscribe(feedUrl)
        val source = store.observeSubscriptions().first().single()
        store.saveSource(
            source,
            stored().values.toList(),
            com.dewijones92.totum.data.subscription.FeedSync(
                server.validators,
                DefaultPodcastRepository.PARSE_GENERATION - 1,
            ),
        )
        server.episodes = listOf("a" to null, "b" to null)
        server.feedAsked.clear()

        repository.refresh()

        assertEquals(listOf(FeedValidators.NONE), server.feedAsked)
        assertEquals(setOf("a", "b"), stored().keys)
        assertEquals(DefaultPodcastRepository.PARSE_GENERATION, store.feedSync(id).generation)
        assertTrue(lines.toString(), lines.any { "older parser" in it })
    }

    @Test
    fun `the words of a followed feed are passed on when it is read, and not for a preview or a 304`() = runTest {
        val told = mutableListOf<List<MakersWords>>()
        val listening = DefaultPodcastRepository(server.fetcher, store, onWords = { told += it })
        server.episodes = listOf("a" to null)
        listening.preview(feedUrl)
        assertEquals(emptyList<Any>(), told)

        listening.subscribe(feedUrl)
        listening.refresh()

        assertEquals(listOf(listOf("a" to "Chaptered")), told.map { all -> all.map { it.id.value to it.maker } })
    }

    @Test
    fun `a refresh that breaks off before the words are kept reads the feed in full the next time`() = runTest {
        server.episodes = listOf("a" to null)
        repository.subscribe(feedUrl)
        server.episodes = listOf("a" to null, "b" to null)
        server.validators = FeedValidators("\"v2\"", null)
        val told = mutableListOf<Int>()
        var breaksOff = true
        val listening = DefaultPodcastRepository(
            server.fetcher,
            store,
            onWords = { if (breaksOff) error("the app was closed") else told += it.size },
        )

        runCatching { listening.refresh() }
        breaksOff = false
        listening.refresh()
        listening.refresh()

        assertEquals(listOf(2), told)
    }

    @Test
    fun `of two episodes under one id only the words of the one that is kept are passed on`() = runTest {
        val told = mutableListOf<String>()
        val listening =
            DefaultPodcastRepository(server.fetcher, store, onWords = { all -> told += all.map { it.title } })
        server.episodes = listOf("a" to null, "b" to null)
        server.sameIdForAll = true

        listening.subscribe(feedUrl)

        assertEquals(listOf("Ep a"), told)
        assertEquals("Ep a", stored().values.single().title)
    }

    @Test
    fun `a failed conditional fetch is reported and leaves the stored episodes`() = runTest {
        server.episodes = listOf("a" to null)
        repository.subscribe(feedUrl)
        server.down = true

        val report = repository.refresh()

        assertTrue(report.failures.single() is FeedRefreshFailure.Unreachable)
        assertEquals(setOf("a"), stored().keys)
        assertEquals(server.validators, store.feedSync(id).validators)
    }

    @Test
    fun `remote chapter files are fetched for new episodes only`() = runTest {
        server.chapterFiles["https://c.example.com/a.json"] = chapters("Intro", "Main")
        server.chapterFiles["https://c.example.com/b.json"] = chapters("Cold open")
        server.episodes = listOf("a" to "https://c.example.com/a.json")
        repository.subscribe(feedUrl)
        server.episodes = listOf("b" to "https://c.example.com/b.json", "a" to "https://c.example.com/a.json")
        server.validators = FeedValidators("\"v2\"", null)

        repository.refresh()

        assertEquals(
            listOf("https://c.example.com/a.json", "https://c.example.com/b.json"),
            server.chapterFetched,
        )
        assertEquals(listOf("Intro", "Main"), stored().getValue("a").chapters.map { it.title })
        assertEquals(listOf("Cold open"), stored().getValue("b").chapters.map { it.title })
        assertTrue(lines.toString(), lines.any { "chapter files: 1 fetched, 1 reused" in it })
    }

    @Test
    fun `a chapter file the feed now names at another address is fetched again`() = runTest {
        server.chapterFiles["https://c.example.com/a.json"] = chapters("Old")
        server.chapterFiles["https://c.example.com/a2.json"] = chapters("New one", "New two")
        server.episodes = listOf("a" to "https://c.example.com/a.json")
        repository.subscribe(feedUrl)
        server.episodes = listOf("a" to "https://c.example.com/a2.json")
        server.validators = FeedValidators("\"v2\"", null)

        repository.refresh()

        assertEquals(
            listOf("https://c.example.com/a.json", "https://c.example.com/a2.json"),
            server.chapterFetched,
        )
        assertEquals(listOf("New one", "New two"), stored().getValue("a").chapters.map { it.title })
    }

    @Test
    fun `a chapter file that failed is tried again on the next refresh`() = runTest {
        server.episodes = listOf("a" to "https://c.example.com/a.json")
        repository.subscribe(feedUrl)
        server.chapterFiles["https://c.example.com/a.json"] = chapters("Intro")
        server.validators = FeedValidators("\"v2\"", null)

        repository.refresh()

        assertEquals(2, server.chapterFetched.size)
        assertEquals(listOf("Intro"), stored().getValue("a").chapters.map { it.title })
    }

    @Test
    fun `an episode pushed past the fetch cap by a new one keeps the chapters it had`() = runTest {
        val cap = (0 until DefaultPodcastRepository.REMOTE_CHAPTERS_LIMIT).map { "ep$it" }
        cap.forEach { server.chapterFiles["https://c.example.com/$it.json"] = chapters("Chapter of $it") }
        server.episodes = cap.map { it to "https://c.example.com/$it.json" }
        repository.subscribe(feedUrl)
        assertEquals(cap.size, server.chapterFetched.size)
        server.chapterFiles["https://c.example.com/new.json"] = chapters("Fresh")
        server.episodes = listOf("new" to "https://c.example.com/new.json") + server.episodes
        server.validators = FeedValidators("\"v2\"", null)

        repository.refresh()

        assertEquals(cap.size + 1, server.chapterFetched.size)
        val last = stored().getValue(cap.last())
        assertEquals(listOf("Chapter of ${cap.last()}"), last.chapters.map { it.title })
    }

    @Test
    fun `a subscribe is never answered not modified, and a preview stores nothing`() = runTest {
        server.episodes = listOf("a" to null)

        repository.preview(feedUrl)

        assertEquals(listOf(FeedValidators.NONE), server.feedAsked)
        assertTrue(store.observeSubscriptions().first().isEmpty())
    }

    @Test
    fun `a fetcher that cannot ask is asked for the whole feed every time`() = runTest {
        var fetches = 0
        val plain = DefaultPodcastRepository(
            fetcher = HttpTextFetcher {
                fetches++
                FetchResult.Success(FeedServer().also { it.episodes = listOf("a" to null) }.xml())
            },
            store = store,
        )
        plain.subscribe(feedUrl)

        plain.refresh()
        plain.refresh()

        assertEquals(3, fetches)
        assertEquals(setOf("a"), stored().keys)
        assertTrue(store.feedSync(id).validators.isEmpty)
        assertEquals(MediaSource.PodcastFeed::class, store.observeSubscriptions().first().single().source::class)
    }
}
