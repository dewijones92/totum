package com.dewijones92.totum.playback.cast

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.playback.cast.control.PageFailure
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

@Suppress("TooManyFunctions")
@UnstableApi
internal class ScreenPlayer(
    private val link: ScreenLink,
    private val urlFor: (MediaItem) -> RoutedStream?,
    private val now: () -> Long = System::currentTimeMillis,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var screenId: String? = null

    private var items: List<MediaItem> = emptyList()
    private var index = 0
    private var prepared = false
    private var wantsToPlay = false
    private var parameters = PlaybackParameters.DEFAULT
    private var tracks = TrackSelectionParameters.DEFAULT
    private val place = PagePlace(now, goodbyeAtMs = ::goodbyeAtMs)
    private val report: ScreenReport? get() = place.latest
    private var loads = 0L
    private val stale = StaleReports(now)
    private var refusedLoad = 0L

    var onRefused: (why: String) -> Unit = {}
    var onBroke: (why: String) -> Unit = {}

    fun follow() {
        link.onReport = { id, latest ->
            if (id == screenId) {
                main.post {
                    if (reportIsCurrent(latest.load, loads)) {
                        val ignored = stale.current()
                        if (ignored > 0) {
                            Diag.log(TAG, "the page reports load $loads again after $ignored stale report(s)")
                        }
                        place.heard(latest)
                        tellARefusal(latest)
                    } else {
                        val verdict = stale.stale(latest.load, loads)
                        verdict.lines.forEach { Diag.log(TAG, it) }
                        if (verdict.resend) sendLoad()
                    }
                    invalidateState()
                }
            }
        }
    }

    private fun goodbyeAtMs(): Long? = screenId?.let(link::screen)?.byeAtMs?.takeIf { it != 0L }

    fun saidGoodbye(atMs: Long) {
        place.saidGoodbye(atMs)
        invalidateState()
    }

    /** What counts as playing changes with the time alone once a page falls silent. */
    fun look() = invalidateState()

    /** For a page that is gone for good. Returns what it last said, for the log. */
    fun staysWhereItWasHeard(): String =
        place.staysWhereItWasHeard(parameters.speed, lengthMs()).also { invalidateState() }

    private fun lengthMs(): Long? = items.getOrNull(index)?.mediaMetadata?.durationMs

    private fun tellARefusal(latest: ScreenReport) {
        val failure = latest.error?.let(PageFailure::read) ?: return
        if (latest.load == null || refusedLoad == loads) return
        refusedLoad = loads
        val why = failure.words().why
        if (failure.kind == PageFailure.Kind.FORMAT) onRefused(why) else onBroke(why)
    }

    override fun getState(): State {
        val current = items.getOrNull(index)
        val builder = State.Builder()
            .setAvailableCommands(screenCommands())
            .setSeekBackIncrementMs(SeekSteps.BACK_MS)
            .setSeekForwardIncrementMs(SeekSteps.FORWARD_MS)
            .setPlayWhenReady(wantsToPlay, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(parameters)
            .setTrackSelectionParameters(tracks)
            .setPlaybackState(playbackState(current))
            .setPlaybackSuppressionReason(
                if (place.isUnheard) {
                    Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT
                } else {
                    Player.PLAYBACK_SUPPRESSION_REASON_NONE
                },
            )
        if (current != null) {
            builder.setPlaylist(
                items.mapIndexed { i, item ->
                    MediaItemData.Builder(item.mediaId.ifBlank { "screen-$i" })
                        .setMediaItem(item)
                        .setDurationUs(item.mediaMetadata.durationMs?.times(MICROS_PER_MS) ?: C.TIME_UNSET)
                        .build()
                },
            )
                .setCurrentMediaItemIndex(index)
                .setContentPositionMs(PositionSupplier { positionNow() })
        }
        return builder.build()
    }

    private fun playbackState(current: MediaItem?): Int {
        val latest = report
        return when {
            !prepared || current == null -> Player.STATE_IDLE
            latest == null -> Player.STATE_BUFFERING
            latest.ended -> Player.STATE_ENDED
            latest.buffering -> Player.STATE_BUFFERING
            else -> Player.STATE_READY
        }
    }

    private fun positionNow(): Long = place.reachedMs(parameters.speed, lengthMs())

    override fun handleSetMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        items = mediaItems.toList()
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        place.askFor(startPositionMs.takeIf { it != C.TIME_UNSET } ?: 0L)
        if (prepared) load()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        prepared = true
        load()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        wantsToPlay = playWhenReady
        tell(if (playWhenReady) """{"do":"play"}""" else """{"do":"pause"}""")
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val asked = (positionMs.takeIf { it != C.TIME_UNSET } ?: 0L).coerceAtLeast(0)
        place.askFor(asked)
        if (mediaItemIndex != index && mediaItemIndex in items.indices) {
            index = mediaItemIndex
            load()
        } else {
            tell("""{"do":"seek","pos":$asked}""")
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        parameters = playbackParameters
        tell("""{"do":"rate","rate":${playbackParameters.speed}}""")
        return Futures.immediateVoidFuture()
    }

    override fun handleSetTrackSelectionParameters(
        trackSelectionParameters: TrackSelectionParameters,
    ): ListenableFuture<*> {
        tracks = trackSelectionParameters
        val language = captionsWanted(trackSelectionParameters)
        Diag.log(TAG, "captions on the screen -> ${language ?: "off"}")
        tell(subsCommand(language))
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        prepared = false
        place.forget()
        tell("""{"do":"stop"}""")
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        tell("""{"do":"stop"}""")
        return Futures.immediateVoidFuture()
    }

    private fun load() {
        loads++
        stale.current()
        sendLoad()
    }

    private fun sendLoad() {
        val item = items.getOrNull(index) ?: return
        val stream = urlFor(item)
        if (stream == null) {
            Diag.warn(
                TAG,
                "${item.mediaId}: nothing the screen can play (not on Wi-Fi, or no stream yet) [load=$loads]"
            )
            return
        }
        val title = item.mediaMetadata.title?.toString().orEmpty()
        Diag.log(
            TAG,
            "${item.mediaId}: load $loads sent to the screen from " +
                if (stream.direct) "the home server's public link" else "this phone",
        )
        tell(
            loadCommand(
                ScreenLoad(loads, stream, positionNow(), wantsToPlay, parameters.speed, title, captionsWanted(tracks)),
            ),
        )
    }

    private fun tell(command: String) {
        val id = screenId ?: return Diag.warn(TAG, "no screen to tell: $command")
        link.send(id, command)
    }

    private companion object {
        const val TAG = "screen"
        const val MICROS_PER_MS = 1_000L
    }
}

internal val SCREEN_COMMAND_IDS: List<Int> = listOf(
    Player.COMMAND_PLAY_PAUSE,
    Player.COMMAND_PREPARE,
    Player.COMMAND_STOP,
    Player.COMMAND_RELEASE,
    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_PREVIOUS,
    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
    Player.COMMAND_SEEK_TO_NEXT,
    Player.COMMAND_SEEK_TO_MEDIA_ITEM,
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
    Player.COMMAND_SET_MEDIA_ITEM,
    Player.COMMAND_CHANGE_MEDIA_ITEMS,
    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
    Player.COMMAND_GET_TIMELINE,
    Player.COMMAND_GET_METADATA,
    Player.COMMAND_SET_SPEED_AND_PITCH,
    Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS,
)

@UnstableApi
private fun screenCommands(): Player.Commands =
    Player.Commands.Builder().apply { SCREEN_COMMAND_IDS.forEach(::add) }.build()

internal fun captionsWanted(parameters: TrackSelectionParameters): String? =
    captionsWanted(parameters.preferredTextLanguages, C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes)

internal fun captionsWanted(preferred: List<String>, textOff: Boolean): String? =
    preferred.firstOrNull()?.takeUnless { textOff }

internal fun subsCommand(language: String?): String =
    if (language == null) """{"do":"subs"}""" else """{"do":"subs","lang":${quoted(language)}}"""
