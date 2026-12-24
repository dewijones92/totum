package com.dewijones92.totum.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.dewijones92.totum.common.Diag

internal class NamedByTotum(
    private val casting: () -> Boolean,
    private val sentLast: () -> MediaItem?,
) {
    private var crowdedLogged = false

    fun idOf(player: Player): String? {
        val item = player.currentMediaItem ?: return null
        item.mediaId.ifBlank { null }?.let { return it }
        val remote = player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
        return if (remote && casting()) standInFor(player) else null
    }

    fun standInFor(player: Player): String? {
        if (player.mediaItemCount > 1) {
            if (!crowdedLogged) {
                Diag.log(
                    "cast",
                    "the receiver names nothing and holds ${player.mediaItemCount} items, so Totum cannot say " +
                        "which one plays; nothing is saved or counted as ended for it until one is named",
                )
                crowdedLogged = true
            }
            return null
        }
        crowdedLogged = false
        return sentLast()?.mediaId
    }
}
