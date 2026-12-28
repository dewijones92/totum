package com.dewijones92.totum.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvLoad
import com.dewijones92.totum.playback.cast.tv.TvPlayer
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow

@OptIn(UnstableApi::class)
internal class ExoTvPlayer(
    private val context: Context,
    private val volume: TvVolume,
    private val plays: () -> CanPlay? = { null },
    listeners: Array<AudioProcessor> = emptyArray(),
    private val show: (then: (Boolean) -> Unit) -> Unit,
) : TvPlayer {
    private class Seen(val now: TvPlayerNow, val atMs: Long, val rate: Float)

    private val main = Handler(Looper.getMainLooper())
    private val anyWebAddress = AnyWebAddress()
    private val avoided = AvoidedDecoders()
    private val decoders = DecodersInOrder(context, avoided, listeners)
    private val parts = PartsThatPlay(avoided)
    private val whoDecodes = WhoDecodes()
    private val picture = WatchesThePicture(
        main = main,
        onTooSlow = { format ->
            parts.tooSlow(format)
            look()
        },
        onNeverAppears = { format ->
            val gaveUp = listOfNotNull(whoDecodes.picture?.let { format.sampleMimeType.orEmpty() to it })
            val trouble = DecoderTrouble(CannotPlay.Part.PICTURE, format, tooMuch = false, decoders = gaveUp)
            if (exo?.let { parts.goOnAfter(trouble, it) } != true) {
                fail(TvFailure(TvFailure.Kind.DECODER, format.words()))
            }
        },
    )

    @Volatile private var phone: String? = null

    @Volatile private var seen = Seen(TvPlayerNow(), 0L, 1f)

    private var loaded: TvLoad? = null
    private var failure: TvFailure? = null
    private var opening = false
    private var begun = false
    private var wanted = false

    private val isMeantToPlay: Boolean
        get() = when {
            loaded == null -> false
            opening -> wanted
            else -> exo?.run { playWhenReady && playbackSuppressionReason == NOTHING_HOLDS_IT } == true
        }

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
        return exo ?: phoneOnlyPlayer(context, decoders) { phone }.also {
            volume.applyTo(it)
            it.addListener(Watcher())
            it.addAnalyticsListener(whoDecodes)
            exo = it
        }
    }

    override fun load(load: TvLoad) = onMain {
        val address = load.url.toUri()
        phone = address.encodedAuthority.takeUnless { load.anyAddress }
        loaded = load
        failure = null
        opening = false
        begun = false
        wanted = load.play
        val exo = player()
        parts.starts(load, exo)
        picture.starts(exo)
        decoders.speed = load.rate
        exo.setPlaybackSpeed(load.rate)
        exo.playWhenReady = false
        if (load.anyAddress) {
            val source = runCatching { anyWebAddress.sourceOf(load) }
                .onFailure { Diag.warn(TAG, "dewidebug load ${load.load} is of a kind this player lacks", it) }
                .getOrElse { return@onMain fail(TvFailure(TvFailure.Kind.FILE)) }
            exo.setMediaSource(source, load.positionMs)
        } else {
            exo.setMediaItem(MediaItem.fromUri(address), load.positionMs)
        }
        exo.prepare()
        if (load.play) comeToTheFront(load) else look()
    }

    private fun comeToTheFront(load: TvLoad) {
        opening = true
        show { there ->
            if (loaded === load) {
                opening = false
                if (there) exo?.playWhenReady = wanted else fail(TvFailure(TvFailure.Kind.NOT_ON_SCREEN))
                look()
            }
        }
        if (opening) look()
    }

    override fun play() = onMain {
        wanted = true
        val load = loaded?.takeIf { failure == null && !opening } ?: return@onMain look()
        exo?.run { if (playbackState == Player.STATE_IDLE) prepare() }
        comeToTheFront(load)
    }

    override fun pause() = onMain {
        wanted = false
        exo?.pause()
        look()
    }

    override fun seekTo(positionMs: Long) = onMain {
        picture.jumps()
        exo?.seekTo(positionMs)
        look()
    }

    override fun rate(rate: Float) = onMain {
        if (rate > 0f) {
            decoders.speed = rate
            exo?.run {
                setPlaybackSpeed(rate)
                if (rate != 1f && whoDecodes.isPassedOn && playbackState != Player.STATE_IDLE) {
                    Diag.log(TAG, "dewidebug what is passed on cannot be played at $rate, so it is decoded here")
                    stop()
                    prepare()
                }
            }
        }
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
        parts.stops()
        picture.stops()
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
        return last.now.copy(
            positionMs = last.now.durationMs?.let(position::coerceAtMost) ?: position,
            volumePercent = last.now.volumePercent?.takeIf { last.now.load != 0L } ?: volume.percent(),
        )
    }

    override fun canPlay(): CanPlay? = plays()

    private fun onMain(work: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) work() else main.post(work)
    }

    private fun look() {
        val exo = exo
        val state = exo?.playbackState ?: Player.STATE_IDLE
        if (state == Player.STATE_READY && !opening) begun = true
        val length = exo?.duration?.takeIf { it != C.TIME_UNSET && !exo.isCurrentMediaItemLive }
        seen = Seen(
            TvPlayerNow(
                load = loaded?.load ?: 0L,
                positionMs = exo?.currentPosition?.coerceAtLeast(0) ?: 0L,
                durationMs = length,
                playing = isMeantToPlay && state != Player.STATE_ENDED && failure == null,
                buffering = (opening || state == Player.STATE_BUFFERING) && failure == null,
                ended = state == Player.STATE_ENDED && failure == null,
                failure = failure,
                volumePercent = volume.percent(),
                cannot = parts.cannot,
            ),
            SystemClock.elapsedRealtime(),
            exo?.playbackParameters?.speed ?: 1f,
        )
        onChange()
    }

    private fun fail(why: TvFailure) {
        if (failure != null) return
        failure = why
        parts.failed(why)
        picture.stops()
        Diag.warn(TAG, "dewidebug load ${loaded?.load} cannot play here: ${why.kind} ${why.detail}")
        exo?.stop()
        look()
    }

    private inner class Watcher : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = look()

        override fun onTracksChanged(tracks: Tracks) {
            parts.judge(tracks)?.let(::fail)
        }

        override fun onPlayerError(error: PlaybackException) {
            if (failure == null && exo?.let { parts.goOnAfter(error, it) } == true) return look()
            val format = (error as? ExoPlaybackException)?.rendererFormat
            val kind = kindOf(error.errorCode, begun, format?.sampleMimeType, error.cause)
            Diag.warn(
                TAG,
                "dewidebug the player stopped: ${error.errorCodeName} kind=$kind begun=$begun " +
                    "type=${format?.sampleMimeType} codecs=${format?.codecs}",
                error,
            )
            fail(TvFailure(kind, format?.words()?.takeIf { kind in ABOUT_THE_FORMAT } ?: error.errorCodeName))
        }
    }

    private companion object {
        const val TAG = "tv-player"
        const val REST_MS = 10_000L
        const val NOTHING_HOLDS_IT = Player.PLAYBACK_SUPPRESSION_REASON_NONE
        val ABOUT_THE_FORMAT = setOf(TvFailure.Kind.PICTURE, TvFailure.Kind.SOUND, TvFailure.Kind.DECODER)
    }
}
