package com.dewijones92.totum.ui.search

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dewijones92.totum.audiobooks.BookPlayer
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.append
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.search.HistorySlot
import com.dewijones92.totum.data.search.PlannedSearchSource
import com.dewijones92.totum.data.search.SearchHistoryStore
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchOutcome
import com.dewijones92.totum.data.search.SearchQuery
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.search.SearchSource
import com.dewijones92.totum.data.search.asSection
import com.dewijones92.totum.data.search.toSource
import com.dewijones92.totum.data.torrent.HomeTorrentServer
import com.dewijones92.totum.data.torrent.PreparedTorrent
import com.dewijones92.totum.data.torrent.SeenTorrent
import com.dewijones92.totum.data.torrent.TorrentCategory
import com.dewijones92.totum.data.torrent.TorrentEpisodes
import com.dewijones92.totum.data.torrent.TorrentFileDetail
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.data.torrent.TorrentSidecarSubtitles
import com.dewijones92.totum.data.torrent.TorrentTrust
import com.dewijones92.totum.data.torrent.TorrentsSeen
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.pictureOfFileName
import com.dewijones92.totum.domain.whereToResume
import com.dewijones92.totum.downloads.EpisodeDownloads
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.RunFromRow
import com.dewijones92.totum.queue.placeFromHere
import com.dewijones92.totum.stats.UseKind
import com.dewijones92.totum.ui.common.TrackedViewModel
import com.dewijones92.totum.ui.common.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The two halves of the home-server feature, together because neither is useful alone: search
 * with no server cannot play what it finds, and a server with no search has nothing to play.
 * Grouping them also keeps the view model's dependencies down to the things it actually has.
 */
class TorrentServices(
    val search: SearchSource,
    val server: HomeTorrentServer,
    val subtitles: TorrentSidecarSubtitles? = null,
    val seen: TorrentsSeen? = null,
    val playStates: suspend () -> Map<MediaItemId, PlayState> = { emptyMap() },
    val bookSearch: SearchSource? = null,
) {
    companion object {
        /** Null unless BOTH are configured, so a half-set-up server is absent rather than odd. */
        fun from(container: AppContainer): TorrentServices? {
            val search = container.torrentSearchSource ?: return null
            val server = container.homeTorrentServer ?: return null
            return TorrentServices(
                search,
                server,
                container.torrentSubtitles,
                container.torrentsSeen,
                playStates = { container.playbackProgressStore.observeStates().first() },
                bookSearch = container.audiobookTorrentSource,
            )
        }
    }
}

