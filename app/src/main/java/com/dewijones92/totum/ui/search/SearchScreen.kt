package com.dewijones92.totum.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.map
import com.dewijones92.totum.data.search.toSource
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.EmptyState
import com.dewijones92.totum.ui.common.FactEmoji
import com.dewijones92.totum.ui.common.FollowMark
import com.dewijones92.totum.ui.common.HoldingLines
import com.dewijones92.totum.ui.common.ListThenDetail
import com.dewijones92.totum.ui.common.LoadMoreOnScrollToEnd
import com.dewijones92.totum.ui.common.LocalOpenSource
import com.dewijones92.totum.ui.common.LocalRowFollowing
import com.dewijones92.totum.ui.common.MediaItemActions
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.MediaThumbnail
import com.dewijones92.totum.ui.common.RecentChips
import com.dewijones92.totum.ui.common.ScreenHeader
import com.dewijones92.totum.ui.common.SearchPill
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.ShownOn
import com.dewijones92.totum.ui.common.VideoChannelSaver
import com.dewijones92.totum.ui.common.mediaFacts
import com.dewijones92.totum.ui.common.rememberClearRecent
import com.dewijones92.totum.ui.common.rememberForgetRecent
import com.dewijones92.totum.ui.common.rememberMediaItemActions
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.common.toMediaItem
import com.dewijones92.totum.ui.library.JellyfinScreen
import com.dewijones92.totum.ui.search.SearchViewModel.Results
import com.dewijones92.totum.ui.search.SearchViewModel.UiState

