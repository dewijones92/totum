package com.dewijones92.totum.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.SharedPage
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.innertube.playlists.Playlist
import com.dewijones92.totum.ui.common.MusicPage

@Stable
internal class ShellPages {
    var source by mutableStateOf<MediaSource?>(null)
        private set
    var playlist by mutableStateOf<Playlist?>(null)
        private set
    val open: Boolean get() = source != null || playlist != null

    fun openSource(opened: MediaSource) {
        playlist = null
        source = opened
    }

    fun openPlaylist(opened: Playlist) {
        playlist = opened
    }

    fun closeSource() = clear()

    fun closePlaylist() {
        playlist = null
    }

    fun clear() {
        playlist = null
        source = null
    }
}

internal fun ShellPages.show(page: SharedPage, tabs: TabNavigation) = when (page) {
    is SharedPage.OfChannel -> openSource(page.source)
    is SharedPage.OfAlbum -> {
        clear()
        tabs.open(page.album)
    }
    is SharedPage.OfPlaylist -> {
        clear()
        if (page.music) tabs.open(MusicPage.Playlist(page.playlist)) else openPlaylist(page.playlist)
    }
}
