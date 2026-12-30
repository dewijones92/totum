package com.dewijones92.totum.ui.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.AudioTrackTag
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.video.VideoQuality

/** The current video's quality options and how to switch. */
data class QualityControl(
    val options: List<VideoQuality>,
    val selectedId: String?,
    val onSelect: (String) -> Unit,
    /** True when an audio-only stream is available, so Listen⇄Watch can be offered. */
    val canListen: Boolean = false,
    /** True while playing that audio-only stream, so the toggle offers "Watch". */
    val listening: Boolean = false,
    val onListen: () -> Unit = {},
    val onWatch: () -> Unit = {},
    /**
     * Selectable audio tracks, best-first; empty when the video offers no choice.
     *
     * Here rather than in its own bundle because this is already "the current video's stream
     * choices", and a track switch re-picks the very streams [options] holds.
     */
    val audioTracks: List<AudioTrackTag> = emptyList(),
    /** The track playing, or null for whichever language the app preferred. */
    val audioLanguage: String? = null,
    val onSelectAudioTrack: (String) -> Unit = {},
    /** The height picked for the device that plays now, which chooses the best up to it by itself. */
    val atMostThere: Int? = null,
    val onBestThere: () -> Unit = {},
    val streamsFromYouTube: Boolean = false,
) {
    companion object {
        val None: QualityControl = QualityControl(emptyList(), null, {})
    }
}

/**
 * Listen ⇄ Watch toggle for a video with an audio-only stream: drop to audio-only
 * (less data) or come back to the picture. In listen mode there's no video track
 * (`hasVideo` is false), so it must not be gated on it — otherwise you get stuck
 * in listen mode with no way back.
 */
@Composable
internal fun ListenWatchToggle(
    quality: QualityControl,
    hasVideo: Boolean,
    modifier: Modifier = Modifier,
    hasPictureTrack: Boolean = false,
) {
    if (!quality.offersListenOrWatch(hasVideo, hasPictureTrack)) return
    if (quality.listening) {
        ControlTile(
            icon = Icons.Outlined.Videocam,
            label = stringResource(R.string.watch_video),
            shortLabel = stringResource(R.string.quick_watch),
            value = null,
            active = true,
            onClick = quality.onWatch,
            modifier = modifier,
            disabledReason = unavailableReason(PlayerFeature.LISTEN_OR_WATCH),
        )
    } else {
        ControlTile(
            icon = Icons.Outlined.Headphones,
            label = stringResource(R.string.listen),
            shortLabel = stringResource(R.string.quick_listen),
            value = null,
            active = false,
            onClick = quality.onListen,
            modifier = modifier,
            disabledReason = unavailableReason(PlayerFeature.LISTEN_OR_WATCH),
        )
    }
}

internal fun QualityControl.offersListenOrWatch(
    hasVideo: Boolean = false,
    hasPictureTrack: Boolean = false,
): Boolean = canListen || hasVideo || hasPictureTrack
