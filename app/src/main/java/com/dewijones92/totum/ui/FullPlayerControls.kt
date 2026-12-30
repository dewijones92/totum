package com.dewijones92.totum.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.karaokeSong
import com.dewijones92.totum.karaoke.Singer
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.queue.PhoneQueueEdits
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.SkipWhy
import com.dewijones92.totum.queue.watchUpNextSkips
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.ui.player.PlaybackToggles
import com.dewijones92.totum.ui.player.PlayerActions
import com.dewijones92.totum.ui.player.QualityControl
import com.dewijones92.totum.ui.player.QueueControls
import com.dewijones92.totum.ui.player.SingerSwitch
import com.dewijones92.totum.ui.player.VolumesControl
import com.dewijones92.totum.ui.player.WatchViewModel
import com.dewijones92.totum.ui.queue.QueueChanges
import com.dewijones92.totum.ui.queue.rememberQueueChanges
import com.dewijones92.totum.video.VideoPlaybackLauncher
import kotlinx.coroutines.launch

@Composable
internal fun upNextControls(queue: PlaybackQueue, upNext: List<QueueEntry>): QueueControls {
    val edits = remember(queue) { PhoneQueueEdits(queue) }
    val changes = rememberQueueChanges(edits)
    val skips by remember(queue) { queue.watchUpNextSkips() }.collectAsStateWithLifecycle(emptyMap())
    return queueControls(upNext, changes, skips) { entry ->
        val at = queue.state.value.entries.indexOfFirst { it.item.item.id == entry.item.item.id }
        if (at >= 0) queue.jumpTo(at)
    }
}

internal fun queueControls(
    upNext: List<QueueEntry>,
    changes: QueueChanges,
    skips: Map<MediaItemId, SkipWhy> = emptyMap(),
    onPlay: (QueueEntry) -> Unit,
): QueueControls {
    fun with(act: (MediaItem) -> Unit): (Int) -> Unit = { i -> upNext.getOrNull(i)?.let { act(it.item.item) } }
    return QueueControls(
        upNext = upNext,
        onPlay = { i -> upNext.getOrNull(i)?.let(onPlay) },
        onRemove = with { changes.remove(it.id) },
        onPlayInstead = with { changes.send(QueueEdit.PlayInstead(it.id.value)) },
        onPlayingAfterThis = with { changes.putPlayingAfter(it) },
        skips = skips,
        onMoveToEdge = { i, top -> with { changes.send(QueueEdit.MoveToEdge(listOf(it.id.value), top)) }(i) },
    )
}

internal fun qualityControl(
    quality: VideoPlaybackLauncher.QualityState,
    watchViewModel: WatchViewModel,
    watchTheAudioCopy: (() -> Unit)? = null,
) = QualityControl(
    options = quality.options,
    selectedId = quality.selectedId,
    onSelect = watchViewModel::selectQuality,
    canListen = quality.canListen || watchTheAudioCopy != null,
    listening = quality.listening || watchTheAudioCopy != null,
    onListen = watchViewModel::listen,
    onWatch = watchTheAudioCopy ?: watchViewModel::watch,
    audioTracks = quality.audioTracks,
    audioLanguage = quality.audioLanguage,
    onSelectAudioTrack = watchViewModel::selectAudioTrack,
    atMostThere = quality.atMostThere,
    onBestThere = watchViewModel::bestQualityThere,
    streamsFromYouTube = quality.streamsFromYouTube,
)

internal fun playbackToggles(
    state: PlaybackState,
    actions: PlayerActions,
    container: AppContainer,
    settings: AppPreferences.Settings,
    repeatMode: RepeatMode = settings.repeatMode,
    repeatOptions: List<RepeatMode> = RepeatMode.entries,
) = PlaybackToggles(
    skipSilence = state.skipSilence,
    onSetSkipSilence = actions::setSkipSilence,
    autoPlayNext = settings.autoPlayNext,
    onSetAutoPlayNext = container.appPreferences::setAutoPlayNext,
    sabrPlayback = settings.sabrPlayback,
    onSetSabrPlayback = container.appPreferences::setSabrPlayback,
    onSetVolumeBoost = actions::setVolumeBoost,
    repeatMode = repeatMode,
    onSetRepeatMode = actions::setRepeatMode,
    repeatOptions = repeatOptions,
    onKidLock = { container.kidLock.lock("the player's Kid lock tile") },
)

/** With or without the singer, for the karaoke song that plays; it goes on from its place. */
@Composable
internal fun singerSwitch(container: AppContainer, playing: PlayableItem?): SingerSwitch? {
    val withBoth by container.karaoke.withBothVersions.collectAsStateWithLifecycle()
    val settings by container.karaoke.settings.collectAsStateWithLifecycle()
    val id = playing?.item?.takeIf { it.karaokeSong in withBoth }?.id ?: return null
    return SingerSwitch(on = settings.singer == Singer.ON) { on ->
        container.karaoke.setSinger(if (on) Singer.ON else Singer.OFF)
        // With its parts here the voice only goes silent, and nothing has to start again.
        if (!container.songVolumes.playsParts(id)) {
            container.applicationScope.launch { container.playbackQueue.switchCurrentMode(id) }
        }
    }
}

/** How loud each part of the karaoke song is that plays on this phone. */
@Composable
internal fun volumesControl(container: AppContainer, playing: PlayableItem?): VolumesControl? {
    val withParts by container.karaoke.withParts.collectAsStateWithLifecycle()
    val settings by container.karaoke.settings.collectAsStateWithLifecycle()
    val elsewhere by container.playbackController.playsOn.collectAsStateWithLifecycle()
    val song = playing?.item?.karaokeSong
    val tracks = withParts[song]
    if (song == null || tracks == null || elsewhere != null) return null
    val states by container.songVolumes.states.collectAsStateWithLifecycle()
    return VolumesControl(
        now = settings.heard,
        changed = settings.volumes != null || settings.singer == Singer.OFF,
        parts = tracks.parts,
        state = states[song],
        onLook = { container.songVolumes.lookAt(song, container.applicationScope) },
        onSet = container.songVolumes::set,
        onLetGo = { container.songVolumes.letGo(song, container.applicationScope) },
    )
}
