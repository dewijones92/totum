package com.dewijones92.totum.playback.cast

import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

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
    private val sendAgain = mutableListOf<Pair<Player, (mediaId: String) -> Unit>>()

    init {
        streams.onFallingBehind = { id ->
            main.post { sendAgain.firstOrNull { it.first === playsNow() }?.second?.invoke(id) }
        }
    }

    fun on(player: Player, sentItem: () -> MediaItem? = { null }): CastStepDownWatch {
        val watch = CastStepDownWatch(
            player,
            streams::stepDown,
            sentItem = sentItem,
            anotherWay = source::anotherWay,
            lookAtTheSource = source::look,
        )
        player.addListener(watch)
        whenTooSlow(player, watch::phoneFellBehind)
        return watch
    }

    fun whenTooSlow(player: Player, sendsAgain: (mediaId: String) -> Unit) {
        sendAgain += player to sendsAgain
    }
}
