package com.dewijones92.totum.tv

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvLoad
import com.dewijones92.totum.playback.cast.tv.TvPlayer
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
internal class ExoTvPlayer(
    private val context: Context,
    private val volume: TvVolume,
    private val show: (then: (Boolean) -> Unit) -> Unit,
) : TvPlayer {
    private class Seen(val now: TvPlayerNow, val atMs: Long, val rate: Float)

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var phone: String? = null

    @Volatile private var seen = Seen(TvPlayerNow(), 0L, 1f)

    private var loaded: TvLoad? = null
    private var failure: TvFailure? = null
    private var opening = false
    private var wanted = false

    override var onChange: () -> Unit = {}

    var exo by mutableStateOf<ExoPlayer?>(null)
        private set

    private val putAway = Runnable {
        Diag.log(TAG, "dewidebug nothing plays, so the player is put away")
        exo?.release()
        exo = null
    }

    private fun player(): ExoPlayer {
        main.removeCallbacks(putAway)
        return exo ?: newPlayer().also { exo = it }
    }

    private fun newPlayer(): ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(phoneOnly()))
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setTargetBufferBytes(bufferBytes(context))
                .setPrioritizeTimeOverSizeThresholds(false)
                .build(),
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .build()
        .apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            this@ExoTvPlayer.volume.applyTo(this)
            addListener(Watcher())
        }

    override fun load(load: TvLoad) = onMain {
        val address = load.url.toUri()
        phone = address.encodedAuthority
        loaded = load
        failure = null
        opening = true
        wanted = load.play
        val exo = player()
        exo.setPlaybackSpeed(load.rate)
        exo.setMediaItem(MediaItem.fromUri(address), load.positionMs)
        exo.playWhenReady = false
        exo.prepare()
        look()
        show { there -> if (loaded === load) opened(there) }
    }

    private fun opened(there: Boolean) {
        opening = false
        if (!there) return fail(TvFailure(TvFailure.Kind.NOT_ON_SCREEN))
        exo?.playWhenReady = wanted
        look()
    }

    override fun play() = onMain {
        wanted = true
        val exo = exo?.takeIf { loaded != null } ?: return@onMain
        if (exo.playbackState == Player.STATE_IDLE && failure == null) exo.prepare()
        if (opening) look() else exo.play()
    }

    override fun pause() = onMain {
        wanted = false
        exo?.pause()
        look()
    }

    override fun seekTo(positionMs: Long) = onMain {
        exo?.seekTo(positionMs)
        look()
    }

    override fun rate(rate: Float) = onMain {
        if (rate > 0f) exo?.setPlaybackSpeed(rate)
        look()
    }

    override fun volume(percent: Int) = onMain {
        volume.set(percent, exo)
        look()
    }

    override fun stop() = onMain {
        loaded = null
        failure = null
        phone = null
        opening = false
        exo?.run {
            stop()
            clearMediaItems()
            main.removeCallbacks(putAway)
            main.postDelayed(putAway, REST_MS)
        }
        look()
    }

    override fun now(): TvPlayerNow {
        val last = seen
        val moved = if (last.now.playing && !last.now.buffering) {
            ((SystemClock.elapsedRealtime() - last.atMs) * last.rate).toLong()
        } else {
            0L
        }
        val position = last.now.positionMs + moved
        return last.now.copy(positionMs = last.now.durationMs?.let(position::coerceAtMost) ?: position)
    }

    private fun onMain(work: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) work() else main.post(work)
    }

    private fun look() {
        val exo = exo
        val state = exo?.playbackState ?: Player.STATE_IDLE
        val length = exo?.duration?.takeIf { it != C.TIME_UNSET && !exo.isCurrentMediaItemLive }
        seen = Seen(
            TvPlayerNow(
                load = loaded?.load ?: 0L,
                positionMs = exo?.currentPosition?.coerceAtLeast(0) ?: 0L,
                durationMs = length,
                playing = wantsToPlay() && state != Player.STATE_ENDED && failure == null,
                buffering = (opening || state == Player.STATE_BUFFERING) && failure == null,
                ended = state == Player.STATE_ENDED && failure == null,
                failure = failure,
                volumePercent = volume.percent(),
            ),
            SystemClock.elapsedRealtime(),
            exo?.playbackParameters?.speed ?: 1f,
        )
        onChange()
    }

    private fun wantsToPlay(): Boolean {
        val exo = exo
        return when {
            exo == null || loaded == null -> false
            opening -> wanted
            else -> exo.playWhenReady && exo.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
        }
    }

    private fun fail(why: TvFailure) {
        if (failure != null) return
        failure = why
        Diag.warn(TAG, "dewidebug load ${loaded?.load} cannot play here: ${why.kind} ${why.detail}")
        exo?.stop()
        look()
    }

    private fun phoneOnly(): DataSource.Factory {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(CONNECT_S, TimeUnit.SECONDS)
            .readTimeout(READ_S, TimeUnit.SECONDS)
            .build()
        val http = OkHttpDataSource.Factory(client)
        return ResolvingDataSource.Factory(http) { asked ->
            if (asked.uri.encodedAuthority != phone) throw IOException("not an address of the phone: ${asked.uri.host}")
            asked
        }
    }

    private inner class Watcher : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = look()

        override fun onTracksChanged(tracks: Tracks) {
            val picture = tracks.cannotPlay(C.TRACK_TYPE_VIDEO)
            val sound = tracks.cannotPlay(C.TRACK_TYPE_AUDIO)
            when {
                picture != null -> fail(TvFailure(TvFailure.Kind.PICTURE, picture))
                sound != null -> fail(TvFailure(TvFailure.Kind.SOUND, sound))
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val format = (error as? ExoPlaybackException)?.rendererFormat
            val kind = when {
                error.errorCode in NETWORK_ERRORS -> TvFailure.Kind.NOT_REACHED
                MimeTypes.isVideo(format?.sampleMimeType) -> TvFailure.Kind.PICTURE
                MimeTypes.isAudio(format?.sampleMimeType) -> TvFailure.Kind.SOUND
                else -> TvFailure.Kind.OTHER
            }
            Diag.warn(TAG, "dewidebug the player stopped: ${error.errorCodeName}", error)
            fail(TvFailure(kind, listOfNotNull(format?.words(), error.errorCodeName).joinToString(" ")))
        }
    }

    private companion object {
        const val TAG = "tv-player"
        const val CONNECT_S = 10L
        const val READ_S = 40L
        const val REST_MS = 10_000L
        const val BUFFER_SHARE = 3
        const val MB = 1024 * 1024
        val NETWORK_ERRORS = 2_000..2_999

        fun bufferBytes(context: Context): Int =
            context.getSystemService(ActivityManager::class.java).memoryClass / BUFFER_SHARE * MB
    }
}

@OptIn(UnstableApi::class)
private fun Tracks.cannotPlay(type: Int): String? {
    if (!containsType(type) || isTypeSupported(type, true)) return null
    return groups.first { it.type == type }.getTrackFormat(0).words()
}

@OptIn(UnstableApi::class)
private fun Format.words(): String =
    listOfNotNull(codecs ?: sampleMimeType, height.takeIf { it > 0 }?.let { "${it}p" }).joinToString(" ")
