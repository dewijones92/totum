package com.dewijones92.totum.tv

import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import com.dewijones92.totum.common.Diag

@OptIn(UnstableApi::class)
internal class WatchesThePicture(
    private val main: Handler,
    private val onTooSlow: (Format) -> Unit,
    private val onNeverAppears: (Format) -> Unit,
) {
    private val keepsUp = KeepsUp()
    private val neverAppears = NeverAppears()
    private var exo: ExoPlayer? = null
    private var said = false
    private var logged = false

    private val again = object : Runnable {
        override fun run() {
            look()
            if (exo != null) main.postDelayed(this, LOOK_AGAIN_MS)
        }
    }

    fun starts(player: ExoPlayer) {
        stops()
        exo = player
        main.postDelayed(again, LOOK_AGAIN_MS)
    }

    fun jumps() {
        keepsUp.startAgain()
        neverAppears.startAgain()
    }

    fun stops() {
        main.removeCallbacks(again)
        exo = null
        said = false
        logged = false
        jumps()
    }

    private fun look() {
        val player = exo ?: return
        val format = player.videoFormat ?: return jumps()
        val counts = player.videoDecoderCounters?.apply { ensureUpdated() }
        val shown = counts?.renderedOutputBufferCount ?: 0
        val moves = player.isPlaying && player.playbackParameters.speed <= 1f && counts != null
        val slow = keepsUp.tooSlow(SystemClock.elapsedRealtime(), shown, counts?.droppedBufferCount ?: 0, moves)
        keepsUp.last?.let { tellOnce(it, format, player) }
        if (slow && !said) saysTooSlow(format, player)
        if (neverAppears.isSo(SystemClock.elapsedRealtime(), shown, player.couldShow())) neverAppeared(format, player)
    }

    private fun tellOnce(frames: KeepsUp.Frames, format: Format, player: ExoPlayer) {
        if (logged) return
        logged = true
        val missed = "missed ${frames.missed} of ${frames.all} frames"
        val speed = player.playbackParameters.speed
        Diag.log(TAG, "dewidebug the picture, ${format.words()}, $missed [speed=$speed]")
    }

    private fun saysTooSlow(format: Format, player: ExoPlayer) {
        said = true
        val missed = keepsUp.last?.let { "missed ${it.missed} of ${it.all}" }
        Diag.warn(TAG, "dewidebug too slow for ${format.words()}: $missed at ${player.currentPosition}ms")
        onTooSlow(format)
    }

    private fun neverAppeared(format: Format, player: ExoPlayer) {
        neverAppears.startAgain()
        val state = "playing=${player.isPlaying} buffered=${player.totalBufferedDuration}ms"
        val where = "at ${player.currentPosition}ms [$state]"
        Diag.warn(TAG, "dewidebug no frame of ${format.words()} was ever shown, $where")
        onNeverAppears(format)
    }

    private fun ExoPlayer.couldShow(): Boolean = playWhenReady && surfaceSize.width > 0 &&
        (isPlaying || playbackState == Player.STATE_BUFFERING && totalBufferedDuration >= ENOUGH_MS)

    private companion object {
        const val TAG = "tv-player"
        const val LOOK_AGAIN_MS = 1_000L
        const val ENOUGH_MS = 2_000L
    }
}

@OptIn(UnstableApi::class)
internal class WhoDecodes : AnalyticsListener {
    var isPassedOn = false
        private set

    var picture: String? = null
        private set

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        picture = decoderName
        Diag.log(TAG, "dewidebug the picture is decoded by $decoderName")
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) = Diag.log(TAG, "dewidebug the sound is decoded by $decoderName")

    override fun onAudioTrackInitialized(
        eventTime: AnalyticsListener.EventTime,
        audioTrackConfig: AudioSink.AudioTrackConfig,
    ) {
        isPassedOn = !Util.isEncodingLinearPcm(audioTrackConfig.encoding)
        val how = if (isPassedOn) "is passed on as it is" else "goes out decoded"
        Diag.log(TAG, "dewidebug the sound $how [encoding=${audioTrackConfig.encoding}]")
    }

    private companion object {
        const val TAG = "tv-player"
    }
}
