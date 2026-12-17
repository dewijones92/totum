package com.dewijones92.totum.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.dewijones92.totum.common.Diag

internal enum class RewindLanding { KEYFRAME_AT_OR_BEFORE, EXACTLY }

internal data class RewindSeek(val landing: RewindLanding, val why: String)

internal fun rewindSeekFor(videoSelected: Boolean, videoSwitchedOff: Boolean): RewindSeek = when {
    videoSwitchedOff -> RewindSeek(
        RewindLanding.EXACTLY,
        "the video track is switched off (no picture on screen), so a keyframe seek would take its sync points from " +
            "the first part of the merged source still on, a side-loaded subtitle whose only one is at 0, and land " +
            "at the start; the sound has a sync point on every frame, so landing exactly costs nothing",
    )
    !videoSelected -> RewindSeek(
        RewindLanding.EXACTLY,
        "no video track is playing, and the sound has a sync point on every frame, so landing exactly costs nothing",
    )
    else -> RewindSeek(
        RewindLanding.KEYFRAME_AT_OR_BEFORE,
        "a video track is playing, so it lands on the keyframe at or before the target and starts from the back " +
            "buffer with no frames to decode up to it",
    )
}

@UnstableApi
internal fun ExoPlayer.rewindToKeyframeBefore(
    positionMs: Long,
    videoSelected: Boolean = currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO),
) {
    val videoSwitchedOff = VideoTrackSwitch.disabled(this)
    val seek = rewindSeekFor(videoSelected, videoSwitchedOff)
    val parameters = when (seek.landing) {
        RewindLanding.KEYFRAME_AT_OR_BEFORE -> SeekParameters.PREVIOUS_SYNC
        RewindLanding.EXACTLY -> SeekParameters.EXACT
    }
    seekWith(parameters, positionMs)
    Diag.log(
        "playback",
        "resume rewind to ${positionMs}ms, landing ${seek.landing.name.lowercase().replace('_', ' ')}: ${seek.why} " +
            "[videoSelected=$videoSelected videoSwitchedOff=$videoSwitchedOff]",
    )
}

@UnstableApi
internal fun ExoPlayer.seekWith(parameters: SeekParameters, positionMs: Long) {
    val before = seekParameters
    setSeekParameters(parameters)
    seekTo(positionMs)
    setSeekParameters(before)
}

internal const val ACTION_REWIND_TO: String = "com.dewijones92.totum.REWIND_TO"
internal const val EXTRA_REWIND_TO_MS: String = "rewindToMs"
