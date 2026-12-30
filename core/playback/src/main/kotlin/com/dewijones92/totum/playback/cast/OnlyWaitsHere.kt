package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/** The item that is on the phone since its device went away. What is played here meanwhile was heard here (ADR 336). */
internal class OnlyWaitsHere : Player.Listener {
    var itemId: String? = null
        private set

    fun since(itemId: String?) {
        this.itemId = itemId
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) itemId = null
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (mediaItem?.mediaId != itemId) itemId = null
    }
}
