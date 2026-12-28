package com.dewijones92.totum.tv

import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import com.dewijones92.totum.common.Diag

@OptIn(UnstableApi::class)
internal class WatchesThePicture(private val main: Handler, private val onTooSlow: (Format) -> Unit) {
    private val keepsUp = KeepsUp()
    private var exo: ExoPlayer? = null
    private var said = false
    private var logged = false

    private val again = object : Runnable {
        override fun run() {
            look()
            main.postDelayed(this, LOOK_AGAIN_MS)
        }
    }

    fun starts(player: ExoPlayer) {
        stops()
        exo = player
        main.postDelayed(again, LOOK_AGAIN_MS)
    }

    fun jumps() = keepsUp.startAgain()

    fun stops() {
        main.removeCallbacks(again)
        exo = null
        said = false
        logged = false
        keepsUp.startAgain()
    }

    private fun look() {
        val player = exo ?: return
        val counts = player.videoDecoderCounters?.apply { ensureUpdated() }
        val format = player.videoFormat
        val moves = player.isPlaying && player.playbackParameters.speed <= 1f && counts != null && format != null
        val shown = counts?.renderedOutputBufferCount ?: 0
        val slow = keepsUp.tooSlow(SystemClock.elapsedRealtime(), shown, counts?.droppedBufferCount ?: 0, moves)
        val frames = keepsUp.last
        if (frames != null && !logged && moves) {
            logged = true
            val missed = "missed ${frames.missed} of ${frames.all} frames"
            val speed = player.playbackParameters.speed
            Diag.log(TAG, "dewidebug the picture, ${format?.words()}, $missed [speed=$speed]")
        }
        if (slow && !said && format != null) {
            said = true
            val missed = "missed ${frames?.missed} of ${frames?.all} at ${player.currentPosition}ms"
            Diag.warn(TAG, "dewidebug too slow for ${format.words()}: $missed")
            onTooSlow(format)
        }
    }

    private companion object {
        const val TAG = "tv-player"
        const val LOOK_AGAIN_MS = 1_000L
    }
}

@OptIn(UnstableApi::class)
internal class WhoDecodes : AnalyticsListener {
    var isPassedOn = false
        private set

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) = Diag.log(TAG, "dewidebug the picture is decoded by $decoderName")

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
