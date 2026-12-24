package com.dewijones92.totum.ui.channel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.innertube.playlists.Playlist
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.shuffle.ShuffleTarget
import com.dewijones92.totum.shuffle.singleSourceKey
import com.dewijones92.totum.ui.channel.ChannelViewModel.TabState
import com.dewijones92.totum.ui.common.FilterField
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.HoldingLines
import com.dewijones92.totum.ui.common.InboxToggle
import com.dewijones92.totum.ui.common.KeepWhenSettled
import com.dewijones92.totum.ui.common.KeepsEachPlace
import com.dewijones92.totum.ui.common.ListFilter
import com.dewijones92.totum.ui.common.ListMessage
import com.dewijones92.totum.ui.common.ListShape
import com.dewijones92.totum.ui.common.LoadMoreUnlessFiltered
import com.dewijones92.totum.ui.common.LoadingMoreFooter
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.MediaListSkeleton
import com.dewijones92.totum.ui.common.MediaThumbnail
import com.dewijones92.totum.ui.common.RecentSearchChips
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.ShapeControl
import com.dewijones92.totum.ui.common.ShownOn
import com.dewijones92.totum.ui.common.ShuffleAllAction
import com.dewijones92.totum.ui.common.SourceHeader
import com.dewijones92.totum.ui.common.SpoilerShieldToggle
import com.dewijones92.totum.ui.common.filter
import com.dewijones92.totum.ui.common.filterOutcome
import com.dewijones92.totum.ui.common.rememberChooseDownload
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rememberListShape
import com.dewijones92.totum.ui.common.rememberRecentSearches
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.common.shapedBy
import com.dewijones92.totum.ui.group.GroupPicker
import com.dewijones92.totum.ui.channel.ChannelViewModel.Tab as ChannelTab

/**
 * A channel's page: tabbed Videos / Shorts / Playlists (via InnerTube, so videos
 * show their upload dates) plus a subscribe toggle. Shown as a full-screen layer
 * over the Videos tab; video rows are the same shared [MediaItemRow] used
 * everywhere, so playing and downloading behave identically to the feed.
 */
