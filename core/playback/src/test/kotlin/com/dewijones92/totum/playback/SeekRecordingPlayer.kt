package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import java.lang.reflect.Proxy

@OptIn(UnstableApi::class)
internal class SeekRecordingPlayer {

    data class Seek(val parameters: SeekParameters, val positionMs: Long)

    val seeks = mutableListOf<Seek>()
    var seekParameters: SeekParameters = SeekParameters.EXACT
    var seekable = true
    var videoSwitchedOff = false

    val player: ExoPlayer =
        Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, args ->
            when (method.name) {
                "isCurrentMediaItemLive" -> false
                "isCurrentMediaItemSeekable" -> seekable
                "getCurrentTracks" -> Tracks.EMPTY
                "getTrackSelectionParameters" -> TrackSelectionParameters.Builder()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, videoSwitchedOff)
                    .build()
                "getSeekParameters" -> seekParameters
                "setSeekParameters" -> {
                    seekParameters = args[0] as SeekParameters
                    null
                }
                "seekTo" -> {
                    if (args.size == 1) seeks += Seek(seekParameters, args[0] as Long)
                    null
                }
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Long.TYPE -> 0L
                    java.lang.Integer.TYPE -> 0
                    else -> null
                }
            }
        } as ExoPlayer
}
