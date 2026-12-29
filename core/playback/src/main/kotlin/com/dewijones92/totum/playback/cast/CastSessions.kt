package com.dewijones92.totum.playback.cast

import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener

/** Google Cast's sessions as they come and go, and what plays with them. */
@UnstableApi
internal class CastSessions(
    private val status: CastStatus,
    private val receivers: CastReceiverWatch,
    private val isElsewhere: () -> Boolean,
    /** What plays is to play there, on or paused as it was here unless this says. */
    private val there: (goesOn: Boolean?) -> Unit,
    /** Why it went away by itself, or null when somebody ended it. */
    private val gone: (lost: String?) -> Unit,
) : SessionAvailabilityListener {
    private val link = CastLink()
    private var manager: SessionManager? = null
    private var session: CastSession? = null

    /** To be called before its player is made: the player's own listener lets go of a session once it is ending. */
    fun follow(sessions: SessionManager) {
        manager = sessions
        sessions.addSessionManagerListener(starts, CastSession::class.java)
    }

    fun stop() {
        manager?.removeSessionManagerListener(starts, CastSession::class.java)
        manager = null
    }

    override fun onCastSessionAvailable() {
        val now = manager?.currentCastSession
        session = now
        receivers.attach(now?.remoteMediaClient)
        val device = now?.castDevice
        val name = device?.friendlyName ?: "the TV"
        val screen = CastScreen.of(device?.modelName)
        val showsPictures = device?.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT) ?: true
        status.connected(
            CastTv(name, screen, showsPictures),
            Receiver(name, SendWay.CHROMECAST, device?.modelName, plays = screen.plays()),
        )
        there(if (link.isBack(playsThere = now?.remoteMediaClient?.isPlaying == true)) true else null)
    }

    override fun onCastSessionUnavailable() {
        if (isElsewhere()) {
            Diag.log("cast", "the Cast session ended while another remote player is active; keeping it")
            return
        }
        receivers.detach()
        gone(link.lost(isSuspended = session?.isSuspended == true, isEnding = session?.isDisconnecting == true))
    }

    private val starts = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) = link.starts()
        override fun onSessionEnding(session: CastSession) = link.endsHere()
        override fun onSessionStarted(session: CastSession, id: String) = Unit
        override fun onSessionStartFailed(session: CastSession, error: Int) = Unit
        override fun onSessionEnded(session: CastSession, error: Int) = Unit
        override fun onSessionResuming(session: CastSession, id: String) = Unit
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = Unit
        override fun onSessionResumeFailed(session: CastSession, error: Int) = Unit
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
    }
}