@Suppress("TooManyFunctions") // One method per user action on a screen with several sections.
class SearchViewModel(
    private val sources: SearchSources,
    /** Null when no home server is configured — the section is then absent, not broken. */
    private val torrents: TorrentServices?,
    private val podcastRepository: PodcastRepository,
    private val queue: PlaybackQueue,
    private val history: SearchHistoryStore,
    val scope: SearchScope = SearchScope.EVERYTHING,
    private val onSearched: (SearchScope) -> Unit = {},
    private val episodeDownloads: EpisodeDownloads? = null,
    private val operations: Operations? = null,
    private val books: BookPlayer? = null,
    private val placementChooser: PlacementChooser? = null,
) : TrackedViewModel("search") {

    private val plannedSources: SearchSources = SearchSources(
        podcasts = PlannedSearchSource(sources.podcasts),
        videos = PlannedSearchSource(sources.videos),
        music = PlannedSearchSource(sources.music),
        albums = PlannedSearchSource(sources.albums),
        artists = PlannedSearchSource(sources.artists),
        books = PlannedSearchSource(sources.books),
        bbc = PlannedSearchSource(sources.bbc),
        yours = sources.yours,
    )

    data class UiState(
        val results: Results = Results.Idle,
        /** Feed URLs already subscribed, so podcast hits render as such. */
        val subscribedFeeds: Set<String> = emptySet(),
        /** Recent searches, offered in the idle state. */
        val history: List<String> = emptyList(),
        /** Watch URL currently being resolved for playback, if any. */
        val resolving: String? = null,
    )

    sealed interface Results {
        data object Idle : Results
        data object Searching : Results

        /**
         * Sections are independent — in failure and, since 2026-08-07, in TIME.
         *
         * Each arrives on its own: whichever source answers first is on screen while the others are
         * still out. Before this the screen waited for all three, so every search cost as much as
         * the torrent search, which goes through Prowlarr and FlareSolverr and is seconds at best.
         */
        data class Loaded(
            /** The words that found these. The box may already hold others, typed since. */
            val query: String = "",
            val podcasts: SearchSection<List<SearchHit.Podcast>>,
            /** Carries its own continuation, so the section knows whether more exists. */
            val videos: SearchSection<Page<SearchHit.Video>>,
            val songs: SearchSection<Page<SearchHit.Song>> = SearchSection.Searching,
            val albums: SearchSection<Page<SearchHit.Album>> = SearchSection.Absent,
            val artists: SearchSection<Page<SearchHit.Artist>> = SearchSection.Absent,
            /** How many of each music shelf are on screen; a shelf holds its whole fetched page. */
            val musicShown: Map<MusicShelf, Int> = emptyMap(),
            /** [SearchSection.Absent] when no home server is set up, which is not a failure. */
            val torrents: SearchSection<List<SearchHit.Torrent>>,
            val books: SearchSection<List<SearchHit.Book>> = SearchSection.Absent,
            val bookTorrents: SearchSection<List<SearchHit.Torrent>> = SearchSection.Absent,
            val yours: SearchSection<List<SearchHit.YoursHit>> = SearchSection.Absent,
            val programmes: SearchSection<List<SearchHit.Programme>> = SearchSection.Absent,
            val loadingMore: Boolean = false,
            val nextPageFailed: Boolean = false,
            /** The music shelf whose next page did not arrive: there is more, and it can be asked for again. */
            val moreFailed: MusicShelf? = null,
        ) : Results {
            val canLoadMore: Boolean get() = videos.itemsOrNull?.hasMore == true

            fun shown(shelf: MusicShelf): Int = musicShown[shelf] ?: RESULTS_PER_SECTION

            fun page(shelf: MusicShelf): Page<SearchHit>? = when (shelf) {
                MusicShelf.SONGS -> songs.itemsOrNull
                MusicShelf.ALBUMS -> albums.itemsOrNull
                MusicShelf.ARTISTS -> artists.itemsOrNull
            }

            fun hasMore(shelf: MusicShelf): Boolean =
                page(shelf)?.let { it.items.size > shown(shelf) || it.hasMore } == true

            /** True while any section is still out — drives the one thin bar at the top. */
            val stillSearching: Boolean
                get() = podcasts.isSearching || videos.isSearching || songs.isSearching || torrents.isSearching ||
                    albums.isSearching || artists.isSearching || books.isSearching || bookTorrents.isSearching ||
                    programmes.isSearching ||
                    yours.isSearching
        }
    }

    /** What a tap is getting ready. A play that fails is told by the queue, a torrent by its operation. */
    private val resolving = MutableStateFlow<String?>(null)

    data class TorrentMenu(
        val title: String,
        val group: QueueGroup,
        val items: List<PlayableItem>,
        val details: Map<MediaItemId, TorrentFileDetail> = emptyMap(),
    )

    private val menu = MutableStateFlow<TorrentMenu?>(null)
    val torrentMenu: StateFlow<TorrentMenu?> = menu

    fun openTorrentMenu(hit: SearchHit.Torrent) {
        val server = torrents?.server ?: return
        Diag.log("search", "long-pressed \"${hit.title}\": preparing it at home for its menu")
        viewModelScope.launch {
            val (prepared, items) = prepareTracked(server, hit)
            if (prepared == null || items.isEmpty()) {
                Diag.warn("search", "\"${hit.title}\": nothing playable, so no menu")
                return@launch
            }
            Diag.log("search", "\"${hit.title}\": menu for ${items.size} file(s)")
            menu.value = TorrentMenu(
                prepared.name,
                QueueGroup(id = prepared.hash, title = prepared.name),
                items,
                TorrentPlayables.details(prepared),
            )
        }
    }

    fun closeTorrentMenu() {
        menu.value = null
    }

    fun queueTorrent(next: Boolean) {
        val chosen = menu.value ?: return
        Diag.log(
            "search",
            "\"${chosen.title}\": ${chosen.items.size} file(s) ${if (next) "played next" else "added to the queue"}"
        )
        if (next) queue.playNextAll(chosen.items, chosen.group) else queue.enqueueAll(chosen.items, chosen.group)
    }

    /**
     * The current query text, with the number of times it has been explicitly
     * submitted alongside it. Typing replaces the text and keeps the count; a
     * submit keeps or replaces the text and raises the count — so the stream
     * below can tell "the same text, submitted again" (run it again, e.g. an
     * external request repeating a query, or a retry of a failed search) from
     * "the same text, still being typed" (leave the running search alone).
     */
    private data class QueryText(val text: String, val submissions: Int)

    private val typed = MutableStateFlow(QueryText("", 0))

    val lastQuery: String get() = typed.value.text

    /**
     * The one search stream driving search-as-you-type: typing is debounced,
     * [distinctUntilChanged] avoids re-running an unchanged, unsubmitted query,
     * and [transformLatest] cancels any in-flight search when the query changes.
     * Below [MIN_QUERY_LENGTH] the results reset to Idle rather than hammering
     * the backends on a single keystroke.
     */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val searched: Flow<Results> = typed
        .debounce(DEBOUNCE_MILLIS)
        .map { QueryText(it.text.trim(), it.submissions) }
        .distinctUntilChanged()
        .transformLatest { input ->
            val raw = input.text
            if (raw.length < MIN_QUERY_LENGTH) {
                activeQuery = null
                loaded = null
                emit(Results.Idle)
            } else {
                emit(Results.Searching)
                val query = SearchQuery(raw)
                activeQuery = query
                emitAll(searchStream(query))
            }
        }

    /*
     * Held rather than derived, because "load more" appends to what is already on screen
     * — a pure derivation of the query text has nowhere to put page two. The typed flow
     * feeds this; loadMoreVideos and moreMusic write to the same [loaded] flow the sections do.
     */
    private val results = MutableStateFlow<Results>(Results.Idle)

    /** The query the current results belong to, so a continuation asks about the right one. */
    private var activeQuery: SearchQuery? = null

    @Volatile
    private var loaded: MutableStateFlow<Results.Loaded>? = null

    init {
        viewModelScope.launch { searched.collect { results.value = it } }
    }

    val torrentsSeen: StateFlow<Map<String, SeenTorrent>> =
        torrents?.seen?.records ?: MutableStateFlow(emptyMap())

    init {
        torrents?.seen?.let { seen -> viewModelScope.launch { seen.load() } }
    }

    val uiState: StateFlow<UiState> = combine(
        results,
        podcastRepository.observeSubscriptions().map { subscriptions ->
            subscriptions.mapNotNullTo(mutableSetOf()) {
                (it.source as? MediaSource.PodcastFeed)?.feedUrl?.value
            }
        },
        resolving,
        history.recent(),
    ) { results, subscribed, resolving, recent ->
        UiState(results, subscribed, recent, resolving)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState())

    /** Called on every keystroke; the debounce lives in the results flow. */
    fun onQueryChange(rawQuery: String) {
        typed.value = QueryText(rawQuery, typed.value.submissions)
    }

    /**
     * The page is back with [words] in its box, words it had results for, in a process that has searched for nothing:
     * Android ended the last one. They are searched for once more, and are no new entry in the history.
     */
    fun searchAgain(words: String) {
        if (typed.value.text.isNotEmpty()) return
        Diag.log("search", "back after the app was ended: searching again for the ${words.length} chars in the box")
        onQueryChange(words)
    }

    /** Explicit submit (search button / IME action / history tap); records to history. */
    fun search(rawQuery: String) {
        typed.value = QueryText(rawQuery, typed.value.submissions + 1)
        val trimmed = rawQuery.trim()
        if (trimmed.length >= MIN_QUERY_LENGTH) {
            viewModelScope.launch { history.record(trimmed) }
            onSearched(scope)
        }
    }

    fun removeHistory(query: String): HistorySlot? {
        val shown = uiState.value.history
        val index = shown.indexOfFirst { it.equals(query, ignoreCase = true) }
        if (index < 0) {
            Diag.log("search", "forget \"$query\" from search history: not among the ${shown.size} shown")
            return null
        }
        Diag.log("search", "forgot \"${shown[index]}\" from search history, slot ${index + 1} of ${shown.size}")
        viewModelScope.launch { history.remove(query) }
        return HistorySlot(index, shown[index])
    }

    fun restoreHistory(slot: HistorySlot) {
        Diag.log("search", "put \"${slot.query}\" back in search history, slot ${slot.index + 1}")
        viewModelScope.launch { history.restore(slot) }
    }

    fun clearHistory(): List<HistorySlot> {
        val shown = uiState.value.history
        val slots = shown.mapIndexed { index, query -> HistorySlot(index, query) }
        Diag.log("search", "cleared search history: ${shown.size} recent search(es) forgotten")
        viewModelScope.launch { history.clear() }
        return slots
    }

    fun restoreHistory(slots: List<HistorySlot>) {
        Diag.log("search", "put ${slots.size} recent search(es) back in search history")
        viewModelScope.launch { slots.forEach { history.restore(it) } }
    }

    /**
     * Every source at once, emitting again each time one of them answers.
     *
     * The previous version also ran them concurrently and then awaited all three, which threw the
     * concurrency away: the screen showed nothing until the slowest finished. Here the first emission
     * is "all three still looking" and each source updates only its own slot, so YouTube results are
     * on screen while the home server is still being asked.
     *
     * `channelFlow` because the emissions come from three sibling coroutines; it closes when they
     * have all finished, and `transformLatest` upstream cancels the whole thing when the query
     * changes — so a search nobody is waiting for stops making requests.
     */
    private fun searchStream(query: SearchQuery): Flow<Results> = channelFlow {
        val state = MutableStateFlow(startingSections(query))
        loaded = state
        launch { state.collect { send(it) } }
        val run = SearchRun(query, state)
        launchEverythingOnlySections(run, query)
        if (everything) {
            launch {
                run.section<List<SearchHit.Podcast>>(
                    name = "podcasts",
                    updates = { plannedSources.podcasts.updates(query, RESULTS_PER_SECTION) },
                    into = { loaded, s -> loaded.copy(podcasts = s) },
                    select = { it.page.items.filterIsInstance<SearchHit.Podcast>() },
                )
            }
            launch {
                run.section<Page<SearchHit.Video>>(
                    name = "videos",
                    updates = { plannedSources.videos.updates(query, RESULTS_PER_SECTION) },
                    into = { loaded, s -> loaded.copy(videos = s) },
                    select = { it.page.videosOnly() },
                )
            }
        }
        launch {
            run.section<Page<SearchHit.Song>>(
                name = "songs",
                updates = { plannedSources.music.updates(query, MUSIC_PAGE) },
                into = { loaded, s -> loaded.copy(songs = s) },
                select = { it.page.only<SearchHit.Song>() },
            )
        }
        if (music) {
            launch {
                run.section<Page<SearchHit.Album>>(
                    name = "albums",
                    updates = { plannedSources.albums.updates(query, MUSIC_PAGE) },
                    into = { loaded, s -> loaded.copy(albums = s) },
                    select = { it.page.only<SearchHit.Album>() },
                )
            }
            launch {
                run.section<Page<SearchHit.Artist>>(
                    name = "artists",
                    updates = { plannedSources.artists.updates(query, MUSIC_PAGE) },
                    into = { loaded, s -> loaded.copy(artists = s) },
                    select = { it.page.only<SearchHit.Artist>() },
                )
            }
        }
    }

    private fun CoroutineScope.launchEverythingOnlySections(run: SearchRun, query: SearchQuery) {
        if (!everything) return
        sources.yours?.let { yours ->
            launch {
                run.section<List<SearchHit.YoursHit>>(
                    name = "yours",
                    updates = { yours.updates(query, YOURS_RESULTS) },
                    into = { loaded, s -> loaded.copy(yours = s) },
                    select = { it.page.items.filterIsInstance<SearchHit.YoursHit>() },
                )
            }
        }
        launch {
            run.section<List<SearchHit.Book>>(
                name = "audiobooks",
                updates = { plannedSources.books.updates(query, BOOK_RESULTS) },
                into = { loaded, s -> loaded.copy(books = s) },
                select = { it.page.items.filterIsInstance<SearchHit.Book>() },
            )
        }
        launch {
            run.section<List<SearchHit.Programme>>(
                name = "BBC iPlayer",
                updates = { plannedSources.bbc.updates(query, BBC_RESULTS) },
                into = { loaded, s -> loaded.copy(programmes = s) },
                select = { it.page.items.filterIsInstance<SearchHit.Programme>() },
            )
        }
        val home = torrents ?: return
        launch {
            run.section<List<SearchHit.Torrent>>(
                name = "torrents",
                updates = { home.search.updates(query, TORRENT_RESULTS) },
                into = { loaded, s -> loaded.copy(torrents = s) },
                select = { it.page.items.filterIsInstance<SearchHit.Torrent>() },
            )
        }
        val bookTorrents = home.bookSearch ?: return
        launch {
            run.section<List<SearchHit.Torrent>>(
                name = "audiobook torrents",
                updates = { bookTorrents.updates(query, BOOK_RESULTS) },
                into = { loaded, s -> loaded.copy(bookTorrents = s) },
                select = { it.page.items.filterIsInstance<SearchHit.Torrent>() },
            )
        }
    }

    private val everything: Boolean get() = scope == SearchScope.EVERYTHING
    private val music: Boolean get() = scope == SearchScope.MUSIC

    private fun startingSections(query: SearchQuery): Results.Loaded {
        // The query's length, never its text: a query is what the user asked for,
        // and the diagnostics trail is shareable (SearchRequests promises the
        // same for queries that arrive from outside the app).
        Diag.log("search", "search (${query.value.length} chars) scope=$scope")
        fun <T> only(wanted: Boolean): SearchSection<T> = if (wanted) SearchSection.Searching else SearchSection.Absent
        return Results.Loaded(
            query = query.value,
            podcasts = only(everything),
            videos = only(everything),
            songs = SearchSection.Searching,
            albums = only(music),
            artists = only(music),
            // Absent, not Searching: with no home server there is no section to wait for.
            torrents = only(everything && torrents != null),
            books = only(everything),
            programmes = only(everything),
            bookTorrents = only(everything && torrents?.bookSearch != null),
            yours = only(everything && sources.yours != null),
        )
    }

    fun subscribe(hit: SearchHit.Podcast) {
        viewModelScope.launch {
            // Outcome surfaces via observeSubscriptions; failures leave the button active.
            podcastRepository.subscribe(hit.feedUrl)
        }
    }

    fun playBook(hit: SearchHit.Book, label: String) {
        val player = books ?: return
        Diag.log("search", "play the book \"${hit.title}\" (${hit.identifier}) from search")
        viewModelScope.launch { player.play(hit.toSource(), label) }
    }

    /** Resolves the hit's stream (shared launcher) and hands it to the shared player. */
    fun playVideo(hit: SearchHit.Video) {
        play(hit.watchUrl, hit.toMediaItem(AD_HOC_VIDEO_SOURCE))
    }

    /**
     * A song plays down EXACTLY the same path as a video, because that is what it is: a YouTube
     * video with music metadata. Anything else here would be a second playback route to keep in
     * step with the first.
     */
    fun playSong(hit: SearchHit.Song) {
        play(hit.watchUrl, hit.toMediaItem(AD_HOC_MUSIC_SOURCE))
    }

    fun playYours(hit: SearchHit.Yours) {
        Diag.log(
            "search",
            "dewidebug yours: play \"${hit.title}\" (${hit.playable.item.id.value}) from search, held in ${hit.places}",
        )
        play(hit.playable.item.id.value, hit.playable)
    }

    private fun play(watchUrl: HttpUrl, item: MediaItem) = play(
        watchUrl.value,
        PlayableItem(item, PlayHandle.Video(watchUrl))
    )

    private fun play(key: String, playable: PlayableItem) {
        viewModelScope.launch {
            resolving.value = key
            queue.playNow(playable)
            resolving.value = null
        }
    }

    /**
     * Adds a torrent to the home server and queues everything playable in it.
     *
     * A season pack becomes one queue item per episode, which is why this is `playAll` with a
     * group rather than `playNow` with one thing — the queue then shows a header for the release
     * and can remove the whole season as a unit, exactly as it already does for a playlist.
     *
     * Preparing is the slow part (the server has to reach the swarm and read the metadata), so
     * the UI is told it is working rather than left silent for several seconds.
     */
    fun downloadTorrent(hit: SearchHit.Torrent) {
        val server = torrents?.server ?: return
        val episodes = episodeDownloads ?: return
        viewModelScope.launch {
            resolving.value = hit.title
            val (prepared, items) = prepareTracked(server, hit)
            resolving.value = null
            if (items.isEmpty()) {
                Diag.warn("search", "\"${hit.title}\" had nothing to download in it")
                return@launch
            }
            Diag.log("search", "offering ${items.size} file(s) of \"${hit.title}\" to download")
            val poster = items.takeIf { all -> all.any { it.item.thumbnailUrl == null } }?.let {
                viewModelScope.async { TorrentPlayables.posterFor(server, prepared!!, kindOf(hit)) }
            }
            episodes.ask(prepared!!.name, items, TorrentPlayables.details(prepared!!), poster)
        }
    }

    private suspend fun prepareTracked(
        server: HomeTorrentServer,
        hit: SearchHit.Torrent,
    ): Pair<PreparedTorrent?, List<PlayableItem>> {
        var prepared: PreparedTorrent? = null
        var items: List<PlayableItem> = emptyList()
        operations.tracking("torrent:${hit.link.hashCode()}", OperationKind.PREPARE_TORRENT, hit.title) {
            prepared = server.prepare(hit.link)?.also {
                torrents?.subtitles?.remember(it)
                torrents?.seen?.remember(it)
            }
            items = prepared?.let { TorrentPlayables.queueItems(server, it, kindOf(hit), hit.artworkUrl) }.orEmpty()
            val warning = prepared?.let { TorrentTrust.filesWarning(it.files) }
            warning?.let { Diag.warn("search", "\"${hit.title}\": $it") }
            if (items.isEmpty()) OperationEnd.Nothing else OperationEnd.Done(items.size, note = warning)
        }
        return prepared to items
    }

    private fun kindOf(hit: SearchHit.Torrent) = when (hit.category) {
        TorrentCategory.AUDIOBOOKS -> MediaContentKind.AUDIOBOOK
        TorrentCategory.ANY -> MediaContentKind.STANDARD
    }

    fun playTorrent(hit: SearchHit.Torrent) {
        val server = torrents?.server ?: return
        viewModelScope.launch {
            val placement = if (placementChooser == null) {
                PlayPlacement.NOW
            } else {
                placementChooser.pick("torrent search hit", hit.title) ?: return@launch
            }
            resolving.value = hit.title
            val (prepared, items) = prepareTracked(server, hit)
            if (items.isEmpty()) {
                Diag.warn("search", "\"${hit.title}\" had nothing playable in it")
                resolving.value = null
                return@launch
            }
            Diag.log("search", "queueing ${items.size} item(s) from \"${hit.title}\"")
            // Start the audio remux for what is about to play, without waiting for it. The
            // first HLS segment takes ~25s while ffmpeg waits on the swarm, so if this is left
            // until Listen is pressed it is 25 seconds of spinner; started here it overlaps the
            // queueing and the video that plays first.
            val states = torrents?.playStates?.invoke().orEmpty()
            val startAt = whereToResume(items.map { it.item.id }, states)
            val first = items.indexOfFirst { it.item.id == startAt }
            val playable = TorrentEpisodes.playableInOrder(prepared!!.files)
            (playable.getOrNull(first) ?: playable.firstOrNull())?.let { file ->
                launch { server.warmVideo(prepared, file) }
                if (pictureOfFileName(file.name) != Picture.NO) {
                    launch { server.warmAudio(server.audioStream(prepared, file)) }
                } else {
                    Diag.log("search", "\"${file.name}\" is already audio: no separate audio stream to warm")
                }
            }
            Diag.log(
                "search",
                "\"${hit.title}\": starting at file ${first + 1} of ${items.size} " +
                    "(\"${items.getOrNull(first)?.item?.title}\") — " +
                    "${items.count { states[it.item.id]?.isPlayed == true }} watched, " +
                    "${items.count { states[it.item.id] is PlayState.InProgress }} started",
            )
            queue.placeFromHere(
                placement,
                RunFromRow(items, startAt, QueueGroup(id = prepared.hash, title = prepared.name)),
                "torrent search hit",
            )
            resolving.value = null
        }
    }

    /**
     * Fetches the next page of video results and appends it.
     *
     * Podcasts have no equivalent: the directory answers in one shot, which its source
     * states by returning a final page — so there is simply never a token to follow.
     */
    fun loadMoreVideos() {
        val live = loaded ?: return
        val query = activeQuery ?: return
        val current = live.value
        if (current.loadingMore) return
        val token = current.videos.itemsOrNull?.next ?: return
        live.update { it.copy(loadingMore = true, nextPageFailed = false) }
        viewModelScope.launch {
            val outcome = plannedSources.videos.search(query, RESULTS_PER_SECTION, token)
            // Re-read: a new query may have landed while this page was in flight, and
            // appending page two of the old search to it would be worse than dropping it.
            if (activeQuery != query || loaded !== live) return@launch
            when (outcome) {
                is SearchOutcome.Success -> {
                    var total = 0
                    var more = false
                    live.update { latest ->
                        val onScreen = latest.videos.itemsOrNull ?: return@update latest.copy(loadingMore = false)
                        val grown = onScreen.append(outcome.page.videosOnly()) { it.watchUrl.value }
                        total = grown.items.size
                        more = grown.hasMore
                        latest.copy(videos = SearchSection.Found(grown), loadingMore = false)
                    }
                    Diag.log(
                        "search",
                        "dewidebug next page -> ${outcome.page.items.size} returned, $total total (more=$more)",
                    )
                }
                is SearchOutcome.Failure -> {
                    Diag.warn("search", "next page failed, try again offered: ${outcome.detail}")
                    live.update { it.copy(loadingMore = false, nextPageFailed = true) }
                }
            }
        }
    }

    private fun Page<SearchHit>.videosOnly(): Page<SearchHit.Video> =
        Page(items.filterIsInstance<SearchHit.Video>(), next)

    private inline fun <reified T : SearchHit> Page<SearchHit>.only(): Page<T> = Page(items.filterIsInstance<T>(), next)

    /**
     * Shows more of one music shelf: the rest of the page already fetched first, then the next page.
     */
    fun moreMusic(shelf: MusicShelf) {
        val live = loaded ?: return
        val current = live.value
        val page = current.page(shelf) ?: return
        val shown = current.shown(shelf)
        if (shown < page.items.size) {
            Diag.log(
                "search",
                "more ${shelf.name.lowercase()}: showing ${minOf(
                    page.items.size,
                    shown + RESULTS_PER_SECTION
                )} of ${page.items.size} fetched"
            )
            live.update { it.copy(musicShown = it.musicShown + (shelf to it.shown(shelf) + RESULTS_PER_SECTION)) }
            return
        }
        val token = page.next ?: return
        val query = activeQuery ?: return
        if (current.loadingMore) return
        live.update { it.copy(loadingMore = true, moreFailed = null) }
        viewModelScope.launch {
            val outcome = plannedSources.of(shelf).search(query, MUSIC_PAGE, token)
            if (activeQuery != query || loaded !== live) return@launch
            when (outcome) {
                is SearchOutcome.Success -> {
                    live.update { it.withMore(shelf, outcome.page) }
                    Diag.log(
                        "search",
                        "dewidebug more ${shelf.name.lowercase()} -> ${outcome.page.items.size} returned, " +
                            "${live.value.page(shelf)?.items?.size} in all (more=${outcome.page.hasMore})",
                    )
                }
                is SearchOutcome.Failure -> {
                    live.update { it.copy(loadingMore = false, moreFailed = shelf) }
                    Diag.warn(
                        "search",
                        "more ${shelf.name.lowercase()} failed, try again offered: ${outcome.detail}",
                    )
                }
            }
        }
    }

    private fun SearchSources.of(shelf: MusicShelf): SearchSource = when (shelf) {
        MusicShelf.SONGS -> music
        MusicShelf.ALBUMS -> albums
        MusicShelf.ARTISTS -> artists
    }

    private fun Results.Loaded.withMore(shelf: MusicShelf, more: Page<SearchHit>): Results.Loaded {
        val shown = musicShown + (shelf to shown(shelf) + RESULTS_PER_SECTION)
        fun <T : SearchHit> SearchSection<Page<T>>.grown(extra: Page<T>): SearchSection<Page<T>> =
            itemsOrNull?.let { SearchSection.Found(it.append(extra) { hit -> hit.key() }) } ?: this
        return when (shelf) {
            MusicShelf.SONGS -> copy(songs = songs.grown(more.only()), musicShown = shown, loadingMore = false)
            MusicShelf.ALBUMS -> copy(albums = albums.grown(more.only()), musicShown = shown, loadingMore = false)
            MusicShelf.ARTISTS -> copy(artists = artists.grown(more.only()), musicShown = shown, loadingMore = false)
        }
    }

    private fun SearchHit.key(): String = when (this) {
        is SearchHit.Song -> song.videoId
        is SearchHit.Album -> ref.browseId
        is SearchHit.Artist -> ref.browseId
        else -> title
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L
        private const val RESULTS_PER_SECTION = 8
        private const val TORRENT_RESULTS = 40
        private const val BOOK_RESULTS = 40
        private const val YOURS_RESULTS = 200
        private const val BBC_RESULTS = 25

        /** A music search answers about 20 a page; a shelf keeps the lot and shows [RESULTS_PER_SECTION] at a time. */
        private const val MUSIC_PAGE = 25
        private const val DEBOUNCE_MILLIS = 300L

        /**
         * How long one section may take before it is reported as not having answered.
         *
         * Generous, because a slow answer is still worth having and the other sections are already
         * on screen by then — this is only to stop a section spinning for ever. The home server is
         * reachable only at home or on the VPN, and off it the request does not fail fast, it hangs.
         */
        internal const val SECTION_TIMEOUT_MILLIS = 20_000L
        private const val MIN_QUERY_LENGTH = 2

        /** Ad-hoc plays from search don't belong to a subscribed source yet. */
        /** Shared with the search row, which builds the same MediaItem for its actions. */
        internal val AD_HOC_VIDEO_SOURCE = SourceId("search:ad-hoc-video")

        /**
         * Its own source id, so history and play-state can tell a song apart from a video of the
         * same thing. They ARE the same YouTube id, so the item id still matches — this only names
         * where it came from.
         */
        internal val AD_HOC_MUSIC_SOURCE = SourceId("search:ad-hoc-song")

        fun factory(
            container: AppContainer,
            scope: SearchScope = SearchScope.EVERYTHING,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SearchViewModel(
                    sources = SearchSources(
                        podcasts = container.podcastSearchSource,
                        videos = container.videoSearchSource,
                        music = container.musicSearchSource,
                        albums = container.musicAlbumSearchSource,
                        artists = container.musicArtistSearchSource,
                        books = container.audiobookSearchSource,
                        yours = container.yoursSearchSource,
                        bbc = container.bbcSearchSource,
                    ),
                    torrents = TorrentServices.from(container),
                    podcastRepository = container.podcastRepository,
                    queue = container.playbackQueue,
                    history = container.searchHistoryStore,
                    scope = scope,
                    onSearched = { container.statsLog.use(UseKind.SEARCH, it.name) },
                    episodeDownloads = container.episodeDownloads,
                    operations = container.operations,
                    books = container.bookPlayer,
                    placementChooser = container.placementChooser,
                )
            }
        }
    }
}

