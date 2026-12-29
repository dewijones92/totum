package com.dewijones92.totum.playback.cast

import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.playback.cast.control.FreshAddressOnce
import com.dewijones92.totum.playback.namedItemId
import kotlin.concurrent.thread

/**
 * What happens when a TV refuses or stops an item, for every player that casts. When this phone converts too slowly,
 * the one that [playsNow] sends its item again, and then there is less to convert.
 */
@UnstableApi
internal class StepDownWatches(
    private val streams: CastStreams,
    private val status: CastStatus,
    private val main: Handler,
    private val playsNow: () -> Player?,
) {
    private val freshAddress = FreshAddressOnce()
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
    fun soundGoesThere(): SoundGoesThere? {
        val sender = senderNow() ?: return null
        val player = sender.player
        val plays = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        val id = namedItemId(player.currentMediaItem, sender.sentItem())?.takeIf { plays } ?: return null
        val leftMs = player.duration.takeIf { it > 0 }?.minus(player.currentPosition)
        return SoundGoesThere(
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
            anotherWay = ::anotherWay,
            lookAtTheSource = ::newAddress,
            leaveItsPieces = { streams.leaveItsPieces(it, tvMs = 0) },
        )
        player.addListener(watch)
        add(Sender(player, watch::phoneFellBehind, watch::sendOnceMore, sentItem, fetchSoundAgain))
        return watch
    }

    fun add(sender: Sender) {
        senders += sender
    }

    /** The question may wait for the source, so it is never asked on the main thread. */
    private fun anotherWay(id: String, then: (sent: String?) -> Unit) {
        thread(name = "cast-refused", isDaemon = true) {
            val sent = streams.refusedThere(id)
            main.post { then(sent) }
        }
    }

    /** An address that ran out is asked for anew, by the app, that knows where the item came from. */
    private fun newAddress(id: String, atMs: Long) {
        thread(name = "cast-source", isDaemon = true) {
            val trouble = streams.sourceTrouble(id)
            val asks = trouble?.reason == Reason.ADDRESS_RAN_OUT && freshAddress.isDue(id)
            Diag.log("cast", "dewidebug $id: the source ${trouble?.why ?: "answers"}; a new address is asked for=$asks")
            trouble?.let { status.sendings(id)?.failed(StepKind.PLAYING, it.onTheCard, id) }
            if (asks && trouble != null) {
                status.nearbyRefused(
                    NearbyRefusal(id, trouble.why, atMs, mayMoveOn = false, wantsANewAddress = true),
                )
            }
        }
    }
}
