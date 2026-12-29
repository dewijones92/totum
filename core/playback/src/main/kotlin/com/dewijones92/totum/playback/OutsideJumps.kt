package com.dewijones92.totum.playback

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand

/**
 * Tells the app of a jump that was asked for outside it: the notification, a headset, a watch. The app sees the player
 * move either way, but only the session knows whether a person asked or Totum itself.
 */
@UnstableApi
internal class OutsideJumps(
    private val session: () -> MediaSession?,
    private val controllers: ControllerAccess,
) : Player.Listener {
    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK || old.mediaItemIndex != new.mediaItemIndex) return
        val session = session() ?: return
        val by = session.controllerForCurrentRequest ?: return
        if (!controllers.isTheApp(session, by)) tellTheApp(session)
    }

    /** A page moves the player itself, so there is no request to the session to know it by. */
    fun jumpedOnAPage() {
        session()?.let(::tellTheApp)
    }

    private fun tellTheApp(session: MediaSession) {
        val jump = bundleOf(
            EXTRA_JUMPED_ITEM to session.player.currentMediaItem?.mediaId,
            EXTRA_JUMPED_TO_MS to session.player.currentPosition,
        )
        session.connectedControllers
            .filter { controllers.isTheApp(session, it) }
            .forEach { session.sendCustomCommand(it, SessionCommand(ACTION_JUMPED_OUTSIDE, Bundle.EMPTY), jump) }
    }
}

internal const val ACTION_JUMPED_OUTSIDE: String = "com.dewijones92.totum.JUMPED_OUTSIDE"
internal const val EXTRA_JUMPED_ITEM: String = "jumped_item"
internal const val EXTRA_JUMPED_TO_MS: String = "jumped_to_ms"
