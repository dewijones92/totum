package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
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
    val calls = mutableListOf<String>()
    var seekParameters: SeekParameters = SeekParameters.EXACT
    var seekable = true
    var videoSwitchedOff = false
    var playWhenReady = false

    val player: ExoPlayer =
        Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, args ->
            if (READS.none { method.name.startsWith(it) }) {
                calls += method.name + args?.joinToString(prefix = "(", postfix = ")").orEmpty()
            }
            when (method.name) {
                "isCurrentMediaItemLive" -> false
                "isCurrentMediaItemSeekable" -> seekable
                "isCommandAvailable" -> true
                "getPlayWhenReady" -> playWhenReady
                "getPlaybackState" -> Player.STATE_READY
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

    private companion object {
        val READS = listOf("get", "is", "has", "can", "equals", "toString")
    }
}
