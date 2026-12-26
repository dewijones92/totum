package com.dewijones92.totum.ui.playlist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.data.playlist.addAll
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.phonemedia.PlaylistLanding
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.BulkAction
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.FilterableList
import com.dewijones92.totum.ui.common.ListFilter
import com.dewijones92.totum.ui.common.LoadMoreUnlessFiltered
import com.dewijones92.totum.ui.common.LocalOpenSearch
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.OfflineLine
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.ShapeControl
import com.dewijones92.totum.ui.common.downloadAllButton
import com.dewijones92.totum.ui.common.nextPageFooter
import com.dewijones92.totum.ui.common.rememberChooseDownload
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rememberListShape
import com.dewijones92.totum.ui.common.rememberSelection
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.common.shapedBy
import com.dewijones92.totum.ui.library.rememberAddFilesLauncher
import com.dewijones92.totum.ui.music.MusicButton
import com.dewijones92.totum.ui.music.MusicButtons

/** One local playlist: Play all, play from an item, remove items, rename/delete. */
@Composable
fun LocalPlaylistDetailScreen(
    container: AppContainer,
    id: PlaylistId,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: LocalPlaylistDetailViewModel =
        viewModel(key = id.value, factory = LocalPlaylistDetailViewModel.factory(container, id))
    val name by viewModel.name.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf(false) }
    val listFilter = rememberListFilter("local-playlist")
    val shape = rememberListShape("local-playlist")
    OfferUndoOfRemovals(viewModel, id)
    val deletePlaylist = rememberDeletePlaylistsWithUndo(viewModel.playlistRemovals)

    Surface(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            DetailHeader(
                name = name,
                onBack = onBack,
                onRename = { renaming = true },
                onDelete = {
                    viewModel.delete(deletePlaylist)
                    onBack()
                },
                fixed = viewModel.isStarred,
                filterToggle = {
                    ShapeControl(shape)
                    FilterToggle(listFilter, items.size)
                },
            )
            if (!viewModel.isStarred) {
                val landing = remember(id, name) {
                    PlaylistLanding(name) { added -> container.localPlaylistStore.addAll(id, name, added) }
                }
                val addFiles = rememberAddFilesLauncher(container, landing)
                TextButton(onClick = addFiles, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.phone_add_files))
                }
            }
            PlaylistBody(
                items.shapedBy(shape) { it.item },
                downloadStates,
                viewModel,
                listFilter,
                container,
            )
        }
    }

    if (renaming) {
        NamePlaylistDialog(
            title = stringResource(R.string.playlist_rename),
            initial = name,
            onConfirm = {
                viewModel.rename(it)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
}

@Composable
private fun PlaylistBody(
    items: List<PlayableItem>,
    downloadStates: Map<com.dewijones92.totum.domain.MediaItemId, DownloadState>,
    viewModel: LocalPlaylistDetailViewModel,
    listFilter: ListFilter,
    container: AppContainer,
) {
    val chooser = container.placementChooser
    val chooseDownload = rememberChooseDownload()
    val selection = rememberSelection("local-playlist")
    if (items.isEmpty()) {
        EmptyPlaylist(starred = viewModel.isStarred)
        return
    }
    PlaylistButtons(container, viewModel, items)
    FilterableList("local-playlist", items, { it.item.searchableText }, filter = listFilter) { shown, _ ->
        SelectableMediaList(
            "local-playlist",
            items,
            shown,
            { it.item },
            hoisted = selection,
            extra = { chosen ->
                listOf(
                    BulkAction(
                        R.string.playlist_remove_from,
                        confirm = R.plurals.playlist_remove_confirm
                    ) { viewModel.removeAll(chosen.map { it.item.id }) }
                )
            },
        ) {
            val listState = rememberLazyListState()
            val moreLikes by viewModel.canLoadMoreLikes.collectAsStateWithLifecycle()
            val loadingLikes by viewModel.likesLoadingMore.collectAsStateWithLifecycle()
            val likesFailed by viewModel.likesPageFailed.collectAsStateWithLifecycle()
            LoadMoreUnlessFiltered(listFilter, listState, moreLikes, shown.size, viewModel::loadMoreLikes)
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(shown, key = { it.item.id.value }) { playlistItem ->
                    val media = playlistItem.item
                    MediaItemRow(
                        item = media,
                        subtitleLines = rowFacts(media, playlistItem.pillar),
                        downloadState = downloadStates[media.id] ?: DownloadState.NotDownloaded,
                        pillar = playlistItem.pillar,
                        onPlay = { viewModel.playFrom(playlistItem, chooser) },
                        onDownload = { chooseDownload(media) },
                        onDeleteDownload = { viewModel.deleteDownload(media.id) },
                        onRemoveFromPlaylist = { viewModel.remove(media.id) },
                    )
                }
                nextPageFooter(loadingLikes, likesFailed, viewModel::loadMoreLikes)
            }
        }
    }
}

@Composable
private fun PlaylistButtons(
    container: AppContainer,
    viewModel: LocalPlaylistDetailViewModel,
    items: List<PlayableItem>,
) {
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val moreToRead by viewModel.moreToRead.collectAsStateWithLifecycle()
    MusicButtons(
        listOfNotNull(
            MusicButton(R.string.playlist_play_all, Icons.Filled.PlayArrow) {
                container.placementChooser.ask("playlist play all", viewModel.name.value, viewModel.playable().size) {
                    viewModel.playAll(it)
                }
            },
            downloadAllButton(
                offline,
                songsOnly = items.all { it.item.contentKind == MediaContentKind.MUSIC },
                moreToRead = moreToRead,
            ) {
                container.collectionDownloads.ask(viewModel.name.value, "a playlist page", viewModel::everything)
            },
        ),
    )
    OfflineLine(offline, moreToRead)
}

@Composable
private fun EmptyPlaylist(starred: Boolean) {
    val search = LocalOpenSearch.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(32.dp)) {
        Text(
            text = stringResource(R.string.playlist_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(if (starred) R.string.starred_empty_hint else R.string.playlist_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (search != null) {
            FilledTonalButton(onClick = search, modifier = Modifier.padding(top = 16.dp)) {
                Text(stringResource(R.string.playlist_empty_search))
            }
        }
    }
}

@Composable
private fun DetailHeader(
    name: String,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    fixed: Boolean,
    filterToggle: @Composable () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    BackHeader(name, onBack) {
        filterToggle()
        if (!fixed) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.queue_menu))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.playlist_rename)) },
                        onClick = {
                            menu = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.playlist_delete)) },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OfferUndoOfRemovals(viewModel: LocalPlaylistDetailViewModel, id: PlaylistId) {
    val offers = LocalSnackbarOffers.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel, offers) {
        if (offers == null) return@LaunchedEffect
        viewModel.removed.collect { gone ->
            offers.offer(
                resources.getQuantityString(R.plurals.playlist_removed_count, gone.size, gone.size),
                resources.getString(R.string.undo),
                "playlist",
                SnackbarDuration.Long,
                about = id.offersAbout,
            ) { viewModel.restore(gone) }
        }
    }
}
