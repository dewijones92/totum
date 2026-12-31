package com.dewijones92.totum.ui.search

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.search.HistorySlot
import com.dewijones92.totum.data.search.SearchHistoryStore
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchOutcome
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.search.SearchSource
import com.dewijones92.totum.data.search.YtDlpVideoSearchSource
import com.dewijones92.totum.data.search.fake.InMemorySearchHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.music.MusicAlbumRef
import com.dewijones92.totum.innertube.music.MusicArtistRef
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.search.SearchViewModel.Results
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val engine = FakeYtDlpEngine()
    private val playback = FakePlaybackController()
    private val repository = FakePodcastRepository()

    private val podcastHit = SearchHit.Podcast(
        title = "In Our Tent",
        subtitle = "BBC",
        artworkUrl = null,
        feedUrl = HttpUrl.of("https://podcasts.files.bbci.co.uk/b006qykl.rss"),
    )

    private var cannedSegments: List<SkipSegment> = emptyList()

    // Search plays through the queue like every other screen now, so the test wires the
    // real queue (over a fake controller) instead of reaching for the launcher directly.
    private val queue by lazy {
        PlaybackQueue(
            playback,
            VideoPlaybackLauncher(
                VideoResolver(engine, SkipSegmentSource { cannedSegments }),
                playback,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            CoroutineScope(dispatcher),
            InMemoryQueueStore(),
        )
    }

    private fun viewModel(
        podcastSearch: SearchSource = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(listOf(podcastHit))) },
        videoSearch: SearchSource = YtDlpVideoSearchSource(engine),
        musicSearch: SearchSource = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(emptyList())) },
        albumSearch: SearchSource = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(emptyList())) },
        artistSearch: SearchSource = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(emptyList())) },
        scope: SearchScope = SearchScope.EVERYTHING,
        history: SearchHistoryStore = InMemorySearchHistoryStore(),
    ) = SearchViewModel(
        sources = SearchSources(
            podcasts = podcastSearch,
            videos = videoSearch,
            music = musicSearch,
            albums = albumSearch,
            artists = artistSearch,
            books = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(emptyList())) },
            bbc = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(emptyList())) },
        ),
        scope = scope,
        // No home server in these tests: the section is simply absent, which is the common case.
        torrents = null,
        podcastRepository = repository,
        queue = queue,
        history = history,
    )

    /** The video titles currently on screen — one accessor, so the section's shape lives in one place. */
    private fun shownVideoTitles(model: SearchViewModel): List<String>? =
        (model.uiState.value.results as? Results.Loaded)?.videos?.itemsOrNull?.items?.map { it.title }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `the music scope asks only the music catalogues`() = runTest(dispatcher) {
        val album = MusicAlbumRef("MPREb_x", "Abbot Road", "The Beetroots", "1969", MusicReleaseKind.ALBUM, null)
        val artist = MusicArtistRef("UCx", "The Beetroots", null, null)
        val viewModel = viewModel(
            podcastSearch = SearchSource { _, _, _ -> error("podcasts must not be asked in the music scope") },
            videoSearch = SearchSource { _, _, _ -> error("videos must not be asked in the music scope") },
            albumSearch = SearchSource { _, _, _ -> SearchOutcome.Success(Page.last(listOf(SearchHit.Album(album)))) },
            artistSearch = SearchSource { _, _, _ ->
                SearchOutcome.Success(
                    Page.last(listOf(SearchHit.Artist(artist)))
                )
            },
            scope = SearchScope.MUSIC,
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.search("abbot road")
        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertEquals(SearchSection.Absent, results.podcasts)
        assertEquals(SearchSection.Absent, results.videos)
        assertEquals(SearchSection.Absent, results.torrents)
        assertEquals(listOf(SearchHit.Album(album)), results.albums.itemsOrNull?.items)
        assertEquals(listOf(SearchHit.Artist(artist)), results.artists.itemsOrNull?.items)
        assertTrue(results.songs is SearchSection.Found)
    }

    @Test
    fun `more albums shows the rest of the page it has, then fetches the next`() = runTest(dispatcher) {
        fun album(n: Int) = SearchHit.Album(
            MusicAlbumRef("MPREb_$n", "Album $n", "Someone", null, MusicReleaseKind.ALBUM, null)
        )
        val asked = mutableListOf<String?>()
        val viewModel = viewModel(
            albumSearch = SearchSource { _, _, after ->
                asked += after?.value
                if (after == null) {
                    SearchOutcome.Success(Page((1..12).map(::album), PageToken("p2")))
                } else {
                    SearchOutcome.Success(Page.last((13..15).map(::album)))
                }
            },
            scope = SearchScope.MUSIC,
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("flamenco")
        advanceUntilIdle()
        fun loaded() = viewModel.uiState.value.results as Results.Loaded

        assertEquals(8, loaded().shown(MusicShelf.ALBUMS))
        assertTrue(loaded().hasMore(MusicShelf.ALBUMS))

        viewModel.moreMusic(MusicShelf.ALBUMS)
        advanceUntilIdle()
        assertEquals("the rest of the page needs no fetch", listOf<String?>(null), asked)
        assertTrue(loaded().shown(MusicShelf.ALBUMS) >= 12)

        viewModel.moreMusic(MusicShelf.ALBUMS)
        advanceUntilIdle()
        assertEquals(listOf(null, "p2"), asked)
        assertEquals(15, loaded().albums.itemsOrNull?.items?.size)
        assertFalse(loaded().hasMore(MusicShelf.ALBUMS))
    }

    @Test
    fun `more albums that do not arrive offer another try`() = runTest(dispatcher) {
        fun album(n: Int) = SearchHit.Album(
            MusicAlbumRef("MPREb_$n", "Album $n", "Someone", null, MusicReleaseKind.ALBUM, null)
        )
        var offline = true
        val viewModel = viewModel(
            albumSearch = SearchSource { _, _, after ->
                when {
                    after == null -> SearchOutcome.Success(Page((1..8).map(::album), PageToken("p2")))
                    offline -> SearchOutcome.Failure("offline")
                    else -> SearchOutcome.Success(Page.last((9..12).map(::album)))
                }
            },
            scope = SearchScope.MUSIC,
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("flamenco")
        advanceUntilIdle()
        fun loaded() = viewModel.uiState.value.results as Results.Loaded

        viewModel.moreMusic(MusicShelf.ALBUMS)
        advanceUntilIdle()
        assertEquals(MusicShelf.ALBUMS, loaded().moreFailed)
        assertTrue("there is more, it only did not arrive", loaded().hasMore(MusicShelf.ALBUMS))

        offline = false
        viewModel.moreMusic(MusicShelf.ALBUMS)
        advanceUntilIdle()
        assertEquals(null, loaded().moreFailed)
        assertEquals(12, loaded().albums.itemsOrNull?.items?.size)
    }

    @Test
    fun `global search does not ask for albums or artists`() = runTest(dispatcher) {
        engine.registerSearch("time", listOf(FakeYtDlpEngine.sampleSearchEntry()))
        val viewModel = viewModel(
            albumSearch = SearchSource { _, _, _ -> error("albums are for the music tab") },
            artistSearch = SearchSource { _, _, _ -> error("artists are for the music tab") },
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.search("time")
        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertEquals(SearchSection.Absent, results.albums)
        assertEquals(SearchSection.Absent, results.artists)
        assertEquals(listOf(podcastHit), results.podcasts.itemsOrNull)
    }

    @Test
    fun `search loads both sections`() = runTest(dispatcher) {
        engine.registerSearch("time", listOf(FakeYtDlpEngine.sampleSearchEntry()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.search("time")
        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertEquals(listOf(podcastHit), results.podcasts.itemsOrNull)
        assertEquals(1, results.videos.itemsOrNull!!.items.size)
        assertEquals("Sample result", results.videos.itemsOrNull!!.items[0].title)
    }

    @Test
    fun `typing drives a debounced search once the query is long enough`() = runTest(dispatcher) {
        engine.registerSearch("time", listOf(FakeYtDlpEngine.sampleSearchEntry()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }

        // A single character stays Idle — we don't hammer the backends per keystroke.
        viewModel.onQueryChange("t")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.results is Results.Idle)

        // Enough characters: after the debounce, results load without an explicit submit.
        viewModel.onQueryChange("time")
        advanceUntilIdle()
        val results = viewModel.uiState.value.results as Results.Loaded
        assertEquals(listOf(podcastHit), results.podcasts.itemsOrNull)
        assertEquals(1, results.videos.itemsOrNull!!.items.size)
        assertEquals("nothing was submitted, and the results still know their words", "time", results.query)
    }

    /** A source that hands out numbered pages, so paging can be driven to exhaustion. */
    private fun pagedVideos(pages: List<Page<SearchHit>>): SearchSource {
        var index = 0
        return SearchSource { _, _, after ->
            // A first search must not consume a continuation page.
            if (after == null) index = 0
            SearchOutcome.Success(pages.getOrElse(index++) { Page.empty() })
        }
    }

    private fun videoHit(id: String) = SearchHit.Video(
        title = id,
        subtitle = null,
        artworkUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
        durationSeconds = null,
    )

    @Test
    fun `loading more appends the next page and keeps what is already shown`() = runTest(dispatcher) {
        val viewModel = viewModel(
            videoSearch = pagedVideos(
                listOf(
                    Page(listOf(videoHit("one")), PageToken("t1")),
                    Page.last(listOf(videoHit("two"))),
                ),
            ),
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("time")
        advanceUntilIdle()
        assertEquals(listOf("one"), shownVideoTitles(viewModel))

        viewModel.loadMoreVideos()
        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertEquals(listOf("one", "two"), results.videos.itemsOrNull!!.items.map { it.title })
        assertFalse("the last page must end the scroll", results.canLoadMore)
    }

    @Test
    fun `a next page that fails offers another try and is not the end`() = runTest(dispatcher) {
        var offline = true
        val viewModel = viewModel(
            videoSearch = SearchSource { _, _, after ->
                when {
                    after == null -> SearchOutcome.Success(Page(listOf(videoHit("one")), PageToken("t1")))
                    offline -> SearchOutcome.Failure("offline")
                    else -> SearchOutcome.Success(Page.last(listOf(videoHit("two"))))
                }
            },
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("time")
        advanceUntilIdle()
        fun loaded() = viewModel.uiState.value.results as Results.Loaded

        viewModel.loadMoreVideos()
        advanceUntilIdle()

        assertTrue(loaded().nextPageFailed)
        assertTrue("there is more, it only did not arrive", loaded().canLoadMore)
        assertFalse(loaded().loadingMore)

        offline = false
        viewModel.loadMoreVideos()
        advanceUntilIdle()

        assertFalse(loaded().nextPageFailed)
        assertEquals(listOf("one", "two"), shownVideoTitles(viewModel))
    }

    @Test
    fun `a section answering after load more does not undo the loaded page`() = runTest(dispatcher) {
        val viewModel = viewModel(
            videoSearch = pagedVideos(
                listOf(
                    Page((1..8).map { videoHit("a$it") }, PageToken("t1")),
                    Page.last((1..8).map { videoHit("b$it") }),
                ),
            ),
            podcastSearch = SearchSource { _, _, _ ->
                delay(SLOW_SECTION_MILLIS)
                SearchOutcome.Success(Page.last(listOf(podcastHit)))
            },
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("time")
        advanceTimeBy(SEARCH_SETTLED_MILLIS)
        runCurrent()
        assertEquals(8, shownVideoTitles(viewModel)?.size)

        viewModel.loadMoreVideos()
        runCurrent()
        assertEquals(16, shownVideoTitles(viewModel)?.size)

        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertTrue("the podcasts did arrive", results.podcasts is SearchSection.Found)
        assertEquals("the late section re-sent the older state", 16, shownVideoTitles(viewModel)?.size)
    }

    @Test
    fun `a section answering after more music does not undo the shelf`() = runTest(dispatcher) {
        fun album(n: Int) = SearchHit.Album(
            MusicAlbumRef("MPREb_$n", "Album $n", "Someone", null, MusicReleaseKind.ALBUM, null)
        )
        val viewModel = viewModel(
            albumSearch = SearchSource { _, _, after ->
                if (after == null) {
                    SearchOutcome.Success(Page((1..12).map(::album), PageToken("p2")))
                } else {
                    SearchOutcome.Success(Page.last((13..15).map(::album)))
                }
            },
            musicSearch = SearchSource { _, _, _ ->
                delay(SLOW_SECTION_MILLIS)
                SearchOutcome.Success(Page.last(emptyList()))
            },
            scope = SearchScope.MUSIC,
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("flamenco")
        advanceTimeBy(SEARCH_SETTLED_MILLIS)
        runCurrent()
        viewModel.moreMusic(MusicShelf.ALBUMS)
        runCurrent()
        viewModel.moreMusic(MusicShelf.ALBUMS)
        runCurrent()
        fun loaded() = viewModel.uiState.value.results as Results.Loaded
        assertEquals(15, loaded().albums.itemsOrNull?.items?.size)

        advanceUntilIdle()

        assertEquals("the late section re-sent the older state", 15, loaded().albums.itemsOrNull?.items?.size)
        assertTrue(loaded().shown(MusicShelf.ALBUMS) > 8)
    }

    /** YouTube does return overlapping pages; a repeat must not double a row. */
    @Test
    fun `an overlapping page does not duplicate rows`() = runTest(dispatcher) {
        val viewModel = viewModel(
            videoSearch = pagedVideos(
                listOf(
                    Page(listOf(videoHit("one")), PageToken("t1")),
                    Page.last(listOf(videoHit("one"), videoHit("two"))),
                ),
            ),
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("time")
        advanceUntilIdle()
        viewModel.loadMoreVideos()
        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertEquals(listOf("one", "two"), results.videos.itemsOrNull!!.items.map { it.title })
    }

    @Test
    fun `a final page offers nothing more to load`() = runTest(dispatcher) {
        val viewModel = viewModel(videoSearch = pagedVideos(listOf(Page.last(listOf(videoHit("only"))))))
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.search("time")
        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertFalse(results.canLoadMore)

        // Asking anyway is a no-op rather than an error or a duplicate fetch.
        viewModel.loadMoreVideos()
        advanceUntilIdle()
        assertEquals(listOf("only"), shownVideoTitles(viewModel))
    }

    @Test
    fun `one backend failing does not hide the other`() = runTest(dispatcher) {
        engine.registerSearch("time", listOf(FakeYtDlpEngine.sampleSearchEntry()))
        val viewModel = viewModel(podcastSearch = SearchSource { _, _, _ -> SearchOutcome.Failure("down") })
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.search("time")
        advanceUntilIdle()

        val results = viewModel.uiState.value.results as Results.Loaded
        assertTrue("only the podcast section should be marked failed", results.podcasts is SearchSection.Failed)
        assertEquals(1, results.videos.itemsOrNull!!.items.size)
    }

    @Test
    fun `subscribing from search lands in subscriptions and marks the hit`() = runTest(dispatcher) {
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.subscribe(podcastHit)
        advanceUntilIdle()

        assertTrue(podcastHit.feedUrl.value in viewModel.uiState.value.subscribedFeeds)
    }

    @Test
    fun `playing a video hit resolves the stream and its skip segments`() = runTest(dispatcher) {
        val entry = FakeYtDlpEngine.sampleSearchEntry(id = "v9", title = "Playable")
        engine.registerMedia(entry.watchUrl, FakeYtDlpEngine.sampleMetadata(id = "v9"))
        cannedSegments = listOf(SkipSegment(10.seconds, 25.seconds))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.playVideo(
            SearchHit.Video(
                title = entry.title,
                subtitle = null,
                artworkUrl = null,
                watchUrl = entry.watchUrl,
                durationSeconds = 90,
            ),
        )
        advanceUntilIdle()

        val playing = playback.state.value
        assertNotNull(playing)
        assertEquals("Sample video", playing?.title)
        assertEquals(cannedSegments, playback.lastSkipSegments)
        assertEquals("nothing is left spinning", null, viewModel.uiState.value.resolving)
    }

    @Test
    fun `a video that will not play is told as in every other list, by its name`() = runTest(dispatcher) {
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }
        val told = mutableListOf<String>()
        backgroundScope.launch { queue.refusedTaps.collect { told += it.title } }
        runCurrent()

        viewModel.playVideo(
            SearchHit.Video(
                title = "Gone",
                subtitle = null,
                artworkUrl = null,
                watchUrl = HttpUrl.of("https://example.com/watch?v=gone"),
                durationSeconds = null,
            ),
        )
        advanceUntilIdle()

        assertEquals(listOf("Gone"), told)
        assertEquals("nothing is left spinning", null, viewModel.uiState.value.resolving)
    }

    @Test
    fun `clear all hands back every recent search in its slot and empties the history`() = runTest(dispatcher) {
        val viewModel = viewModel(history = InMemorySearchHistoryStore(listOf("grumbark", "pimmy", "blonk")))
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        val cleared = viewModel.clearHistory()
        advanceUntilIdle()

        assertEquals(
            listOf(HistorySlot(0, "grumbark"), HistorySlot(1, "pimmy"), HistorySlot(2, "blonk")),
            cleared,
        )
        assertEquals(emptyList<String>(), viewModel.uiState.value.history)
    }

    @Test
    fun `restoring what clear all handed back brings the history back in its old order`() = runTest(dispatcher) {
        val viewModel = viewModel(history = InMemorySearchHistoryStore(listOf("grumbark", "pimmy", "blonk")))
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        val cleared = viewModel.clearHistory()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), viewModel.uiState.value.history)

        viewModel.restoreHistory(cleared)
        advanceUntilIdle()

        assertEquals(listOf("grumbark", "pimmy", "blonk"), viewModel.uiState.value.history)
    }

    @Test
    fun `a submitted query with line breaks is recorded in history as one single-line entry`() = runTest(dispatcher) {
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.search("in our\ntent")
        advanceUntilIdle()

        assertEquals(listOf("in our tent"), viewModel.uiState.value.history)
    }

    @Test
    fun `a page that is back without its results searches once more, and not over a newer search`() =
        runTest(dispatcher) {
            val asked = mutableListOf<String>()
            val history = InMemorySearchHistoryStore()
            val viewModel = viewModel(
                podcastSearch = SearchSource { query, _, _ ->
                    asked += query.value
                    SearchOutcome.Success(Page.last(listOf(podcastHit)))
                },
                history = history,
            )
            backgroundScope.launch { viewModel.uiState.collect {} }

            viewModel.searchAgain("time")
            advanceUntilIdle()
            assertEquals("time", (viewModel.uiState.value.results as Results.Loaded).query)
            assertEquals("it is no new entry", emptyList<String>(), viewModel.uiState.value.history)

            viewModel.searchAgain("something older")
            advanceUntilIdle()
            assertEquals(listOf("time"), asked)
        }

    @Test
    fun `submitting the same query again runs the backends again`() = runTest(dispatcher) {
        var podcastCalls = 0
        val viewModel = viewModel(
            podcastSearch = SearchSource { _, _, _ ->
                podcastCalls++
                SearchOutcome.Success(Page.last(listOf(podcastHit)))
            },
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.search("time")
        advanceUntilIdle()
        val afterFirstSubmit = podcastCalls
        assertTrue(afterFirstSubmit > 0)

        // A repeat submit (an external request for the same words, or a retry)
        // is a new submission, not a retype: the backends run again.
        viewModel.search("time")
        advanceUntilIdle()
        assertTrue(podcastCalls > afterFirstSubmit)

        // Typing the text that is already there changes nothing.
        val afterSecondSubmit = podcastCalls
        viewModel.onQueryChange("time")
        advanceUntilIdle()
        assertEquals(afterSecondSubmit, podcastCalls)
    }

    @Test
    fun `clearing an empty history offers nothing to undo`() = runTest(dispatcher) {
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(emptyList<HistorySlot>(), viewModel.clearHistory())
    }

    @Test
    fun `operator search sends clean base query to remote sources and filters results locally`() =
        runTest(dispatcher) {
            val askedVideos = mutableListOf<String>()
            val viewModel = viewModel(
                videoSearch = SearchSource { query, _, _ ->
                    askedVideos += query.value
                    SearchOutcome.Success(
                        Page.last(
                            listOf(
                                videoHit("v1").copy(title = "Amber Flux 2024 1080p HEVC"),
                                videoHit("v2").copy(title = "Amber Flux 2024 1080p x264"),
                                videoHit("v3").copy(title = "Amber Flux 2024 CAM x265"),
                            ),
                        ),
                    )
                },
            )
            backgroundScope.launch { viewModel.uiState.collect {} }

            viewModel.search("amber flux 2024 hevc OR 265 -cam")
            advanceUntilIdle()

            assertEquals(listOf("amber flux 2024"), askedVideos)
            assertEquals(listOf("Amber Flux 2024 1080p HEVC"), shownVideoTitles(viewModel))
        }

    @Test
    fun `pure top-level OR in SearchViewModel merges and deduplicates branches`() = runTest(dispatcher) {
        val askedVideos = mutableListOf<String>()
        val viewModel = viewModel(
            videoSearch = SearchSource { query, _, _ ->
                askedVideos += query.value
                val hits = when (query.value) {
                    "amber flux" -> listOf(
                        videoHit("shared").copy(title = "Amber Flux and Slow Otters"),
                        videoHit("v1").copy(title = "Amber Flux 2024"),
                    )
                    "slow otters" -> listOf(
                        videoHit("shared").copy(title = "Amber Flux and Slow Otters"),
                        videoHit("v2").copy(title = "Slow Otters 2023"),
                    )
                    else -> emptyList()
                }
                SearchOutcome.Success(Page.last(hits))
            },
        )
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.search(""""amber flux" OR "slow otters"""")
        advanceUntilIdle()

        assertEquals(setOf("amber flux", "slow otters"), askedVideos.toSet())
        assertEquals(
            setOf("Amber Flux and Slow Otters", "Amber Flux 2024", "Slow Otters 2023"),
            shownVideoTitles(viewModel)?.toSet(),
        )
        assertEquals(3, shownVideoTitles(viewModel)?.size)
    }

    private companion object {
        const val SLOW_SECTION_MILLIS = 1_000L
        const val SEARCH_SETTLED_MILLIS = 400L
    }
}
