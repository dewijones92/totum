package com.dewijones92.totum.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.domain.CodecWords
import com.dewijones92.totum.domain.MediaItemId

internal data class SoundTrackSeen(
    val format: String,
    val decodable: Boolean,
    val playing: Boolean = false,
    val isDefault: Boolean = false,
)

internal sealed interface SoundChoice {
    data object NothingToSay : SoundChoice

    data class Silent(val undecodable: String) : SoundChoice

    data class AnotherTrack(val undecodable: String, val playing: String) : SoundChoice

    companion object {
        fun of(tracks: List<SoundTrackSeen>): SoundChoice {
            val playing = tracks.firstOrNull { it.playing }
            val undecodable = tracks.filterNot { it.decodable }
            if (playing == null) {
                val none = tracks.isNotEmpty() && undecodable.size == tracks.size
                return if (none) Silent(undecodable.formats()) else NothingToSay
            }
            val at = tracks.indexOf(playing)
            val passedOver = tracks.filterIndexed { i, track ->
                val wouldHaveComeFirst = if (track.isDefault == playing.isDefault) i < at else track.isDefault
                !track.decodable && wouldHaveComeFirst
            }
            return if (passedOver.isEmpty()) NothingToSay else AnotherTrack(passedOver.formats(), playing.format)
        }

        private fun List<SoundTrackSeen>.formats() = map { it.format }.distinct().joinToString()
    }
}

internal fun Tracks.soundTracksSeen(): List<SoundTrackSeen> =
    groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { group ->
        (0 until group.length).map { i ->
            val format = group.getTrackFormat(i)
            SoundTrackSeen(
                format = CodecWords.of(format.sampleMimeType, format.codecs),
                decodable = group.isTrackSupported(i, true),
                playing = group.isTrackSelected(i),
                isDefault = format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
            )
        }
    }

/** A sound that no decoder here takes is no sound to go on with. */
internal fun Tracks.hasSoundForThisDevice(): Boolean = soundTracksSeen().any { it.decodable }

/**
 * Reports a sound that no decoder here takes. A film shows its picture without it, but an item with no picture has
 * nothing left then: it would only run silently to its end, so it is reported as one that cannot be decoded (ADR 327).
 */
internal class SoundDecoderWatch(
    private val player: () -> Player?,
    private val soundOf: (Player) -> List<SoundTrackSeen> = { it.currentTracks.soundTracksSeen() },
    private val hasPicture: (Player) -> Boolean = { it.currentTracks.pictureTracksSeen().isNotEmpty() },
    private val report: (PlaybackEvent.CouldNotPlay) -> Unit,
) : Player.Listener {

    private var toldFor: String? = null
    private var nothingWasLeft = false

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // One that follows by itself is announced again when the item before it is taken off the list.
        val followsByItself = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        // Nothing replays an item that has nothing left, so the same one again is one that somebody started.
        if (mediaItem?.mediaId != toldFor || (nothingWasLeft && !followsByItself)) {
            toldFor = null
            // The play() that starts the new item comes while the controller still has the tracks of the one before it.
            nothingWasLeft = false
        }
        if (followsByItself) judge()
    }

    override fun onTracksChanged(tracks: Tracks) = judge()

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) judge()
    }

    /** An item that nothing was left of was stopped, so ▶️ on it is a start of its own. */
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady || !nothingWasLeft) return
        toldFor = null
        judge()
    }

    private fun judge() {
        val current = player() ?: return
        val id = current.currentMediaItem?.mediaId?.ifBlank { null } ?: return
        if (toldFor == id || current.isOnAReceiver()) return
        val seen = soundOf(current)
        val (undecodable, instead) = when (val choice = SoundChoice.of(seen)) {
            SoundChoice.NothingToSay -> return
            is SoundChoice.Silent -> choice.undecodable to null
            is SoundChoice.AnotherTrack -> choice.undecodable to choice.playing
        }
        toldFor = id
        nothingWasLeft = instead == null && !hasPicture(current)
        val outcome = when {
            instead != null -> "its $instead track plays instead"
            nothingWasLeft -> "nothing of it plays"
            else -> "it plays without sound"
        }
        Diag.warn(
            "playback",
            "dewidebug $id: no decoder on this phone for its sound ($undecodable), so $outcome; " +
                "telling the user [sound tracks in the file's order: ${seen.joinToString { it.inWords() }}]",
        )
        FirstUses.note(FirstUses.Feature.SOUND_WITH_NO_DECODER_TOLD, "sound tracks: $undecodable", outcome)
        report(
            PlaybackEvent.CouldNotPlay(
                MediaItemId(id),
                current.currentPosition.coerceAtLeast(0),
                if (nothingWasLeft) {
                    PlaybackProblem.CannotDecode(TrackKind.AUDIO, undecodable, NO_SOUND_DECODER)
                } else {
                    PlaybackProblem.NoDecoderForSound(undecodable, instead)
                },
                hasSound = instead != null,
            ),
        )
    }

    private fun SoundTrackSeen.inWords(): String = listOfNotNull(
        format,
        "default".takeIf { isDefault },
        if (decodable) "decodable" else "no decoder",
        "playing".takeIf { playing },
    ).joinToString(" ")
}
