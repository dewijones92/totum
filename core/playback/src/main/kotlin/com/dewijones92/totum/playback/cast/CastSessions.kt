package com.dewijones92.totum.playback.cast

import android.os.Handler
import android.os.Looper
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
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import java.util.concurrent.TimeUnit

/** Google Cast's sessions as they come and go, and what plays with them. */
@UnstableApi
internal class CastSessions(
    private val status: CastStatus,
    private val receivers: CastReceiverWatch,
    private val isElsewhere: () -> Boolean,
    /** What plays is to play there. After a link that broke it says what the TV still has. */
    private val there: (OnTheTv?) -> Unit,
    /** Why it went away by itself, or null when somebody ended it. */
    private val gone: (lost: String?) -> Unit,
) : SessionAvailabilityListener {
    private val link = CastLink()
    private val back = LinkIsBack(isElsewhere, there)
    private val left = LeftForAnother(isElsewhere, ::endForAnother)
    private val main = Handler(Looper.getMainLooper())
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
        back.isOver()
        val isBack = link.isBack()
        if (isBack && isElsewhere()) {
            Diag.log("cast", "dewidebug the link to the TV is back, but another device was chosen meanwhile: let go")
            now?.let(::letGo)
            return
        }
        receivers.attach(now?.remoteMediaClient)
        val device = now?.castDevice
        val name = device?.friendlyName ?: "the TV"
        val screen = CastScreen.of(device?.modelName)
        val showsPictures = device?.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT) ?: true
        status.connected(
            CastTv(name, screen, showsPictures),
            Receiver(name, SendWay.CHROMECAST, device?.modelName, plays = screen.plays()),
        )
        val client = now?.remoteMediaClient
        if (isBack && client != null) back.ask { answer -> askWhatItHas(client, answer) } else there(null)
    }

    /**
     * A session that stays would count as chosen, and choosing that TV later would then change nothing. What the TV
     * plays goes on. Not at once, because the framework is still telling its listeners that the session is back.
     */
    private fun letGo(resumed: CastSession) {
        main.post { manager?.takeIf { it.currentCastSession === resumed && isElsewhere() }?.endCurrentSession(false) }
    }

    /** To be called when the item is on its new player, so that the end of the session moves nothing. */
    fun handedOver(wasOnAChromecast: Boolean) = left.handedOver(wasOnAChromecast)

    /** The receiver is stopped as well, so that it does not play beside the other device. */
    private fun endForAnother() {
        val open = manager?.takeIf { it.currentCastSession != null }
        Diag.log(
            "cast",
            "dewidebug the item went from the Chromecast to another device, so its session is ended: it stops " +
                "there, and can be chosen again [was open=${open != null}]",
        )
        open?.endCurrentSession(true)
    }

    /** Its last word is from before the link broke, and the client only reckons on from that. */
    private fun askWhatItHas(client: RemoteMediaClient, told: (OnTheTv?) -> Unit) {
        client.requestStatus().setResultCallback(
            { answer ->
                val has = OnTheTv(client.mediaInfo?.contentId, client.approximateStreamPosition, client.isPlaying)
                Diag.log("cast", "dewidebug the link to the TV is back: answered=${answer.status.isSuccess} $has")
                told(has.takeIf { answer.status.isSuccess })
            },
            ASK_S,
            TimeUnit.SECONDS,
        )
    }

    override fun onCastSessionUnavailable() {
        receivers.detach()
        back.isOver()
        val over = session
        session = null
        if (isElsewhere()) {
            Diag.log("cast", "the Cast session ended while another remote player is active; keeping it")
            return
        }
        val lost = link.lost(isSuspended = over?.isSuspended == true, isEnding = over?.isDisconnecting == true)
        gone(lost)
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

    private companion object {
        const val ASK_S = 5L
    }
}
