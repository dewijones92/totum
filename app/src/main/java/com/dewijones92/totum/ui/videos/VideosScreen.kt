package com.dewijones92.totum.ui.videos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaFilter
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.ReelStart
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.domain.shortsReelFrom
import com.dewijones92.totum.shuffle.ShuffleTarget
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.channel.ChannelScreen
import com.dewijones92.totum.ui.common.EmptyState
import com.dewijones92.totum.ui.common.FilterField
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.ListMessage
import com.dewijones92.totum.ui.common.ListThenDetail
import com.dewijones92.totum.ui.common.LoadMoreUnlessFiltered
import com.dewijones92.totum.ui.common.MediaFilterChips
import com.dewijones92.totum.ui.common.MediaItemActions
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.MediaListSkeleton
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.common.PageBackHandler
import com.dewijones92.totum.ui.common.SHUFFLE_ALL_TAG
import com.dewijones92.totum.ui.common.ScreenHeader
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.ShowWhenAskedButton
import com.dewijones92.totum.ui.common.ShuffleAllAction
import com.dewijones92.totum.ui.common.TotumFab
import com.dewijones92.totum.ui.common.TrackPlace
import com.dewijones92.totum.ui.common.filter
import com.dewijones92.totum.ui.common.filterOutcome
import com.dewijones92.totum.ui.common.filteredByItems
import com.dewijones92.totum.ui.common.filteredByProgress
import com.dewijones92.totum.ui.common.listActions
import com.dewijones92.totum.ui.common.nextPageFooter
import com.dewijones92.totum.ui.common.rememberActionsInReach
import com.dewijones92.totum.ui.common.rememberChooseDownload
import com.dewijones92.totum.ui.common.rememberFeedGate
import com.dewijones92.totum.ui.common.rememberItemFilters
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rememberMediaItemActions
import com.dewijones92.totum.ui.common.rememberSortItem
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.notifications.NotificationsScreen
import com.dewijones92.totum.ui.notifications.NotificationsViewModel
import com.dewijones92.totum.ui.playlist.PlaylistScreen
import com.dewijones92.totum.ui.playlist.PlaylistsListScreen

