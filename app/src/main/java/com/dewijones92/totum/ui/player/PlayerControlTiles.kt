package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ClosedCaptionOff
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.ui.cast.CastButton
import com.dewijones92.totum.ui.cast.ScreenButton
import com.dewijones92.totum.ui.common.MomentTile

@Composable
internal fun RenderPlayerControl(
    control: PlayerControl,
    controls: PlayerSurfaceControls,
    modifier: Modifier = Modifier,
    onCloseSheet: () -> Unit = {},
) {
    when (control) {
        is StageControl -> Unit
        is SoundSpeedControl -> RenderSoundSpeedControl(control, controls, modifier, onCloseSheet)
        is PictureCaptionControl -> RenderPictureCaptionControl(control, controls, modifier)
        is PlaybackToolControl -> RenderPlaybackToolControl(control, controls, modifier, onCloseSheet)
        is SheetActionControl -> RenderSheetActionControl(control, controls, modifier, onCloseSheet)
    }
}

@Composable
private fun RenderSoundSpeedControl(
    control: SoundSpeedControl,
    controls: PlayerSurfaceControls,
    modifier: Modifier,
    onCloseSheet: () -> Unit,
) {
    when (control) {
        SoundSpeedControl.SPEED ->
            SpeedTile(controls.state.speed, controls.onSetSpeed, controls.state.speedThere(), modifier)
        SoundSpeedControl.SKIP_SILENCE ->
            SkipSilenceTile(
                controls.state.skipSilence,
                controls.toggles.onSetSkipSilence,
                controls.state.silencesThere(),
                modifier,
            )
        SoundSpeedControl.VOLUME_BOOST ->
            BoostTile(
                controls.state.volumeBoost,
                controls.toggles.onSetVolumeBoost,
                controls.state.boostThere(),
                modifier,
            )
        SoundSpeedControl.AUDIO_TRACK -> AudioTrackTile(controls.quality, modifier)
        SoundSpeedControl.LISTEN_WATCH -> {
            val wrapped = controls.quality.copy(
                onListen = {
                    onCloseSheet()
                    controls.quality.onListen()
                },
                onWatch = {
                    onCloseSheet()
                    controls.quality.onWatch()
                },
            )
            ListenWatchToggle(
                wrapped,
                controls.state.hasVideo,
                modifier = modifier,
                hasPictureTrack = controls.state.hasPictureTrack,
            )
        }
        SoundSpeedControl.SINGER -> controls.toggles.singer?.let { SingerTile(it, modifier) }
        SoundSpeedControl.VOLUMES -> controls.toggles.volumes?.let { SongVolumesTile(it, modifier) }
    }
}

@Composable
private fun RenderPictureCaptionControl(
    control: PictureCaptionControl,
    controls: PlayerSurfaceControls,
    modifier: Modifier,
) {
    when (control) {
        PictureCaptionControl.QUALITY ->
            QualityTile(controls.quality, controls.state.qualityThere(controls.quality), modifier)
        PictureCaptionControl.SUBTITLES ->
            SubtitleTile(controls.settings, controls.state.captionsThere(), modifier)
    }
}

@Composable
private fun RenderPlaybackToolControl(
    control: PlaybackToolControl,
    controls: PlayerSurfaceControls,
    modifier: Modifier,
    onCloseSheet: () -> Unit,
) {
    when (control) {
        PlaybackToolControl.SLEEP_TIMER -> SleepTimerControl(
            controls.sleepTimer.value,
            controls.onStartSleep,
            controls.onStopSleepAfterItem,
            controls.onCancelSleep,
            modifier,
        )
        PlaybackToolControl.SAVE_MOMENT -> MomentTile(controls.state.itemId, modifier)
        PlaybackToolControl.TRAIL -> TrailTiles(modifier)
        PlaybackToolControl.AUTO_PLAY_NEXT,
        PlaybackToolControl.REPEAT,
        PlaybackToolControl.FAST_START,
        PlaybackToolControl.KID_LOCK,
        -> RenderSecondaryToolTile(control, controls.toggles, controls.fastStartCounts, modifier, onCloseSheet)
    }
}