@Composable
fun SearchScreen(
    container: AppContainer,
    modifier: Modifier = Modifier,
    scope: SearchScope = SearchScope.EVERYTHING,
    onBack: (() -> Unit)? = null,
    title: String = stringResource(R.string.destination_search),
    idle: (@Composable () -> Unit)? = null,
    initialRequest: SearchRequests.Request? = null,
    onRequestApplied: (Long) -> Unit = {},
) {
    val viewModel: SearchViewModel = viewModel(
        key = "search-${scope.name}",
        factory = SearchViewModel.factory(container, scope),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val actions = rememberMediaItemActions(container)
    val forgetHistory = rememberForgetRecent(viewModel::removeHistory, viewModel::restoreHistory)
    val clearHistory = rememberClearRecent(viewModel::clearHistory, viewModel::restoreHistory)
    // "Go to channel" needs somewhere to land, so Search hosts the channel page as an
    // overlay exactly as the Videos tab does.
    var browsingChannel by rememberSaveable(stateSaver = VideoChannelSaver) {
        mutableStateOf<MediaSource.VideoChannel?>(null)
    }
    var browsingSeries by rememberSaveable { mutableStateOf<String?>(null) }
    val progressOf = rememberTorrentProgress(viewModel)
    var appliedRequestId by rememberSaveable { mutableStateOf<Long?>(null) }
    ApplyExternalSearchRequest(
        request = initialRequest,
        viewModel = viewModel,
        appliedRequestId = appliedRequestId,
        onApplied = { id ->
            appliedRequestId = id
            onRequestApplied(id)
        },
    ) {
        browsingChannel = null
        browsingSeries = null
    }
    // Keyed on the applied request: the content below initialises its visible
    // query from the view model once, so a new external request recreates it
    // and the field shows the query that was actually searched for.
    key(appliedRequestId) {
        ListThenDetail(
            browsingSeries,
            listKey = "search results over a series",
            onBack = { browsingSeries = null },
            list = {
                ChannelSearchResults(
                    container = container,
                    viewModel = viewModel,
                    state = state,
                    browsingChannel = browsingChannel,
                    onChannelBack = { browsingChannel = null },
                    onChannelChosen = { browsingChannel = it },
                    onOpenSeries = { series ->
                        Diag.log("search", "dewidebug yours: open series \"${series.title}\" (${series.id})")
                        browsingSeries = series.id
                    },
                    onRemoveHistory = forgetHistory,
                    onClearHistory = clearHistory,
                    actions = actions,
                    progressOf = progressOf,
                    header = SearchHeader(
                        title,
                        onBack,
                        viewModel.lastQuery,
                        hint = stringResource(
                            if (scope == SearchScope.MUSIC) R.string.music_search_hint else R.string.search_hint
                        ),
                    ),
                    idle = idle,
                    modifier = modifier,
                )
            },
        ) { seriesId ->
            JellyfinScreen(container, onBack = { browsingSeries = null }, modifier = modifier, openAt = seriesId)
        }
    }
}

/**
 * The results list, with a channel page over it: "go to channel" needs
 * somewhere to land, so the channel page is hosted here exactly as the Videos
 * tab hosts it. Split out of [SearchScreen] to keep that composable readable.
 */
@Composable
private fun ChannelSearchResults(
    container: AppContainer,
    viewModel: SearchViewModel,
    state: UiState,
    browsingChannel: MediaSource.VideoChannel?,
    onChannelBack: () -> Unit,
    onChannelChosen: (MediaSource.VideoChannel) -> Unit,
    onOpenSeries: (SearchHit.YoursSeries) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    actions: MediaItemActions,
    progressOf: (SearchHit.Torrent) -> List<String>,
    header: SearchHeader,
    idle: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    val resources = LocalResources.current
    ListThenDetail(browsingChannel, listKey = "search results", onBack = onChannelBack, list = {
        TorrentMenuSheet(viewModel, container)
        CompositionLocalProvider(
            LocalTorrentProgress provides progressOf,
            LocalTorrentExtras provides rememberTorrentExtras(viewModel),
            LocalTorrentMenu provides viewModel::openTorrentMenu,
        ) {
            SearchContent(
                state = state,
                onSearch = viewModel::search,
                onQueryChange = viewModel::onQueryChange,
                onBackWithResultsGone = viewModel::searchAgain,
                onSubscribe = viewModel::subscribe,
                onPlayVideo = viewModel::playVideo,
                onPlaySong = viewModel::playSong,
                onPlayTorrent = viewModel::playTorrent,
                onDownloadTorrent = viewModel::downloadTorrent,
                onPlayYours = viewModel::playYours,
                onOpenSeries = onOpenSeries,
                onPlayBook = { book ->
                    viewModel.playBook(
                        book,
                        resources.getString(R.string.book_opening_strip, book.title)
                    )
                },
                onRemoveHistory = onRemoveHistory,
                onClearHistory = onClearHistory,
                actions = actions,
                more = SearchMore(videos = viewModel::loadMoreVideos, music = viewModel::moreMusic),
                onGoToChannel = { item ->
                    actions.goToSource(item) { source ->
                        (source as? MediaSource.VideoChannel)?.let(onChannelChosen)
                    }
                },
                modifier = modifier,
                header = header,
                idle = idle,
            )
        }
    }) { channel ->
        ChannelFromSearch(container, channel, onBack = onChannelBack, modifier)
    }
}

@Immutable
internal data class SearchHeader(
    val title: String,
    val onBack: (() -> Unit)?,
    val initialQuery: String = "",
    val hint: String? = null,
)

@Composable
internal fun SearchContent(
    state: UiState,
    onSearch: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onSubscribe: (SearchHit.Podcast) -> Unit,
    onPlayVideo: (SearchHit.Video) -> Unit,
    onPlaySong: (SearchHit.Song) -> Unit,
    onPlayTorrent: (SearchHit.Torrent) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    actions: MediaItemActions,
    onGoToChannel: (MediaItem) -> Unit,
    more: SearchMore,
    modifier: Modifier = Modifier,
    header: SearchHeader = SearchHeader(stringResource(R.string.destination_search), null),
    idle: (@Composable () -> Unit)? = null,
    onDownloadTorrent: (SearchHit.Torrent) -> Unit = {},
    onPlayBook: (SearchHit.Book) -> Unit = {},
    onPlayYours: (SearchHit.Yours) -> Unit = {},
    onOpenSeries: (SearchHit.YoursSeries) -> Unit = {},
    onBackWithResultsGone: (String) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf(header.initialQuery) }
    var submitted by rememberSaveable { mutableStateOf(header.initialQuery.trim()) }
    SearchAgainWhenTheResultsAreGone(state.results, query, onBackWithResultsGone)
    val submit: (String) -> Unit = {
        submitted = it.trim()
        onSearch(it)
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (header.onBack != null) {
            BackHeader(header.title, header.onBack)
        } else {
            ScreenHeader(header.title)
        }
        SearchField(
            query = query,
            onQueryChange = {
                query = it
                onQueryChange(it)
            },
            onSubmit = { submit(query) },
            hint = header.hint,
        )

        val runSearch: (String) -> Unit = { picked ->
            query = picked
            submit(picked)
        }
        when (val results = state.results) {
            Results.Idle -> idle?.invoke() ?: SearchIdle(state.history, runSearch, onRemoveHistory, onClearHistory)
            Results.Searching -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            is Results.Loaded -> ResultsList(
                results,
                state,
                onSubscribe,
                onPlayVideo,
                onPlaySong,
                onPlayTorrent,
                actions,
                onGoToChannel,
                more,
                submitted = submitted,
                onDownloadTorrent = onDownloadTorrent,
                onPlayBook = onPlayBook,
                onPlayYours = onPlayYours,
                onOpenSeries = onOpenSeries,
            )
        }
    }
}

