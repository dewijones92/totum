package com.dewijones92.totum.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.phone.Added
import com.dewijones92.totum.data.phone.PickRefusal
import com.dewijones92.totum.data.phone.SharedFileOffer
import com.dewijones92.totum.data.playlist.PlaylistAddition
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.phonemedia.PlaylistLanding
import com.dewijones92.totum.ui.playlist.addedText
import com.dewijones92.totum.ui.playlist.rememberPlaylistPicker

const val ADDED_FILES_TAG = "added-files"
const val ADDED_FILES_PLAY_TAG = "added-files-play"
const val ADDED_FILES_PLAYLIST_TAG = "added-files-playlist"
const val ADDED_FILES_CLOSE_TAG = "added-files-close"

@Composable
internal fun AddedFilesAsk(container: AppContainer) {
    val added = container.phoneMedia.added
    val result by added.latest.collectAsStateWithLifecycle()
    val pickPlaylist = rememberPlaylistPicker(container)
    val shown = result ?: return
    val items = shown.items
    val subject = pluralStringResource(R.plurals.phone_added_play_title, items.size, items.size)
    AlertDialog(
        onDismissRequest = added::dismiss,
        modifier = Modifier.testTag(ADDED_FILES_TAG),
        title = { Text(addedTitle(items.size, shown.intoPlaylist)) },
        text = { AddedFilesList(shown.results, items.size) },
        confirmButton = {
            if (items.isNotEmpty()) {
                TextButton(
                    modifier = Modifier.testTag(ADDED_FILES_PLAY_TAG),
                    onClick = {
                        Diag.log("phone-media", "added-files sheet: Play chosen for ${items.size} item(s)")
                        container.placementChooser.ask("added files", subject, items.size) { placement ->
                            container.playbackQueue.placeAll(placement, items.map { it.playable })
                        }
                        added.dismiss()
                    },
                ) { Text(stringResource(R.string.phone_added_play)) }
            }
        },
        dismissButton = {
            Column {
                if (items.isNotEmpty() && shown.intoPlaylist == null) {
                    TextButton(
                        modifier = Modifier.testTag(ADDED_FILES_PLAYLIST_TAG),
                        onClick = {
                            Diag.log("phone-media", "added-files sheet: Add to playlist chosen for ${items.size}")
                            pickPlaylist(items.map { it.playable.item })
                            added.dismiss()
                        },
                    ) { Text(stringResource(R.string.phone_added_playlist)) }
                }
                TextButton(modifier = Modifier.testTag(ADDED_FILES_CLOSE_TAG), onClick = added::dismiss) {
                    Text(stringResource(R.string.close))
                }
            }
        },
    )
}

@Composable
internal fun rememberAddFilesLauncher(container: AppContainer, into: PlaylistLanding? = null): () -> Unit {
    val resources = LocalResources.current
    val via = if (into == null) "picker" else "playlist-picker"
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        Diag.log("phone-media", "the file picker answered with ${uris.size} file(s) [via=$via]")
        container.phoneMedia.added.add(
            uris.map { SharedFileOffer(it.toString(), null) },
            via = via,
            subject = resources.getQuantityString(R.plurals.phone_adding_files, uris.size, uris.size),
            into = into,
        )
    }
    return {
        Diag.log("phone-media", "opening the file picker for audio and video [via=$via]")
        pick.launch(arrayOf("audio/*", "video/*"))
    }
}

@Composable
private fun addedTitle(kept: Int, playlist: PlaylistAddition?): String = when {
    kept == 0 -> stringResource(R.string.phone_added_none_title)
    playlist != null -> addedText(LocalResources.current, playlist)
    else -> pluralStringResource(R.plurals.phone_added_title, kept, kept)
}

@Composable
private fun AddedFilesList(results: List<Added>, kept: Int) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (kept > 0 && kept < results.size) {
            Text(
                stringResource(R.string.phone_added_partial),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        results.forEach { line ->
            Text(
                text = when (line) {
                    is Added.Item -> stringResource(R.string.phone_added_item, line.name)
                    is Added.Refused -> stringResource(R.string.phone_added_refused, line.name, line.why.words())
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun PickRefusal.words(): String = stringResource(
    when (this) {
        PickRefusal.NOT_AUDIO_OR_VIDEO -> R.string.phone_refused_not_media
        PickRefusal.NO_FILE_TOTUM_CAN_REACH -> R.string.phone_refused_unreachable
        PickRefusal.NOT_ALLOWED_TO_READ -> R.string.phone_refused_unreadable
    },
)