@Composable
fun ChannelScreen(
    container: AppContainer,
    source: MediaSource.VideoChannel,
    onBack: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ChannelViewModel =
        viewModel(key = source.id.value, factory = ChannelViewModel.factory(container, source))
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val addToPlaylist = com.dewijones92.totum.ui.playlist.rememberPlaylistAdder(container)
    LaunchedEffect(viewModel) { viewModel.refreshOnEntry() }

    var showGroups by remember { mutableStateOf(false) }
    if (showGroups) {
        GroupPicker(
            sourceId = source.id,
            groups = state.groups,
            onToggle = viewModel::toggleGroup,
            onCreate = viewModel::createGroupWith,
            onRename = viewModel::renameGroup,
            onDelete = viewModel::deleteGroup,
            onDismiss = { showGroups = false },
        )
    }

    ChannelContent(
        state = state,
        headerAction = {
            InboxToggle(source, state.subscribed, state.channelId)
            SpoilerShieldToggle(source)
            ShuffleAllAction(
                container.shuffleAll,
                container.applicationScope,
                container.placementChooser,
                ShuffleTarget(singleSourceKey(source), source.title, listOf(source)),
            )
        },
        onBack = onBack,
        onOpenGroups = { showGroups = true },
        onToggleSubscribed = viewModel::toggleSubscribed,
        onSelectTab = viewModel::selectTab,
        onSearch = viewModel::search,
        onPlay = viewModel::play,
        onDownload = rememberChooseDownload(),
        onDeleteDownload = viewModel::deleteDownload,
        onAddToPlaylist = addToPlaylist,
        onOpenPlaylist = onOpenPlaylist,
        onLoadMore = viewModel::loadMore,
        modifier = modifier,
        sourceKey = source.id.value,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelTabs(tabs: List<ChannelTab>, selected: ChannelTab, onSelectTab: (ChannelTab) -> Unit) {
    SecondaryTabRow(selectedTabIndex = tabs.indexOf(selected).coerceAtLeast(0)) {
        tabs.forEach { tab ->
            Tab(
                selected = tab == selected,
                onClick = { onSelectTab(tab) },
                text = { Text(stringResource(tab.labelRes())) },
            )
        }
    }
}

@Composable
private fun rememberTabFilters(title: String, sourceKey: String): Map<String, ListFilter> =
    listOf("videos", "shorts", "live", "playlists").associateWith {
        rememberListFilter("channel $title $it", key = sourceKey)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelContent(
    state: ChannelViewModel.UiState,
    onBack: () -> Unit,
    onOpenGroups: () -> Unit,
    onToggleSubscribed: () -> Unit,
    onSelectTab: (ChannelTab) -> Unit,
    onSearch: (String) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onDownload: (MediaItem) -> Unit,
    onDeleteDownload: (MediaItem) -> Unit,
    onAddToPlaylist: (MediaItem) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    sourceKey: String = state.title,
    headerAction: @Composable () -> Unit = {},
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            val filters = rememberTabFilters(state.title, sourceKey)
            val videosFilter = filters.getValue("videos")
            val shortsFilter = filters.getValue("shorts")
            val liveFilter = filters.getValue("live")
            val playlistsFilter = filters.getValue("playlists")
            val shape = rememberListShape("channel $sourceKey")
            SourceHeader(
                title = state.title,
                subscribed = state.subscribed,
                onBack = onBack,
                onToggleSubscribed = onToggleSubscribed,
                onOpenGroups = onOpenGroups,
                pillar = MediaKind.VIDEO,
                artworkUrl = state.artworkUrl,
                actions = {
                    ChannelFilterToggle(state, videosFilter, shortsFilter, liveFilter, playlistsFilter)
                    if (state.tab in MEDIA_TABS) ShapeControl(shape)
                    headerAction()
                },
            )
            ChannelTabs(state.tabs, state.tab, onSelectTab)
            KeepsEachPlace("$sourceKey ${state.tab.name}") {
                when (state.tab) {
                    ChannelTab.VIDEOS, ChannelTab.SHORTS, ChannelTab.LIVE -> MediaItemTab(
                        when (state.tab) {
                            ChannelTab.SHORTS -> shortsFilter
                            ChannelTab.LIVE -> liveFilter
                            else -> videosFilter
                        },
                        when (state.tab) {
                            ChannelTab.SHORTS -> state.shorts
                            ChannelTab.LIVE -> state.live
                            else -> state.videos
                        },
                        state.downloadStates,
                        onPlay,
                        onDownload,
                        onDeleteDownload,
                        onAddToPlaylist,
                        onLoadMore,
                        place = "channel ${state.tab.name.lowercase()}", sourceKey = sourceKey, shape = shape,
                    )
                    ChannelTab.PLAYLISTS -> PlaylistTab(playlistsFilter, state.playlists, onOpenPlaylist, onLoadMore)
                    ChannelTab.SEARCH -> SearchTab(
                        state,
                        onSearch,
                        onPlay,
                        onDownload,
                        onDeleteDownload,
                        onAddToPlaylist,
                        onLoadMore,
                        sourceKey,
                    )
                }
            }
        }
    }
}

/** Searching within the channel: a field, then the same list every other tab renders. */
@Composable
private fun SearchTab(
    state: ChannelViewModel.UiState,
    onSearch: (String) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onDownload: (MediaItem) -> Unit,
    onDeleteDownload: (MediaItem) -> Unit,
    onAddToPlaylist: (MediaItem) -> Unit,
    onLoadMore: () -> Unit,
    sourceKey: String,
) {
    val recents = rememberRecentSearches("channel-search")
    KeepWhenSettled(
        recents,
        state.searchQuery,
        worthKeeping = state.searchResults.foundSomething,
        why = "${state.searchResults.items.size} found",
    )
    Column {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearch,
            singleLine = true,
            label = { Text(stringResource(R.string.channel_search_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { recents?.record(state.searchQuery, "the keyboard's search key") }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        )
        if (state.searchQuery.isEmpty()) RecentSearchChips(recents, onPick = onSearch)
        MediaItemTab(
            null,
            state.searchResults,
            state.downloadStates,
            onPlay,
            onDownload,
            onDeleteDownload,
            onAddToPlaylist,
            onLoadMore,
            place = "channel search", sourceKey = "$sourceKey/${state.searchQuery}",
        )
    }
}

@Composable
private fun ChannelFilterToggle(
    state: ChannelViewModel.UiState,
    videos: ListFilter,
    shorts: ListFilter,
    live: ListFilter,
    playlists: ListFilter,
) {
    when (state.tab) {
        ChannelTab.VIDEOS -> FilterToggle(videos, state.videos.items.size)
        ChannelTab.SHORTS -> FilterToggle(shorts, state.shorts.items.size)
        ChannelTab.LIVE -> FilterToggle(live, state.live.items.size)
        ChannelTab.PLAYLISTS -> FilterToggle(playlists, state.playlists.items.size)
        ChannelTab.SEARCH -> Unit
    }
}

private val MEDIA_TABS = setOf(ChannelTab.VIDEOS, ChannelTab.SHORTS, ChannelTab.LIVE)

private fun ChannelTab.labelRes(): Int = when (this) {
    ChannelTab.VIDEOS -> R.string.channel_tab_videos
    ChannelTab.SHORTS -> R.string.channel_tab_shorts
    ChannelTab.LIVE -> R.string.channel_tab_live
    ChannelTab.PLAYLISTS -> R.string.channel_tab_playlists
    ChannelTab.SEARCH -> R.string.channel_tab_search
}

@Composable
private fun MediaItemTab(
    listFilter: ListFilter?,
    tab: TabState<MediaItem>,
    downloadStates: Map<com.dewijones92.totum.domain.MediaItemId, DownloadState>,
    onPlay: (MediaItem) -> Unit,
    onDownload: (MediaItem) -> Unit,
    onDeleteDownload: (MediaItem) -> Unit,
    onAddToPlaylist: (MediaItem) -> Unit,
    onLoadMore: () -> Unit,
    place: String = "channel tab",
    sourceKey: String? = null,
    shape: ListShape? = null,
) {
    val listState = rememberLazyListState()
    val shaped = shape?.let { tab.items.shapedBy(it) { item -> item } } ?: tab.items
    val shown = listFilter?.filter(shaped, { it.searchableText }, pausesPaging = tab.canLoadMore) ?: shaped
    LoadMoreUnlessFiltered(listFilter, listState, tab.canLoadMore, shown.size, onLoadMore)
    when {
        tab.loading && tab.items.isEmpty() -> CenteredProgress()
        tab.error -> ListMessage(stringResource(R.string.feed_error))
        tab.loaded && tab.items.isEmpty() -> ListMessage(stringResource(R.string.feed_empty))
        else -> SelectableMediaList(place, tab.items, shown, { it }, key = sourceKey) {
            Column {
                RefreshingBar(tab.loading)
                listFilter?.let { FilterField(it, shown.size, tab.items.size, hosted = true) }
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    listFilter?.let { filterOutcome(it, shown.size, tab.items.size) }
                    items(shown, key = { it.id.value }) { video ->
                        MediaItemRow(
                            item = video,
                            subtitleLines = rowFacts(video, MediaKind.VIDEO),
                            downloadState = downloadStates[video.id] ?: DownloadState.NotDownloaded,
                            pillar = MediaKind.VIDEO,
                            onPlay = { onPlay(video) },
                            onDownload = { onDownload(video) },
                            onDeleteDownload = { onDeleteDownload(video) },
                            onAddToPlaylist = { onAddToPlaylist(video) },
                            onGoToSource = null,
                        )
                    }
                    if (tab.loadingMore) item { LoadingMoreFooter() }
                }
            }
        }
    }
}

@Composable
private fun PlaylistTab(
    listFilter: ListFilter,
    tab: TabState<Playlist>,
    onOpen: (Playlist) -> Unit,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()
    val shown = listFilter.filter(tab.items, { listOf(it.title) }, pausesPaging = tab.canLoadMore)
    LoadMoreUnlessFiltered(listFilter, listState, tab.canLoadMore, tab.items.size, onLoadMore)
    when {
        tab.loading && tab.items.isEmpty() -> CenteredProgress()
        tab.error -> ListMessage(stringResource(R.string.feed_error))
        tab.loaded && tab.items.isEmpty() -> ListMessage(stringResource(R.string.feed_empty))
        else -> Column {
            FilterField(listFilter, shown.size, tab.items.size, hosted = true)
            PlaylistRows(listState, listFilter, shown, tab, onOpen)
        }
    }
}

@Composable
private fun PlaylistRows(
    listState: androidx.compose.foundation.lazy.LazyListState,
    listFilter: ListFilter,
    shown: List<Playlist>,
    tab: TabState<Playlist>,
    onOpen: (Playlist) -> Unit,
) {
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        filterOutcome(listFilter, shown.size, tab.items.size)
        items(shown, key = { it.browseId }) { playlist ->
            PlaylistRow(playlist, onClick = { onOpen(playlist) })
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (tab.loadingMore) item { LoadingMoreFooter() }
    }
}

@Composable
private fun PlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        MediaThumbnail(
            url = playlist.thumbnailUrl,
            contentDescription = playlist.title,
            modifier = Modifier.size(width = 96.dp, height = 54.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.bodyLarge,
            )
            playlist.videoCountText?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HoldingLines(Pin.of(playlist), ShownOn.COLLECTION, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RefreshingBar(refreshing: Boolean) {
    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun CenteredProgress() {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        MediaListSkeleton()
    }
}
