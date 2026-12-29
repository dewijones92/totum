package com.dewijones92.totum.playback.cast

import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.playback.namedItemId

/**
 * What happens when a TV refuses or stops an item, for every player that casts. When this phone converts too slowly,
 * the one that [playsNow] sends its item again, and then there is less to convert.
 */
@UnstableApi
internal class StepDownWatches(
    private val streams: CastStreams,
    private val source: SourceQuestions,
    private val main: Handler,
    private val playsNow: () -> Player?,
) {
    private val senders = mutableListOf<Sender>()

    /** One of the players that send to a device, and the ways to send its item again. */
    class Sender(
        val player: Player,
        val whenTooSlow: (mediaId: String) -> Unit,
        val forItsSound: (mediaId: String, plays: Boolean?) -> Unit,
        val sentItem: () -> MediaItem? = { null },
        val fetchSoundAgain: ((why: String) -> Unit)? = null,
    )

    init {
        streams.onFallingBehind = { id -> main.post { senderNow()?.whenTooSlow?.invoke(id) } }
    }

    private fun senderNow(): Sender? = playsNow().let { now -> senders.firstOrNull { it.player === now } }

    /** Null while the phone itself plays, or nothing does. */
    fun playsAndHolds(): PlaysAndHolds? {
        val sender = senderNow() ?: return null
        val player = sender.player
        val plays = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        val id = namedItemId(player.currentMediaItem, sender.sentItem())?.takeIf { plays } ?: return null
        val leftMs = player.duration.takeIf { it > 0 }?.minus(player.currentPosition)
        return PlaysAndHolds(
            PlaysThere(id, player.playWhenReady, player.isPlaying, leftMs),
            sender.fetchSoundAgain,
        ) { sender.forItsSound(id, it) }
    }

    fun on(
        player: Player,
        sentItem: () -> MediaItem? = { null },
        fetchSoundAgain: ((why: String) -> Unit)? = null,
    ): CastStepDownWatch {
        val watch = CastStepDownWatch(
            player,
            streams::stepDown,
            sentItem = sentItem,
            anotherWay = source::anotherWay,
            lookAtTheSource = source::look,
            leaveItsPieces = { streams.leaveItsPieces(it, tvMs = 0) },
        )
        player.addListener(watch)
        add(Sender(player, watch::phoneFellBehind, watch::sendOnceMore, sentItem, fetchSoundAgain))
        return watch
    }

    fun add(sender: Sender) {
        senders += sender
    }
}