private class SearchRun(
    private val query: SearchQuery,
    private val state: MutableStateFlow<SearchViewModel.Results.Loaded>,
) {
    private val startedAt = System.currentTimeMillis()

    /**
     * One source, timed and logged, updating only its own slot.
     *
     * Bounded because a section that spins forever is worse than one that says it failed: the
     * home server is only reachable at home or on the VPN, and off it the request does not fail
     * fast, it hangs.
     */
    suspend fun <T> section(
        name: String,
        updates: () -> Flow<SearchOutcome>,
        into: (SearchViewModel.Results.Loaded, SearchSection<T>) -> SearchViewModel.Results.Loaded,
        select: (SearchOutcome.Success) -> T,
    ) = coroutineScope {
        fun publish(result: SearchSection<T>) {
            val took = System.currentTimeMillis() - startedAt
            // Per section and with its own timing, because "search was slow" could never say WHICH
            // source was slow — the one question that mattered, and the reason this exists at all.
            Diag.log("search", "search (${query.value.length} chars) $name after ${took}ms -> ${result.describe()}")
            state.update { into(it, result) }
        }
        var answered = false
        val collecting = launch {
            updates().collect { outcome ->
                answered = true
                publish(outcome.asSection(select))
            }
        }
        val watchdog = launch {
            delay(SearchViewModel.SECTION_TIMEOUT_MILLIS)
            if (!answered) {
                collecting.cancel()
                publish(
                    SearchSection.Failed(
                        "it did not answer within ${SearchViewModel.SECTION_TIMEOUT_MILLIS}ms",
                        slow = true
                    )
                )
            }
        }
        collecting.join()
        watchdog.cancel()
    }
}

/** A section in one phrase, for the trail: what it is and how much it found. */
private fun SearchSection<*>.describe(): String = when (this) {
    is SearchSection.Found -> when (val found = items) {
        is Page<*> -> "${found.items.size} (more=${found.hasMore})"
        is Collection<*> -> "${found.size}"
        else -> "found"
    } + (if (stillWaitingFor.isEmpty()) "" else ", still waiting for $stillWaitingFor") +
        if (notes.isEmpty()) "" else ", notes $notes"
    is SearchSection.Failed -> "FAILED: $detail"
    SearchSection.Searching -> "still searching"
    SearchSection.Absent -> "absent"
}
