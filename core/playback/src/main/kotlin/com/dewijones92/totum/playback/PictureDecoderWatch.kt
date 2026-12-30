package com.dewijones92.totum.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CodecWords
import com.dewijones92.totum.domain.MediaItemId

/** A video track of what plays, and whether a decoder here takes it, or would at least try to. */
internal data class PictureTrackSeen(val mimeType: String?, val codecs: String?, val tried: Boolean)

/** A picture that is only more than a decoder promises counts as tried: the player starts it, and fails aloud. */
internal fun Tracks.pictureTracksSeen(): List<PictureTrackSeen> =
    groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
        (0 until group.length).map { i ->
            val format = group.getTrackFormat(i)
            PictureTrackSeen(format.sampleMimeType, format.codecs, tried = group.isTrackSupported(i, true))
        }
    }

private fun List<PictureTrackSeen>.leftOut(): PlaybackProblem.CannotDecode? =
    firstOrNull()?.takeIf { none { track -> track.tried } }?.let { track ->
        PlaybackProblem.CannotDecode(
            track = TrackKind.VIDEO,
            format = CodecWords.of(track.mimeType, track.codecs),
            errorName = "NO_PICTURE_DECODER",
            mimeType = track.mimeType,
            codecs = track.codecs,
        )
    }

/**
 * Reports, once for each time an item is started, a picture that the player leaves out without an error. With no sound
 * either nothing is left of the item and it is stopped, so ▶️ on it is a start of its own.
 */
internal class PictureDecoderWatch(
    private val player: () -> Player?,
    private val pictureOf: (Player) -> List<PictureTrackSeen> = { it.currentTracks.pictureTracksSeen() },
    private val hasSound: (Player) -> Boolean = { it.currentTracks.hasSoundForThisDevice() },
    private val report: (PlaybackEvent.PictureLeftOut) -> Unit,
) : Player.Listener {

    private var reportedFor: String? = null
    private var nothingWasLeft = false

    /**
     * An item that follows by itself can have the very same tracks, and then no change of tracks is announced. That it
     * follows is announced twice: again when the item before it is taken off the list.
     */
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val followsByItself = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        if (followsByItself && mediaItem?.mediaId == reportedFor) return
        reportedFor = null
        nothingWasLeft = false
        if (followsByItself) judge()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady || !nothingWasLeft) return
        reportedFor = null
        judge()
    }

    override fun onTracksChanged(tracks: Tracks) = judge()

    override fun onPlaybackStateChanged(playbackState: Int) = judge()

    private fun judge() {
        val current = player()?.takeIf { it.playbackState == Player.STATE_READY } ?: return
        val id = current.currentMediaItem?.mediaId?.ifBlank { null } ?: return
        if (reportedFor == id || current.isOnAReceiver()) return
        val problem = pictureOf(current).leftOut() ?: return
        reportedFor = id
        val sound = hasSound(current)
        nothingWasLeft = !sound
        Diag.warn(
            "playback",
            "dewidebug $id: no decoder here takes its picture (${problem.format}), so it is left out [hasSound=$sound]",
        )
        report(PlaybackEvent.PictureLeftOut(MediaItemId(id), current.currentPosition.coerceAtLeast(0), problem, sound))
    }
}
