package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.ui.cast.LetTvInDialog
import com.dewijones92.totum.ui.cast.NearbyPinDialog
import com.dewijones92.totum.ui.cast.NearbyProtocolChooserDialog
import com.dewijones92.totum.ui.cast.SoundOnlyDialog
import com.dewijones92.totum.ui.channel.ChannelScreen
import com.dewijones92.totum.ui.common.ChannelChoiceAsk
import com.dewijones92.totum.ui.common.CollectionDownloadAsk
import com.dewijones92.totum.ui.common.DeletedDownloadsUndo
import com.dewijones92.totum.ui.common.DownloadChoiceAsk
import com.dewijones92.totum.ui.common.EpisodePicker
import com.dewijones92.totum.ui.common.HeaderScrollHost
import com.dewijones92.totum.ui.common.LockedDownloadAsk
import com.dewijones92.totum.ui.common.PageBackHandler
import com.dewijones92.totum.ui.common.PlacementChoiceAsk
import com.dewijones92.totum.ui.inbox.PhoneSendAsk
import com.dewijones92.totum.ui.library.AddedFilesAsk
import com.dewijones92.totum.ui.playlist.PlaylistScreen
import com.dewijones92.totum.ui.podcasts.PodcastFeedScreen
import com.dewijones92.totum.ui.queue.PowerQuestions
import com.dewijones92.totum.ui.queue.RefineOrderOverlay

/**
 * The shell's full-screen overlays — a channel reached from a row ("go to channel"), and a playlist
 * opened from it. Their own composable so [AppShell] stays about the tabs.
 */
@Composable
internal fun ShellOverlays(
    container: AppContainer,
    pages: ShellPages,
) {
    val source = pages.source
    val playlist = pages.playlist
    LockedDownloadAsk(container.lockingDownloads)
    DeletedDownloadsUndo(container.pendingDownloadDeletes)
    DownloadChoiceAsk(container.downloadChooser)
    PlacementChoiceAsk(container.placementChooser)
    PowerQuestions(container.targets)
    PhoneSendAsk(container)
    AddedFilesAsk(container)
    val subscribedChannels by container.accountSubscriptions.channels.collectAsStateWithLifecycle()
    ChannelChoiceAsk(
        container.channelChooser,
        remember(subscribedChannels) { subscribedChannels.mapNotNull { it.youTubeChannelId }.toSet() },
    )
    NearbyPinDialog(container.nearbyDevices)
    NearbyProtocolChooserDialog(container.nearbyDevices)
    container.nearbyDevices.fromHome?.let { LetTvInDialog(it) }
    SoundOnlyDialog(container.targets.soundOnly, container.nearbyDevices)
    EpisodePicker(
        container.episodeDownloads,
        container.downloadManager,
        container.appPreferences.settings.collectAsStateWithLifecycle().value.downloadChoice,
        container.downloadChooser.suggestedPlace().takeIf { container.downloadChooser.homeAvailable },
        container.downloadChooser::qualityFor,
    )
    CollectionDownloadAsk(container.collectionDownloads)
    RefineOrderOverlay(container)
    key(source) { PageBackHandler(enabled = source != null) { pages.closeSource() } }
    source?.let { open -> HeaderScrollHost("page ${open.title}") { SourcePage(container, open, pages) } }
    // A playlist opened from that channel overlay, on top of it. Same shape, same reason.
    key(playlist) { PageBackHandler(enabled = playlist != null) { pages.closePlaylist() } }
    playlist?.let { open ->
        HeaderScrollHost("playlist ${open.title}") {
            PlaylistScreen(
                container,
                open,
                onBack = { pages.closePlaylist() },
                modifier = Modifier.safeDrawingPadding(),
            )
        }
    }
}

@Composable
private fun SourcePage(container: AppContainer, source: MediaSource, pages: ShellPages) {
    when (source) {
        is MediaSource.PodcastFeed -> PodcastFeedScreen(
            container,
            source,
            onBack = { pages.closeSource() },
            modifier = Modifier.safeDrawingPadding(),
        )
        is MediaSource.VideoChannel -> ChannelScreen(
            container,
            source,
            onBack = { pages.closeSource() },
            onOpenPlaylist = pages::openPlaylist,
            // An overlay sits in the Box, OUTSIDE the Scaffold, so it never
            // receives the innerPadding that keeps tab content clear of the
            // system bars — its title and Subscribe button drew underneath the
            // clock and battery icons. The same screen opened from within a tab
            // is fine, which is why this only bites on "go to channel" from a
            // row. The full player and shorts reel are deliberately exempt: they
            // are full-bleed video and inset themselves.
            modifier = Modifier.safeDrawingPadding(),
        )
    }
}
