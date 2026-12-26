package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.playback.namedItemId

/** Says when an item really plays on a device, the same way for every kind of device. */
internal class SendingWatch(
    private val sendings: (mediaId: String) -> SendingRecorder?,
    private val sentItem: () -> MediaItem? = { null },
) : Player.Listener {

    override fun onEvents(player: Player, events: Player.Events) = look(player)

    fun look(player: Player) {
        if (!player.isPlaying) return
        val id = namedItemId(player.currentMediaItem, sentItem()) ?: return
        sendings(id)?.done(StepKind.PLAYING, id)
    }
}
