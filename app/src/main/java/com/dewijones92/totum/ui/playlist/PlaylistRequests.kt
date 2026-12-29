package com.dewijones92.totum.ui.playlist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.downloads.AnswerDownloadsRequests
import com.dewijones92.totum.parts.AnswerPartRequests
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object PlaylistRequests {
    private val pending = MutableStateFlow<PlaylistId?>(null)
    val requested: StateFlow<PlaylistId?> = pending.asStateFlow()

    fun open(id: PlaylistId, from: String) {
        Diag.log("nav", "open the playlist ${id.value} (from $from)")
        pending.value = id
    }

    fun consumed() {
        pending.value = null
    }
}

@Composable
fun AnswerPlaylistRequests(consume: Boolean, open: (PlaylistId) -> Unit) {
    val asked by PlaylistRequests.requested.collectAsState()
    LaunchedEffect(asked) {
        asked?.let { id ->
            open(id)
            if (consume) PlaylistRequests.consumed()
        }
    }
}

@Composable
fun AnswerLibraryRequests(show: (String) -> Unit) {
    AnswerDownloadsRequests(consume = false) { show("Downloads") }
    AnswerPlaylistRequests(consume = false) { show("A playlist") }
    AnswerPartRequests(consume = false) { show("The Library page ${it.name.lowercase()}") }
}