@Composable
fun VideosScreen(
    container: AppContainer,
    modifier: Modifier = Modifier,
    onOpenShorts: (ReelStart) -> Unit = {},
) {
    val viewModel: VideosViewModel = viewModel(factory = VideosViewModel.factory(container))
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Overlays over the feed: a tapped channel chip, the playlists list (and a
    // tapped playlist), and the new-uploads notifications.
    val notificationsViewModel: NotificationsViewModel =
        viewModel(factory = NotificationsViewModel.factory(container))
    val nav = rememberSaveable(saver = VideosNav.Saver) { VideosNav() }
    // At screen level, so it reports even when the feed is empty — the inner tracker sits
    // inside the non-empty-feed composable and stays silent in exactly the case most likely
    // to be the bug (a restored scroll index applied to a list that has not arrived yet).
    val settings by container.appPreferences.settings.collectAsStateWithLifecycle()
    val feedGate = rememberFeedGate("videos", settings.feedHiddenUntilAsked)
    val feedHidden = feedGate.hidden(settings.feedHiddenUntilAsked)
    TrackPlace("videos-screen") {
        "${nav.describe()} videos=${state.videos.size} signedIn=${state.signedIn} feedHidden=$feedHidden"
    }
    val actions = rememberMediaItemActions(container)
    val switchMode = modeSwitch(actions)

    // The feed's own state — where it is scrolled, above all — is kept while an overlay is
    // up. An overlay REPLACES the feed rather than covering it, so without this the feed is
    // removed from composition and its LazyListState goes with it: "go to channel, press
    // back" put Dewi at the top of a list he was 76 rows into. The trail said so plainly —
    // left at scroll=76+70, came back at scroll=0+0 with all 83 items still there.
    val feedState = rememberSaveableStateHolder()
    // System back closes the overlay rather than the app. It was unhandled, so pressing back
    // on a channel page quit Totum outright — verified on the emulator before the fix.
    PageBackHandler(enabled = nav.overlayShowing) { nav.back() }
    when {
        nav.overlayShowing -> VideosOverlay(container, nav, notificationsViewModel, modifier)
        else -> feedState.SaveableStateProvider("feed") {
            VideosContent(
                state = state,
                filter = settings.mediaFilter,
                onSetFilter = container.appPreferences::setMediaFilter,
                newUploadsCount = notificationsViewModel.count.collectAsStateWithLifecycle().value,
                actions = actions,
                onSubscribe = viewModel::subscribe,
                onDialogClosed = viewModel::resetSubscribing,
                // A Short opens the reel; everything else plays as it always did. The reel is a
                // presentation over the SAME player and queue — see `shortsReelFrom` — so this is
                // a different look at one seam, not a second way to play something.
                onPlay = { item ->
                    if (item.contentKind == MediaContentKind.SHORT) {
                        onOpenShorts(shortsReelFrom(state.videos, item))
                    } else {
                        viewModel.play(item)
                    }
                },
                onDownload = rememberChooseDownload(),
                onDeleteDownload = viewModel::deleteDownload,
                onSelectFeed = viewModel::select,
                onChannelClick = { nav.channel = it },
                groupAction = { group, wide -> ShuffleGroup(container, group, wide) },
                onSwitchMode = switchMode,
                onGoToChannel = { item ->
                    actions.goToSource(item) { source ->
                        (source as? MediaSource.VideoChannel)?.let { nav.channel = it }
                    }
                },
                onOpenPlaylists = { nav.showPlaylists = true },
                onOpenShorts = { onOpenShorts(ReelStart.allShortsIn(state.videos)) },
                onOpenNotifications = { nav.showNotifications = true },
                onRefresh = viewModel::refresh,
                onSetSort = viewModel::setSort,
                onLoadMore = viewModel::loadMore,
                feedHidden = feedHidden,
                onShowFeed = rememberShowFeed(container, feedGate, viewModel),
                modifier = modifier,
            )
        }
    }
}

@Composable
internal fun ShuffleGroup(container: AppContainer, group: SourceGroup, wide: Boolean) {
    ShuffleAllAction(
        container.shuffleAll,
        container.applicationScope,
        container.placementChooser,
        ShuffleTarget("group:${group.id.value}", group.name, group.members),
        wide = wide,
        tag = if (wide) SHUFFLE_ALL_TAG else groupChipShuffleTag(group.id.value),
    )
}

/**
 * The row action that flips between listening and watching. It sets the **mode**, not
 * just this item, and says so — a row action quietly changing a global setting would
 * be baffling.
 */
private fun modeSwitch(actions: MediaItemActions): (MediaItem) -> Unit = { item ->
    actions.switchMode(
        item = item,
        toAudio = !actions.audioModeFor(item.id),
        audioOnMessage = "",
        videoOnMessage = "",
    )
}

/**
 * Which full-screen overlay the Videos tab is showing, if any. A holder rather than four
 * loose booleans: the states are mutually exclusive in practice, and naming the concept
 * keeps the screen's `when` readable as "an overlay, or the feed".
 */
/**
 * The overlays that sit over the feed. Order matters: a tapped playlist wins over the
 * playlists list that opened it, so backing out returns to the list rather than the feed.
 */
@Composable
private fun VideosOverlay(
    container: AppContainer,
    nav: VideosNav,
    notificationsViewModel: NotificationsViewModel,
    modifier: Modifier = Modifier,
) {
    val channel = nav.channel
    val under = when {
        nav.showPlaylists -> "videos playlists"
        nav.showNotifications -> "videos notifications"
        else -> "videos channel ${channel?.channelUrl?.value}"
    }
    ListThenDetail(nav.playlist, listKey = under, list = {
        when {
            nav.showPlaylists ->
                PlaylistsListScreen(
                    container,
                    onOpen = { nav.playlist = it },
                    onBack = { nav.showPlaylists = false },
                    modifier = modifier,
                )
            nav.showNotifications ->
                NotificationsScreen(
                    notificationsViewModel,
                    onBack = { nav.showNotifications = false },
                    modifier = modifier
                )
            channel != null ->
                ChannelScreen(
                    container,
                    channel,
                    onBack = { nav.channel = null },
                    onOpenPlaylist = { nav.playlist = it },
                    modifier = modifier,
                )
        }
    }) { playlist ->
        PlaylistScreen(container, playlist, onBack = { nav.playlist = null }, modifier = modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideosContent(
    state: VideosViewModel.UiState,
    newUploadsCount: Int,
    actions: MediaItemActions,
    onSubscribe: (String) -> Unit,
    onDialogClosed: () -> Unit,
    onPlay: (MediaItem) -> Unit,
    onDownload: (MediaItem) -> Unit,
    onDeleteDownload: (MediaItem) -> Unit,
    onSelectFeed: (FeedChoice?) -> Unit,
    onChannelClick: (MediaSource.VideoChannel) -> Unit,
    onSwitchMode: (MediaItem) -> Unit,
    onGoToChannel: (MediaItem) -> Unit,
    onOpenPlaylists: () -> Unit,
    onOpenShorts: () -> Unit,
    onOpenNotifications: () -> Unit,
    onRefresh: () -> Unit,
    onSetSort: (MediaSort) -> Unit,
    onLoadMore: () -> Unit,
    filter: MediaFilter,
    onSetFilter: (MediaFilter) -> Unit,
    modifier: Modifier = Modifier,
    feedHidden: Boolean = false,
    onShowFeed: (fetch: Boolean) -> Unit = {},
    groupAction: @Composable (SourceGroup, Boolean) -> Unit = { _, _ -> },
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            // Groups count as something to show. Signed out with no subscriptions, the
            // whole list was replaced by "nothing here yet" — including the groups Dewi
            // had made, which need no account and were the one thing still working.
            if (state.subscriptions.isEmpty() && !state.signedIn && state.groups.isEmpty()) {
                VideosEmpty()
            } else {
                ChannelsAndVideos(
                    state,
                    newUploadsCount,
                    onOpenNotifications,
                    actions,
                    onPlay,
                    onDownload,
                    onDeleteDownload,
                    onSelectFeed,
                    onChannelClick = onChannelClick,
                    onSwitchMode = onSwitchMode,
                    onGoToChannel = onGoToChannel,
                    onOpenPlaylists = onOpenPlaylists,
                    onOpenShorts = onOpenShorts,
                    onSetSort = onSetSort,
                    onLoadMore = onLoadMore,
                    filter = filter,
                    onSetFilter = onSetFilter,
                    feedHidden = feedHidden,
                    onShowFeed = onShowFeed,
                    groupAction = groupAction,
                )
            }
        }

        TotumFab(
            onClick = { showAddDialog = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add_channel))
        }

        if (showAddDialog) {
            AddChannelDialog(
                subscribing = state.subscribing,
                onSubscribe = onSubscribe,
                onDismiss = {
                    showAddDialog = false
                    onDialogClosed()
                },
            )
        }
    }
}

@Composable
private fun VideosEmpty() {
    Column {
        ScreenHeader(stringResource(R.string.destination_videos))
        EmptyState(
            icon = Icons.Outlined.SmartDisplay,
            headline = stringResource(R.string.videos_empty_headline),
            supportingText = stringResource(R.string.videos_empty_supporting),
            modifier = Modifier.padding(bottom = 88.dp),
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun VideosHeader(
    state: VideosViewModel.UiState,
    newUploadsCount: Int,
    onOpenNotifications: () -> Unit,
    onSetSort: (MediaSort) -> Unit,
    itemFilters: MutableState<ItemFilters>,
    filterToggle: @Composable () -> Unit,
) {
    val sort = rememberSortItem(
        options = MediaSort.offered(addedKnown = false),
        current = state.sort,
        label = { it.labelRes },
        onSelect = onSetSort,
        filters = itemFilters.value,
        onFilters = { itemFilters.value = it },
    )
    ScreenHeader(title = feedTitle(state.selected), more = listOf(sort)) {
        filterToggle()
        if (state.signedIn) NotificationsBell(newUploadsCount, onOpenNotifications)
    }
}

@Composable
private fun NotificationsBell(count: Int, onClick: () -> Unit) {
    BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
        IconButton(onClick = onClick) {
            Icon(Icons.Outlined.Notifications, contentDescription = stringResource(R.string.notifications_title))
        }
    }
}

@Composable
private fun ChannelsAndVideos(
    state: VideosViewModel.UiState,
    newUploadsCount: Int,
    onOpenNotifications: () -> Unit,
    actions: MediaItemActions,
    onPlay: (MediaItem) -> Unit,
    onDownload: (MediaItem) -> Unit,
    onDeleteDownload: (MediaItem) -> Unit,
    onSelectFeed: (FeedChoice?) -> Unit,
    onChannelClick: (MediaSource.VideoChannel) -> Unit,
    onSwitchMode: (MediaItem) -> Unit,
    onGoToChannel: (MediaItem) -> Unit,
    onOpenPlaylists: () -> Unit,
    onOpenShorts: () -> Unit,
    onSetSort: (MediaSort) -> Unit,
    onLoadMore: () -> Unit,
    filter: MediaFilter,
    onSetFilter: (MediaFilter) -> Unit,
    modifier: Modifier = Modifier,
    feedHidden: Boolean = false,
    onShowFeed: (fetch: Boolean) -> Unit = {},
    groupAction: @Composable (SourceGroup, Boolean) -> Unit = { _, _ -> },
) {
    val listState = rememberLazyListState()
    val reach = rememberActionsInReach(listState)
    // The item count belongs in the trail as much as the offset: a restored scroll index
    // cannot survive being applied to an empty list, so "scroll=40 videos=0" and
    // "scroll=0 videos=40" are different bugs that look identical without it.
    val listFilter = rememberListFilter("videos")
    TrackPlace("videos") { videosPlace(state, listState, listFilter) }
    // The SHOWN count, not state.videos.size: with a filter on, a page of arriving videos
    // can add nothing visible, and paging on the raw count never notices.
    val itemFilters = rememberItemFilters("videos")
    val unwatchedFiltered = state.videos.filteredByProgress(filter).filteredByItems(itemFilters.value) { it }
    val shown = listFilter.filter(unwatchedFiltered, { it.searchableText }, pausesPaging = state.canLoadMore)
    LoadMoreUnlessFiltered(
        listFilter,
        listState,
        state.canLoadMore && !state.loadingMore && !feedHidden,
        shown.size,
        onLoadMore,
    )
    ReportRowsMovingOnScreen("videos", listState, shown)
    SelectableMediaList(
        "videos",
        state.videos,
        shown,
        { it },
        modifier.fillMaxSize(),
        key = state.selected?.cacheKey()
    ) {
        Column(Modifier.fillMaxSize()) {
            VideosHeader(state, newUploadsCount, onOpenNotifications, onSetSort, itemFilters) {
                if (!feedHidden) FilterToggle(listFilter, unwatchedFiltered.size)
            }
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                listActions(reach) {
                    FeedHeader(state, onChannelClick, showChannels = !feedHidden, groupAction = groupAction) {
                        FeedSelector(state, onSelectFeed, onOpenPlaylists, onOpenShorts) { groupAction(it, false) }
                    }
                    if (!state.hasAStandIn(feedHidden)) {
                        MediaFilterChips(selected = filter, onSelect = onSetFilter)
                        FilterField(listFilter, shown.size, unwatchedFiltered.size, hosted = true)
                    }
                }
                if (!feedStandIn(state, feedHidden, onShowFeed)) {
                    filterOutcome(listFilter, shown.size, unwatchedFiltered.size) {
                        ListMessage(stringResource(R.string.filter_hides_everything))
                    }
                    items(shown, key = { it.id.value }) { video ->
                        MediaItemRow(
                            item = video,
                            subtitleLines = rowFacts(video, MediaKind.VIDEO),
                            downloadState = state.downloadStates[video.id] ?: DownloadState.NotDownloaded,
                            pillar = MediaKind.VIDEO,
                            onPlay = { onPlay(video) },
                            onDownload = { onDownload(video) },
                            onDeleteDownload = { onDeleteDownload(video) },
                            onPlayNext = { actions.playNext(video) },
                            onAddToQueue = { actions.addToQueue(video) },
                            onAddToPlaylist = { actions.addToPlaylist(video) },
                            onPeek = { actions.peek(video) },
                            onSwitchMode = { onSwitchMode(video) },
                            onGoToSource = { onGoToChannel(video) },
                        )
                    }
                    nextPageFooter(state.loadingMore, state.nextPageFailed, onLoadMore)
                }
            }
        }
    }
}

/** Whether [feedStandIn] shows something in the place of the rows. */
private fun VideosViewModel.UiState.hasAStandIn(feedHidden: Boolean): Boolean =
    feedHidden || feedError || videos.isEmpty()

private fun LazyListScope.feedStandIn(
    state: VideosViewModel.UiState,
    feedHidden: Boolean,
    onShowFeed: (fetch: Boolean) -> Unit,
): Boolean {
    when {
        feedHidden -> item {
            ShowWhenAskedButton(
                label = stringResource(R.string.feed_show),
                note = stringResource(R.string.feed_hidden_note),
                onShow = { onShowFeed(false) },
                fetchLabel = stringResource(R.string.feed_show_and_fetch),
                onShowAndFetch = { onShowFeed(true) },
            )
        }
        // Skeletons only when there is genuinely NOTHING to show. Cached items arrive
        // while `feedLoading` is still true — that is the whole point of them — and this
        // branch was hiding them behind placeholders: the log said 45 items and the screen
        // said loading, which is exactly what a screenshot caught on 2026-07-31. The
        // global BusyBar and pull-to-refresh still say work is in flight.
        state.feedLoading && state.videos.isEmpty() -> item { FeedLoading() }
        state.feedError -> item { ListMessage(stringResource(R.string.feed_error)) }
        state.videos.isEmpty() -> item { ListMessage(stringResource(R.string.feed_empty)) }
        else -> return false
    }
    return true
}

@Composable
private fun FeedLoading() {
    // A skeleton rather than a spinner: it says what is coming and roughly how much, so the
    // screen reads as filling in rather than blocked, and nothing jumps when content lands.
    MediaListSkeleton()
}

@Preview(showBackground = true)
@Composable
private fun VideosContentPreview() {
    TotumTheme {
        VideosContent(
            state = VideosViewModel.UiState(),
            actions = rememberMediaItemActions(com.dewijones92.totum.di.fake.FakeAppContainer()),
            onSubscribe = {},
            onDialogClosed = {},
            onPlay = {},
            onDownload = {},
            onDeleteDownload = {},
            onSelectFeed = {},
            newUploadsCount = 0,
            onChannelClick = {},
            onSwitchMode = {},
            onGoToChannel = {},
            onOpenPlaylists = {},
            onOpenShorts = {},
            onOpenNotifications = {},
            onRefresh = {},
            onSetSort = {},
            onLoadMore = {},
            filter = MediaFilter.ALL,
            onSetFilter = {},
        )
    }
}
