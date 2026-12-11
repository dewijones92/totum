package com.dewijones92.totum.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.dewijones92.totum.common.Diag

@UnstableApi
internal class HiddenPicture(
    private val local: () -> ExoPlayer?,
    private val current: () -> Player?,
    private val tellTheApp: (parked: Boolean) -> Unit,
    private val onSwitched: (on: Boolean) -> Unit,
    private val clock: () -> Long = android.os.SystemClock::elapsedRealtime,
    private val gate: HiddenPictureGate = HiddenPictureGate(),
) {

    private val handler = Handler(Looper.getMainLooper())
    private var parkedForApp = false
    private var switchedOnAtMs: Long? = null
    private val graceTimer = Runnable { lookNow("the grace ran out") }
    private val unparkTimer = Runnable { park(false, "the video track was not selected again in time") }

    private val listener = object : Player.Listener {
        override fun onSurfaceSizeChanged(width: Int, height: Int) {
            lookNow("the surface is now ${width}x$height")
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (parkedForApp && !gate.off && tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                park(false, "the video track is selected again")
            }
            lookNow("the tracks changed")
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            val player = local() ?: return
            if (!gate.off || VideoTrackSwitch.disabled(player)) return
            VideoTrackSwitch.set(player, disabled = true)
            Diag.log(
                "playback",
                "dewidebug video track off again: something enabled it while no picture is on screen " +
                    "[item=${player.currentMediaItem?.mediaId}; the app re-applies its own track choices on a " +
                    "caption or item change]",
            )
        }

        override fun onRenderedFirstFrame() {
            val at = switchedOnAtMs ?: return
            switchedOnAtMs = null
            val player = local()
            Diag.log(
                "playback",
                "dewidebug video track on: the first picture frame came ${clock() - at}ms after the switch " +
                    "[item=${player?.currentMediaItem?.mediaId} positionMs=${player?.currentPosition} " +
                    "playing=${player?.isPlaying}]",
            )
        }
    }

    fun start() {
        local()?.addListener(listener)
        lookNow("the service started")
    }

    fun stop() {
        local()?.removeListener(listener)
        handler.removeCallbacksAndMessages(null)
    }

    fun itemChanged() {
        gate.itemChanged()
        if (parkedForApp) park(false, "a new item starts with its video track on")
    }

    fun handOver(to: String) {
        val player = local() ?: return
        if (!gate.off) return
        val move = gate.look(lookOf(player, inUse = false))
        if (move is HiddenPictureGate.Move.On) switchOn(player, "handing the item to $to")
    }

    private fun lookNow(trigger: String) {
        val player = local() ?: return
        handler.removeCallbacks(graceTimer)
        when (val move = gate.look(lookOf(player, inUse = current() === player))) {
            is HiddenPictureGate.Move.Off -> switchOff(player, move, trigger)
            is HiddenPictureGate.Move.On -> switchOn(player, move.why)
            null -> Unit
        }
        gate.nextLookInMs(clock())?.let { handler.postDelayed(graceTimer, it) }
    }

    private fun lookOf(player: ExoPlayer, inUse: Boolean) = HiddenPictureGate.Look(
        nowMs = clock(),
        surfaceAttached = PictureSurface.of(player).attached,
        thisPlayerIsTheOneInUse = inUse,
        itemHasNoPicture = VideoTrackSwitch.itemListensOnly(player),
        streamHasVideoTrack = player.currentTracks.containsType(C.TRACK_TYPE_VIDEO),
    )

    private fun switchOff(player: ExoPlayer, move: HiddenPictureGate.Move.Off, trigger: String) {
        park(true, "the video track is going off")
        VideoTrackSwitch.set(player, disabled = true)
        onSwitched(false)
        Diag.log(
            "playback",
            "dewidebug video track off: ${move.why} [item=${player.currentMediaItem?.mediaId} " +
                "casting=false pip=a picture in picture-in-picture has a surface, so it never gets here " +
                "positionMs=${player.currentPosition} playing=${player.isPlaying} " +
                "speed=${player.playbackParameters.speed} graceMs=${HiddenPictureGate.GRACE_MS} trigger=$trigger " +
                "decoder=${player.videoFormat?.sampleMimeType ?: "none"}]",
        )
    }

    private fun switchOn(player: ExoPlayer, why: String) {
        VideoTrackSwitch.set(player, disabled = VideoTrackSwitch.itemListensOnly(player))
        switchedOnAtMs = clock()
        handler.removeCallbacks(unparkTimer)
        handler.postDelayed(unparkTimer, UNPARK_AFTER_MS)
        onSwitched(true)
        Diag.log(
            "playback",
            "dewidebug video track on: $why [item=${player.currentMediaItem?.mediaId} " +
                "positionMs=${player.currentPosition} playing=${player.isPlaying} casting=${current() !== player}; " +
                "the picture re-syncs to the sound from this position]",
        )
    }

    private fun park(parked: Boolean, why: String) {
        handler.removeCallbacks(unparkTimer)
        if (parkedForApp == parked) return
        parkedForApp = parked
        tellTheApp(parked)
        Diag.log("playback", "dewidebug picture parked=$parked for the app: $why")
    }

    private companion object {
        const val UNPARK_AFTER_MS = 3_000L
    }
}