/** The words are saved with the page and the results are not, so after Android ended the app only the words are back. */
@Composable
private fun SearchAgainWhenTheResultsAreGone(results: Results, query: String, searchAgain: (String) -> Unit) {
    var found by rememberSaveable { mutableStateOf("") }
    val foundNow = (results as? Results.Loaded)?.query
    LaunchedEffect(foundNow) { if (foundNow != null) found = foundNow }
    LaunchedEffect(Unit) {
        if (found.isNotEmpty() && query.trim() == found && results == Results.Idle) searchAgain(query)
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onSubmit: () -> Unit, hint: String? = null) {
    SearchPill(
        query = query,
        onQueryChange = onQueryChange,
        hint = hint ?: stringResource(R.string.search_hint),
        onSearchKey = onSubmit,
        trailingIcon = {
            FilledIconButton(
                onClick = onSubmit,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.padding(end = 4.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = stringResource(R.string.search_action)
                )
            }
        },
    )
}

/** Idle state: recent searches if any, otherwise the empty-state prompt. */
@Composable
private fun SearchIdle(
    history: List<String>,
    onSearch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (history.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.Search,
            headline = stringResource(R.string.search_empty_headline),
            supportingText = stringResource(R.string.search_empty_supporting),
        )
    } else {
        SearchHistory(history, onSearch, onRemove, onClear)
    }
}

