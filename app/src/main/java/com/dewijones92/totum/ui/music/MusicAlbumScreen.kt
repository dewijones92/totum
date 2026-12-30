package com.dewijones92.totum.ui.music

import android.content.Context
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.isYouTubeVideoId
import com.dewijones92.totum.innertube.music.MusicAlbum
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.queue.PlacementChooser
import com.dewijones92.totum.tell.teller
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.FactEmoji
import com.dewijones92.totum.ui.common.ListLoading
import com.dewijones92.totum.ui.common.ListToolsActions
import com.dewijones92.totum.ui.common.ListToolsField
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.LocalOpenMusicPage
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.MediaThumbnail
import com.dewijones92.totum.ui.common.MusicPage
import com.dewijones92.totum.ui.common.OfflineLine
import com.dewijones92.totum.ui.common.TrackLikeHeart
import com.dewijones92.totum.ui.common.applyTo
import com.dewijones92.totum.ui.common.artistsPage
import com.dewijones92.totum.ui.common.downloadAllButton
import com.dewijones92.totum.ui.common.isSelecting
import com.dewijones92.totum.ui.common.listActions
import com.dewijones92.totum.ui.common.listToolsOutcome
import com.dewijones92.totum.ui.common.rememberActionsInReach
import com.dewijones92.totum.ui.common.rememberListTools

@Composable
fun MusicAlbumScreen(container: AppContainer, page: MusicPage.Album, onBack: () -> Unit) {
    val viewModel: MusicAlbumViewModel =
        viewModel(key = page.label, factory = MusicAlbumViewModel.factory(container, page))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val actions = LocalItemActions.current
    val tools = rememberListTools("album tracks ${page.title}")
    val everyTrack = (state as? MusicAlbumViewModel.State.Loaded)?.tracks.orEmpty()
    val tracks = tools.applyTo(everyTrack) { it }
    val listState = rememberLazyListState()
    val reach = rememberActionsInReach(listState)
    Column(Modifier.fillMaxSize()) {
        val kind = (state as? MusicAlbumViewModel.State.Loaded)?.album?.kind
        BackHeader(title = kind?.let { stringResource(it.labelRes) } ?: page.title, onBack = onBack) {
            ListToolsActions(tools, everyTrack.size)
        }
        SelectableSongs("album", everyTrack, tracks, Modifier.weight(1f), key = page.label) {
            LazyColumn(Modifier.fillMaxSize(), listState) {
                when (val current = state) {
                    MusicAlbumViewModel.State.Loading -> item { ListLoading() }
                    is MusicAlbumViewModel.State.Failed -> item { MusicFailed(viewModel::load) }
                    is MusicAlbumViewModel.State.Loaded -> {
                        item { AlbumHeader(current.album) }
                        listActions(reach) {
                            val save = rememberAlbumSave(
                                container.musicFavourites,
                                container.applicationScope,
                                current.album,
                            )
                            val download = downloadAllButton(offline, songsOnly = true) {
                                val title = current.album.title
                                container.collectionDownloads.ask(title, "an album page", viewModel.playables())
                            }
                            MusicButtons(
                                albumButtons(current.album, viewModel, context, container.placementChooser, download) +
                                    listOfNotNull(save?.saveButton()) +
                                    pinButtons(current.album.asPin()),
                            )
                            ListToolsField(tools, tracks.size, everyTrack.size)
                        }
                        item { OfflineLine(offline) }
                        item { AboutText(current.album.description) }
                        listToolsOutcome(tools, tracks.size, everyTrack.size)
                        items(tracks, key = { item -> item.id.value }) { item ->
                            val index = current.tracks.indexOf(item)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MediaItemRow(
                                    item = item,
                                    subtitleLines = listOfNotNull(
                                        "${index + 1}. " + (item.author ?: current.album.artist.orEmpty()),
                                    ),
                                    pillar = MediaKind.VIDEO,
                                    onPlay = { viewModel.play(fromIndex = index) },
                                    onDownload = actions?.let { a -> { a.download(item, audioOnly = true) } },
                                    modifier = Modifier.weight(1f),
                                )
                                if (isYouTubeVideoId(item.id.value) && !isSelecting()) {
                                    TrackLikeHeart(item.id.value, item.title)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumHeader(album: MusicAlbum) {
    val openPage = LocalOpenMusicPage.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MediaThumbnail(
            url = album.thumbnailUrl,
            contentDescription = album.title,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.size(ART_SIZE),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(album.title, style = MaterialTheme.typography.titleLarge)
            album.artist?.let { artist ->
                val artistId = album.artistBrowseId
                Text(
                    text = "${FactEmoji.ARTIST} $artist",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.run { if (artistId != null) primary else onSurfaceVariant },
                    modifier = if (artistId != null && openPage != null) {
                        Modifier.clickable {
                            artistsPage(album.artists, album.title, MusicPage.Artist(artistId, artist))?.let(openPage)
                        }
                    } else {
                        Modifier
                    },
                )
            }
            Text(
                text = "${FactEmoji.ALBUM} " +
                    listOfNotNull(stringResource(album.kind.labelRes), album.year).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            album.summary?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun albumButtons(
    album: MusicAlbum,
    viewModel: MusicAlbumViewModel,
    context: Context,
    placement: PlacementChooser,
    download: MusicButton?,
): List<MusicButton> =
    listOfNotNull(
        MusicButton(R.string.music_play, Icons.Filled.PlayArrow, primary = true) {
            placement.ask("album play", album.title) { chosen ->
                viewModel.play(placement = chosen)
                context.teller.wentWell(context.getString(chosen.albumWords(), album.title), "music")
            }
        },
        MusicButton(R.string.music_shuffle, Icons.Filled.Shuffle) {
            placement.askToShuffle("album shuffle", album.title) { chosen, startAtRandom ->
                viewModel.shuffle(startAtRandom, chosen)
            }
        },
        MusicButton(R.string.music_add_to_end, Icons.AutoMirrored.Filled.QueueMusic) {
            viewModel.addToEnd()
            context.teller.wentWell(context.getString(R.string.music_album_added, album.title), "music")
        },
        download,
        album.radio?.let {
            MusicButton(R.string.music_radio, Icons.Outlined.Radio) {
                viewModel.startRadio()
                context.teller.wentWell(context.getString(R.string.music_radio_started, album.title), "music")
            }
        },
        MusicButton(R.string.music_discover, Icons.Outlined.TravelExplore) { viewModel.startDiscover() },
    )

private fun MusicAlbum.asPin(): Pin = Pin.Album(browseId, title, thumbnailUrl?.value)

private val ART_SIZE = 132.dp

private fun PlayPlacement.albumWords(): Int = when (this) {
    PlayPlacement.END -> R.string.music_album_added
    PlayPlacement.NOW, PlayPlacement.AFTER_CURRENT -> R.string.music_album_queued
}
