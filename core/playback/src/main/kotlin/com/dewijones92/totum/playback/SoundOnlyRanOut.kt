package com.dewijones92.totum.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import com.dewijones92.totum.common.Diag

/** Written by the home server's sound-only service (`server/totum-audio/server.py`) when it stops for want of room. */
internal const val NO_MORE_ROOM = "#EXT-X-TOTUM-NO-MORE-ROOM"

/** Whether what plays is a sound-only stream that ends before its film does, because the server's room was full. */
@UnstableApi
internal fun Player.soundOnlyStopsEarly(): Boolean = NO_MORE_ROOM in currentPlaylist()?.tags.orEmpty()

/**
 * That stream, heard to its end. A playlist that only stands still is no such thing: a slow torrent looks the same, and
 * going on from the film would ask seven times as much of it.
 */
@UnstableApi
internal fun Player.soundOnlyRanOut(error: PlaybackException): StreamFailure.Reason? {
    if (generateSequence<Throwable>(error) { it.cause }.none { it is HlsPlaylistTracker.PlaylistStuckException }) {
        return null
    }
    val noMoreRoom = soundOnlyStopsEarly()
    Diag.log(
        "playback",
        "dewidebug a playlist stands still at ${currentPosition}ms " +
            "[noMoreRoom=$noMoreRoom pieces=${currentPlaylist()?.segments?.size ?: "no playlist"}]",
    )
    return StreamFailure.Reason.SoundOnlyRanOut.takeIf { noMoreRoom }
}

@UnstableApi
private fun Player.currentPlaylist(): HlsMediaPlaylist? {
    val index = currentMediaItemIndex.takeIf { it in 0 until currentTimeline.windowCount } ?: return null
    return (currentTimeline.getWindow(index, Timeline.Window()).manifest as? HlsManifest)?.mediaPlaylist
}