/** Recent searches (idle state): tap to re-run, X to forget one, Clear all to wipe. */
@Composable
private fun SearchHistory(
    history: List<String>,
    onSearch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.search_recent),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClear) { Text(stringResource(R.string.search_clear_all)) }
        }
        RecentChips(history, onPick = onSearch, onRemove = onRemove, modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * A section heading with the emoji for the kind of thing under it.
 *
 * A search page is the one screen that mixes all three pillars, so the glyph says what a block IS
 * before you read its heading — and it is the same glyph the rows in that block wear.
 */
@Composable
internal fun labelled(emoji: String, titleRes: Int): String = "$emoji " + stringResource(titleRes)

private fun Results.Loaded.selectableItems(): List<MediaItem> =
    (
        yours.itemsOrNull.orEmpty().filterIsInstance<SearchHit.Yours>().map { it.playable.item } +
            songs.itemsOrNull?.items.orEmpty().take(shown(MusicShelf.SONGS)).map {
                it.toMediaItem(SearchViewModel.AD_HOC_MUSIC_SOURCE)
            } +
            videos.itemsOrNull?.items.orEmpty().map { it.toMediaItem(SearchViewModel.AD_HOC_VIDEO_SOURCE) }
        ).distinctBy { it.id }

@Composable
private fun ResultsList(
    results: Results.Loaded,
    state: UiState,
    onSubscribe: (SearchHit.Podcast) -> Unit,
    onPlayVideo: (SearchHit.Video) -> Unit,
    onPlaySong: (SearchHit.Song) -> Unit,
    onPlayTorrent: (SearchHit.Torrent) -> Unit,
    actions: MediaItemActions,
    onGoToChannel: (MediaItem) -> Unit,
    more: SearchMore,
    modifier: Modifier = Modifier,
    submitted: String = "",
    onDownloadTorrent: (SearchHit.Torrent) -> Unit = {},
    onPlayBook: (SearchHit.Book) -> Unit = {},
    onPlayYours: (SearchHit.Yours) -> Unit = {},
    onOpenSeries: (SearchHit.YoursSeries) -> Unit = {},
) {
    val rows = SearchRowActions(
        onSubscribe,
        onPlayVideo,
        onPlaySong,
        onPlayTorrent,
        onDownloadTorrent,
        onPlayBook,
        onPlayYours,
        onOpenSeries,
        actions,
        onGoToChannel,
        more,
    )
    val query = results.query
    val tabs = remember(results) { searchTabsFor(results) }
    var chosen by rememberSaveable { mutableStateOf<SearchTab?>(null) }
    val selected = chosen?.takeIf { pick -> tabs.any { it.tab == pick } } ?: defaultSearchTab(tabs)
    val summary = tabs.joinToString(" ") { it.describe() }
    LaunchedEffect(summary) {
        Diag.log("search", "tabs: $summary; showing ${selected?.name} (chosen=${chosen?.name ?: "nothing yet"})")
    }
    val listStates = SearchTab.entries.associateWith { rememberLazyListState() }
    val shelf = rememberTorrentShelf(query)
    val bookShelf = rememberTorrentShelf("books:$query")
    // The same scroll trigger the account feeds and channel tabs use.
    val shownVideos = results.videos.itemsOrNull?.items?.size ?: 0
    LoadMoreOnScrollToEnd(
        listStates.getValue(SearchTab.VIDEOS),
        selected == SearchTab.VIDEOS && results.canLoadMore && !results.loadingMore,
        shownVideos,
        more.videos,
    )
    val selectable = remember(results) { results.selectableItems() }
    Column(modifier.fillMaxSize()) {
        if (selected != null) {
            SearchTabRow(tabs, selected, onSelect = { tab ->
                Diag.log("search", "tab ${selected.name} -> ${tab.name}")
                chosen = tab
            })
        }
        SelectableMediaList(
            "search",
            selectable,
            selectable,
            { it },
            Modifier.weight(1f).fillMaxWidth(),
            key = submitted,
        ) {
            LazyColumn(state = listStates.getValue(selected ?: SearchTab.VIDEOS), modifier = Modifier.fillMaxSize()) {
                val view = SearchTabView(results, state, rows, shelf, bookShelf)
                tabSections(selected, view)
                tabFooter(tabs.firstOrNull { it.tab == selected }, view)
            }
        }
    }
}

@Composable
internal fun PodcastHitRow(
    hit: SearchHit.Podcast,
    subscribed: Boolean,
    onSubscribe: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = LocalOpenSource.current?.let { open -> { open(hit.toSource()) } },
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = onOpen != null) { onOpen?.invoke() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        MediaThumbnail(
            url = hit.artworkUrl,
            contentDescription = hit.title,
            modifier = Modifier.size(HIT_THUMBNAIL_SIZE),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            HitTitles(hit.title, hit.subtitle)
            HoldingLines(
                Pin.of(hit.toSource()),
                ShownOn.COLLECTION,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val mark = LocalRowFollowing.current?.markForSource(hit.toSource(), subscribed)
        if (mark != null) {
            FollowMark(mark)
        } else {
            TextButton(onClick = onSubscribe, enabled = !subscribed) {
                Text(stringResource(if (subscribed) R.string.subscribed else R.string.subscribe))
            }
        }
    }
}

/**
 * A video search result, rendered by the **shared** [MediaItemRow] rather than a row of its
 * own. That is what gives search the long-press menu every other list has — go to channel,
 * add to queue, play next, peek — which it previously lacked entirely, and it keeps the
 * pillar/played/offline status consistent with the rest of the app.
 *
 * The download control is replaced via `trailing` by the resolving spinner: a search hit has
 * no resolved stream yet, so offering "download" here would promise something it can't do.
 */
@Composable
internal fun VideoHitRow(
    hit: SearchHit.Video,
    resolving: Boolean,
    onPlay: () -> Unit,
    actions: MediaItemActions,
    onGoToChannel: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = remember(hit) { hit.toMediaItem(SearchViewModel.AD_HOC_VIDEO_SOURCE) }
    MediaItemRow(
        item = item,
        // The hit is already a MediaItem here, so it reads through the one shared
        // formatter rather than assembling a second, subtly different subtitle.
        subtitleLines = rowFacts(item, MediaKind.VIDEO),
        pillar = MediaKind.VIDEO,
        onPlay = onPlay,
        onPlayNext = { actions.playNext(item) },
        onAddToQueue = { actions.addToQueue(item) },
        onAddToPlaylist = { actions.addToPlaylist(item) },
        onPeek = { actions.peek(item) },
        onGoToSource = { onGoToChannel(item) },
        trailing = { if (resolving) CircularProgressIndicator(modifier = Modifier.size(20.dp)) },
        modifier = modifier,
    )
}

/**
 * A song row.
 *
 * The SAME [MediaItemRow] every other list uses, so a song gets the long-press menu, the play
 * state, the offline indicator, its download actions and the same facts as in the Music tab
 * (artist, album, plays) — the rule the unified-row test guards.
 */
@Composable
internal fun SongHitRow(
    hit: SearchHit.Song,
    resolving: Boolean,
    onPlay: () -> Unit,
    actions: MediaItemActions,
    modifier: Modifier = Modifier,
) {
    val item = remember(hit) { hit.toMediaItem(SearchViewModel.AD_HOC_MUSIC_SOURCE) }
    MediaItemRow(
        item = item,
        subtitleLines = rowFacts(item, MediaKind.VIDEO),
        pillar = MediaKind.VIDEO,
        onPlay = onPlay,
        onPlayNext = { actions.playNext(item) },
        onAddToQueue = { actions.addToQueue(item) },
        onAddToPlaylist = { actions.addToPlaylist(item) },
        onPeek = { actions.peek(item) },
        trailing = { if (resolving) CircularProgressIndicator(modifier = Modifier.size(20.dp)) },
        modifier = modifier,
    )
}

/**
 * A podcast hit: the show, then the facts under it — through the same seam every row uses.
 *
 * It used to render two bare `Text`s of its own, which made this the one podcast surface outside
 * [mediaFacts]: its second line wore no 🏷️ label while the video hit one row below wore 📺, and it
 * had no dedup — so a self-published show whose iTunes `artistName` equals its `collectionName`
 * printed the identical name twice, stacked. Calling the seam fixes both at once, which is the
 * argument for the seam.
 */
@Composable
private fun HitTitles(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
        )
        // No date and no view count: the directory gives neither. `author` is the show's own name,
        // already the line above, so it is passed only for the comparison that drops a repeat —
        // and then removed BY ITS LABEL rather than by position. `.drop(1)` was positional on a
        // list whose first element is conditional: `mediaFacts` omits a blank author entirely, so
        // a blank title would have dropped the PUBLISHER instead. The safety lived three modules
        // away, in the directory source that nulls a blank collection name.
        mediaFacts(author = title, publisher = subtitle, dateText = null, authorEmoji = FactEmoji.PODCAST)
            .filterNot { it.startsWith(FactEmoji.PODCAST) }
            .forEach { fact ->
                Text(
                    text = fact,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
    }
}

// Search hits carry their source's natural artwork shape: podcast art is
// square, a video still is 16:9.
private val HIT_THUMBNAIL_SIZE = 56.dp

@Preview(showBackground = true)
@Composable
private fun SearchScreenPreview() {
    TotumTheme { SearchScreen(FakeAppContainer()) }
}
