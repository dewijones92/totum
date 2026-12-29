package com.dewijones92.totum.playback.cast

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** A player that can hold the item that comes after the one that plays. */
internal interface HoldsTheNext {
    fun addNext(items: List<MediaItem>)

    fun removeItems(from: Int, until: Int)
}

/**
 * Plays on something that is not this phone. Only one that [HoldsTheNext] offers to take another item, so nobody
 * believes that an item waits where it does not.
 */
@UnstableApi
internal abstract class FarPlayer : SimpleBasePlayer(Looper.getMainLooper()) {

    protected fun commandsWith(more: List<Int> = emptyList()): Player.Commands = Player.Commands.Builder().apply {
        farCommandIds(holdsTheNext = this@FarPlayer is HoldsTheNext).forEach(::add)
        more.forEach(::add)
    }.build()

    final override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        (this as HoldsTheNext).addNext(mediaItems.toList())
        return Futures.immediateVoidFuture()
    }

    final override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        (this as HoldsTheNext).removeItems(fromIndex, toIndex)
        return Futures.immediateVoidFuture()
    }
}

internal fun farCommandIds(holdsTheNext: Boolean): List<Int> =
    if (holdsTheNext) SCREEN_COMMAND_IDS + Player.COMMAND_CHANGE_MEDIA_ITEMS else SCREEN_COMMAND_IDS

private val SCREEN_COMMAND_IDS: List<Int> = listOf(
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
    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
    Player.COMMAND_GET_TIMELINE,
    Player.COMMAND_GET_METADATA,
    Player.COMMAND_SET_SPEED_AND_PITCH,
    Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS,
)