@Composable
internal fun RenderSecondaryToolTile(
    control: PlaybackToolControl,
    toggles: PlaybackToggles,
    fastStartCounts: Boolean,
    modifier: Modifier = Modifier,
    onCloseSheet: () -> Unit = {},
) {
    when (control) {
        PlaybackToolControl.AUTO_PLAY_NEXT ->
            AutoPlayNextTile(toggles.autoPlayNext, toggles.onSetAutoPlayNext, modifier)
        PlaybackToolControl.REPEAT ->
            RepeatTile(toggles.repeatMode, toggles.onSetRepeatMode, modifier, toggles.repeatOptions)
        PlaybackToolControl.FAST_START ->
            FastStartTile(toggles.sabrPlayback, fastStartCounts, toggles.onSetSabrPlayback, modifier)
        PlaybackToolControl.KID_LOCK -> toggles.onKidLock?.let { lock ->
            KidLockTile(
                onLock = {
                    onCloseSheet()
                    lock()
                },
                modifier = modifier,
            )
        }
        PlaybackToolControl.SLEEP_TIMER,
        PlaybackToolControl.SAVE_MOMENT,
        PlaybackToolControl.TRAIL,
        -> Unit
    }
}

@Composable
private fun RenderSheetActionControl(
    control: SheetActionControl,
    controls: PlayerSurfaceControls,
    modifier: Modifier,
    onCloseSheet: () -> Unit,
) {
    when (control) {
        SheetActionControl.CHAPTERS -> ChapterList(
            chapters = controls.state.chapters,
            onSeekTo = { ask ->
                onCloseSheet()
                controls.onSeekTo(ask)
            },
            modifier = modifier,
            showTitle = false,
        )
        SheetActionControl.WATCH_ACTIONS -> {
            if (controls.state.kind == MediaKind.VIDEO && controls.watchActions.canAct) {
                WatchActionButtons(controls.watchActions)
            }
        }
        SheetActionControl.PLAY_ON_SCREEN -> ScreenButton(modifier = modifier, onDark = false)
        SheetActionControl.CAST -> CastButton(modifier = modifier.size(CAST_BUTTON_SIZE), onDark = false)
        SheetActionControl.MORE_OPTIONS -> controls.onMore?.let { openMore ->
            MoreOptionsTile(
                onMore = {
                    onCloseSheet()
                    openMore()
                },
                modifier = modifier,
            )
        }
    }
}

@Composable
internal fun QualityTile(quality: QualityControl, there: QualityThere?, modifier: Modifier = Modifier) {
    if (quality.options.size <= 1) return
    val best = stringResource(R.string.quality_best_there)
    val current = when (there) {
        null -> quality.options.firstOrNull { it.id == quality.selectedId } ?: quality.options.first()
        else -> quality.options.firstOrNull { it.height == there.atMost }
    }
    PickerTile(
        icon = Icons.Outlined.HighQuality,
        label = stringResource(R.string.quality),
        current = current,
        options = if (there == null) quality.options else listOf(null) + quality.options,
        optionLabel = { it?.label ?: best },
        onSelect = { picked -> if (picked == null) quality.onBestThere() else quality.onSelect(picked.id) },
        active = if (there == null) quality.selectedId != null else there.isLit,
        modifier = modifier,
        note = there?.words(),
    )
}

@Composable
internal fun AudioTrackTile(quality: QualityControl, modifier: Modifier = Modifier) {
    val tracks = quality.audioTracks.filter { it.languageCode != null }
    if (tracks.size <= 1) return
    val current = tracks.firstOrNull { it.languageCode.equals(quality.audioLanguage, ignoreCase = true) }
        ?: tracks.first()
    PickerTile(
        icon = Icons.Outlined.Translate,
        label = stringResource(R.string.audio_track),
        current = current,
        options = tracks,
        optionLabel = { it.label },
        onSelect = { it.languageCode?.let(quality.onSelectAudioTrack) },
        active = quality.audioLanguage != null,
        modifier = modifier,
    )
}

@Composable
internal fun SubtitleTile(settings: VideoSettings, there: ChoiceThere?, modifier: Modifier = Modifier) {
    if (settings.subtitles.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val active = settings.shownCaptions != null
    val chosen = settings.chosenCaptions()
    LogWhatItSays("captions", chosen, there)
    Box(modifier) {
        ControlTile(
            icon = if (active) Icons.Filled.ClosedCaption else Icons.Outlined.ClosedCaptionOff,
            label = stringResource(R.string.subtitles),
            value = there?.words(chosen) ?: chosen,
            active = active && there.counts,
            onClick = { open = true },
            iconDescription = stringResource(R.string.subtitles),
            modifier = if (LocalCompactTiles.current) Modifier else Modifier.fillMaxSize(),
        )
        SubtitleChoices(settings, expanded = open, onDismiss = { open = false })
    }
}

@Composable
internal fun MoreOptionsTile(onMore: () -> Unit, modifier: Modifier = Modifier) {
    ControlTile(
        icon = Icons.Filled.MoreVert,
        label = stringResource(R.string.queue_menu),
        value = null,
        active = false,
        onClick = onMore,
        modifier = modifier,
    )
}

private val CAST_BUTTON_SIZE = 48.dp
