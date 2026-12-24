package com.dewijones92.totum.ui.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.playlist.addAll
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.stars.observeYourPlaylists
import com.dewijones92.totum.ui.common.FilterableList
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import kotlinx.coroutines.launch

/**
 * Returns a lambda to open an "add to playlist" picker for a [MediaItem], and
 * hosts the picker dialog. One reusable hook so any list row can offer it — the
 * item's pillar/handle is inferred from its media URL.
 */
@Composable
public fun rememberPlaylistAdder(container: AppContainer): (MediaItem) -> Unit {
    val pick = rememberPlaylistPicker(container)
    return { pick(listOf(it)) }
}

@Composable
public fun rememberPlaylistPicker(container: AppContainer): (List<MediaItem>) -> Unit {
    var targets by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    if (targets.isNotEmpty()) {
        AddToPlaylistDialog(container, targets, onDismiss = { targets = emptyList() })
    }
    return { targets = it }
}

@Composable
private fun AddToPlaylistDialog(container: AppContainer, items: List<MediaItem>, onDismiss: () -> Unit) {
    val store = container.localPlaylistStore
    val playlists by store.observeYourPlaylists().collectAsStateWithLifecycle(emptyList())
    val scope = container.applicationScope
    var newName by remember { mutableStateOf("") }
    val toAdd = remember(items) { items.mapNotNull { it.toPlayableOrNull() } }
    val offers = LocalSnackbarOffers.current
    val resources = LocalResources.current
    val addTo: suspend (PlaylistId, String) -> Unit = { id, name ->
        offers.sayAdded(resources, store.addAll(id, name, toAdd, couldNot = items.size - toAdd.size))
    }

    val addExisting: (LocalPlaylist) -> Unit = { playlist ->
        scope.launch { addTo(playlist.id, playlist.name) }
        onDismiss()
    }
    val createAndAdd: () -> Unit = {
        val name = newName.trim()
        scope.launch { addTo(store.create(name), name) }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = newName.isNotBlank() && toAdd.isNotEmpty(), onClick = createAndAdd) {
                Text(stringResource(R.string.playlist_create_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.playlist_add_to)) },
        text = { AddToPlaylistBody(playlists, newName, { newName = it }, addExisting) },
    )
}

@Composable
private fun AddToPlaylistBody(
    playlists: List<LocalPlaylist>,
    newName: String,
    onNewName: (String) -> Unit,
    onPick: (LocalPlaylist) -> Unit,
) {
    Column {
        if (playlists.isNotEmpty()) {
            FilterableList(
                "add-to-playlist",
                playlists,
                { listOf(it.name) },
                inset = 0.dp,
                fillsScreen = false
            ) { shown, _ ->
                LazyColumn(Modifier.heightIn(max = PICKER_MAX_HEIGHT)) {
                    items(shown, key = { it.id.value }) { playlist ->
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(playlist) }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }
        OutlinedTextField(
            value = newName,
            onValueChange = onNewName,
            singleLine = true,
            label = { Text(stringResource(R.string.playlist_new_name)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private val PICKER_MAX_HEIGHT = 240.dp
