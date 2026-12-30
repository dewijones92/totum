package com.dewijones92.totum.cast

import android.content.Context
import android.os.SystemClock
import androidx.mediarouter.media.MediaRouter
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.operations.showingEach
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.cast.PlayServices
import com.dewijones92.totum.playback.cast.SessionStartWatch
import com.dewijones92.totum.playback.cast.WhyOnlySound
import com.dewijones92.totum.queue.playCurrentOrNext
import com.dewijones92.totum.queue.playForAScreen
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastStatusCodes
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

object CastTarget {

    private val current = MutableStateFlow<CastScreen?>(null)

    val screens: StateFlow<CastScreen?> = current

    val starts = CastStarts(SystemClock::elapsedRealtime)

    val device: StateFlow<String?> = starts.device

    val screen: CastScreen? get() = current.value

    @Volatile private var appContext: Context? = null

    @Volatile private var lastRoute: MediaRouter.RouteInfo? = null

    private val startWatch = SessionStartWatch { device, waitedMs -> nothingHappened(device, waitedMs) }

    private val routes = object : MediaRouter.Callback() {
        override fun onRouteSelected(
            router: MediaRouter,
            route: MediaRouter.RouteInfo,
            reason: Int,
        ) {
            val context = appContext ?: return
            val merged = runCatching { CastContext.getSharedInstance(context).mergedSelector }.getOrNull()
            if (route.isDefault || merged == null || !route.matchesSelector(merged)) return
            lastRoute = route
            Diag.log(
                "cast",
                "dewidebug the cast route ${route.name} (${route.id}) was selected (reason $reason); " +
                    "waiting ${SessionStartWatch.WAIT_MS}ms for the Cast framework to say anything about a session " +
                    "[${aboutItself(route)}]",
            )
            starts.chosen(route.name, route.id)
            startWatch.routeSelected(route.name)
        }
    }

    private fun nothingHappened(device: String, waitedMs: Long) {
        val context = appContext
        val castContext = context?.let { runCatching { CastContext.getSharedInstance(it) }.getOrNull() }
        Diag.warn(
            "cast",
            "dewidebug the cast route $device was selected ${waitedMs}ms ago and the Cast framework has said nothing " +
                "(no session starting, started or failed) [castState=${castContext?.castState ?: "no Cast context"} " +
                "currentSession=${castContext?.sessionManager?.currentCastSession != null} " +
                "${context?.let(PlayServices::describe) ?: "no context"}]",
        )
        Diag.saveTrail("cast-drop", "route $device selected, no session callback in ${waitedMs}ms")
        starts.saidNothing(device)
    }

    private fun aboutItself(route: MediaRouter.RouteInfo): String = runCatching {
        val tv = CastDevice.getFromBundle(route.extras)
        "the route says: connection=${route.connectionState} enabled=${route.isEnabled} type=${route.deviceType} " +
            "model=${tv?.modelName} version=${tv?.deviceVersion} onLocalNetwork=${tv?.isOnLocalNetwork}"
    }.getOrElse { "the route says nothing that can be read (${it.javaClass.simpleName})" }

    private fun reasonFor(error: Int): String {
        val reason = runCatching {
            appContext?.let { CastContext.getSharedInstance(it).getCastReasonCodeForCastStatusCode(error) }
        }.getOrNull()
        return "code ${CastCodes.name(error)}, reason ${reason?.let(CastCodes::reason) ?: "not given"}"
    }

    private val listener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            startWatch.sessionCallback()
            casting(session, "started")
        }
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            startWatch.sessionCallback()
            casting(session, "resumed (was suspended=$wasSuspended)")
        }
        override fun onSessionEnded(session: CastSession, error: Int) {
            val code = CastCodes.name(error)
            Diag.log("cast", "session ENDED on ${deviceOf(session)}: code $code")
            if (error != CastStatusCodes.SUCCESS) Diag.saveTrail("cast-drop", "session ended with code $code")
            stopped("ended (code $code)")
        }
        override fun onSessionSuspended(session: CastSession, reason: Int) {
            val why = CastCodes.suspendedReason(reason)
            Diag.warn("cast", "session SUSPENDED on ${deviceOf(session)}: reason $why; the TV may still be playing")
            Diag.saveTrail("cast-drop", "session suspended, reason $why")
        }
        override fun onSessionStarting(session: CastSession) {
            startWatch.sessionCallback()
            Diag.log("cast", "session starting on ${deviceOf(session)}")
            starts.sessionStarting(session, nameOf(session))
        }
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            startWatch.sessionCallback()
            val why = reasonFor(error)
            Diag.warn("cast", "session START FAILED on ${deviceOf(session)}: $why")
            Diag.saveTrail("cast-drop", "session failed to start with $why")
            starts.failed(session, why)
            stopped("failed to start ($why)")
        }
        override fun onSessionEnding(session: CastSession) =
            Diag.log("cast", "session ending on ${deviceOf(session)}: connected=${session.isConnected}")
        override fun onSessionResuming(session: CastSession, sessionId: String) {
            startWatch.sessionCallback()
            Diag.log("cast", "session resuming on ${deviceOf(session)}")
        }
        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            startWatch.sessionCallback()
            val why = reasonFor(error)
            Diag.warn("cast", "session RESUME FAILED on ${deviceOf(session)}: $why")
            Diag.saveTrail("cast-drop", "session failed to resume with $why")
            val name = nameOf(session)
            starts.notPickedUp(name, name?.let(::routeIdOf), why)
            stopped("failed to resume ($why)")
        }
    }

    fun pretendTo(screen: CastScreen?) {
        Diag.log("cast", "dewidebug debug: the app now treats the cast target as ${screen?.label ?: "the phone"}")
        current.value = screen
        starts.pretend(screen?.let { "stand-in ${it.model}" })
    }

    private fun routeIdOf(name: String): String? =
        appContext?.let(MediaRouter::getInstance)?.routes?.firstOrNull { it.name == name }?.id

    private fun nameOf(session: CastSession): String? = session.castDevice?.friendlyName ?: lastRoute?.name

    private fun deviceOf(session: CastSession): String =
        "${session.castDevice?.friendlyName ?: "an unknown device"} (${session.castDevice?.modelName ?: "?"})"

    fun watch(context: Context) {
        appContext = context.applicationContext
        runCatching {
            val castContext = CastContext.getSharedInstance(context)
            val sessions = castContext.sessionManager
            sessions.currentCastSession?.let { casting(it, "already running") }
            sessions.addSessionManagerListener(listener, CastSession::class.java)
            castContext.mergedSelector?.let { MediaRouter.getInstance(context).addCallback(it, routes) }
            Diag.log("cast", "dewidebug Cast is available in the app [${PlayServices.describe(context)}]")
        }.onFailure {
            Diag.warn(
                "cast",
                "Cast is not available on this device; formats stay the phone's [${PlayServices.describe(context)}]",
                it,
            )
        }
    }

    private fun casting(session: CastSession, how: String) {
        val chosen = CastScreen.of(session.castDevice?.modelName)
        current.value = chosen
        starts.connected(session, nameOf(session))
        Diag.log("cast", "session $how on ${session.castDevice?.friendlyName}: formats for ${chosen.label}")
    }

    private fun stopped(how: String) {
        if (current.value != null) Diag.log("cast", "session $how: formats are the phone's again")
        current.value = null
        starts.ended()
    }
}

internal fun MediaRouter.selectAfresh(route: MediaRouter.RouteInfo) {
    val stuck = route.isSelected && CastTarget.device.value == null && !CastTarget.starts.underWay
    Diag.log("cast", "dewidebug selecting ${route.name} (${route.id}) [it was selected with no session=$stuck]")
    if (stuck) unselect(MediaRouter.UNSELECT_REASON_STOPPED)
    selectRoute(route)
}

fun startCastScreens(container: AppContainer, context: Context) {
    CastTarget.watch(context)
    container.applicationScope.launch {
        container.playbackController.screenWantsAnItem.collect {
            if (container.playbackController.nearbyDeviceName.value != null) {
                container.playbackQueue.playCurrentOrNext("nearby TV connected with nothing loaded")
            } else {
                container.playbackQueue.playForAScreen(container.playbackController::playOnScreen)
            }
        }
    }
    CastMoves(
        container
    ) { onTv -> context.getString(if (onTv) R.string.cast_moving_to_tv else R.string.cast_moving_to_phone) }
        .start()
    PictureFollowsTheDevice(
        playsOn = container.playbackController.playsOn,
        queue = container.playbackQueue,
        castMoves = { CastTarget.screen != null },
        itemOnItsWay = { container.nearbyDevices.itemOnItsWay },
        scope = container.applicationScope,
    ).start()
    container.applicationScope.tellWhyOnlySound(container.playbackQueue, WhyOnlySound::tell)
    container.applicationScope.launch {
        container.playbackController.wentAway.filterNotNull().filterNot { it.wasOver }.collect {
            container.teller.wentWell(context.getString(R.string.cast_went_away, it.device), "cast")
        }
    }
}

private class CastMoves(private val container: AppContainer, private val moving: (Boolean) -> String) {
    private val lastOnPhone = AtomicReference<PlaybackState?>(null)
    private val lastOnTv = AtomicReference<PlaybackState?>(null)
    private val states get() = container.playbackController.state
    private val playsOn get() = container.playbackController.playsOn

    fun start() {
        container.applicationScope.launch {
            states.filterNotNull().collect { (if (it.onCastDevice) lastOnTv else lastOnPhone).set(it) }
        }
        container.applicationScope.launch {
            CastTarget.screens.map { it != null }.distinctUntilChanged().drop(1).collect { onTv ->
                if (!onTv && leftForAnotherDevice(playsOn)) {
                    val plays = playsOn.value?.way
                    Diag.log("cast", "dewidebug a Chromecast's session ended while $plays plays: nothing moves")
                } else {
                    container.operations.showingEach(CAST_MOVE_KEY, moving(onTv)) { moved(onTv) }
                }
            }
        }
    }

    private suspend fun moved(onTv: Boolean) {
        val before = (if (onTv) lastOnPhone else lastOnTv).get() ?: return movedFrom(onTv, before = null)
        container.playbackController.jumps.during(before.itemId, "move between phone and TV") {
            movedFrom(onTv, before)
        }
    }

    private suspend fun movedFrom(onTv: Boolean, before: PlaybackState?) {
        val where = if (onTv) "the TV" else "the phone"
        if (onTv && replayedAtOnce(where, before)) return
        val settled = withTimeoutOrNull(HANDOVER_WAIT_MS) {
            states.first { it != null && it.onCastDevice == onTv && !it.castLoading }
        }
        val state = settled ?: states.value ?: before
        if (state == null) {
            Diag.log("cast", "moved to $where with nothing played yet; nothing to replay")
            return
        }
        val from = if (onTv) before else asItWaits(before, container.playbackController.wentAway.value)
        when (afterTheMove(state, onTv, container.songVolumes.playsTheOtherFile(state.itemId))) {
            AfterTheMove.NOTHING -> Diag.log(
                "cast",
                "moved to $where with ${state.itemId.value} " +
                    "(${state.kind}, live=${state.live}, ended=${state.hasEnded}); " +
                    "nothing to replay",
            )
            AfterTheMove.REPLAY -> replay(where, state, from, settled != null)
            AfterTheMove.REPLAY_UNLESS_RIGHT ->
                if (!alreadyRightForTheTv(state.itemId)) replay(where, state, from, settled != null)
        }
    }

    private suspend fun replay(where: String, state: PlaybackState, before: PlaybackState?, settled: Boolean) {
        val positionMs = before?.takeIf { it.itemId == state.itemId }?.positionMs ?: state.positionMs
        Diag.log(
            "cast",
            "moved to $where (player settled=$settled, item=${state.itemId.value} at ${positionMs}ms, " +
                "${before?.positionMs}ms before the move, the new player at ${state.positionMs}ms); " +
                "replaying with streams for $where (${CastTarget.screen?.label ?: "this phone"})",
        )
        val replayed = container.playbackQueue.replayCurrent(positionMs, expected = state.itemId, askedBy = "cast-move")
        val resume = before?.wantsToPlay == true
        Diag.log(
            "cast",
            "replay for $where=$replayed; was playing before the move=${before?.wantsToPlay}, " +
                "resuming it ourselves=$resume",
        )
        if (resume) container.playbackController.setPlaying(true)
    }

    private suspend fun replayedAtOnce(where: String, before: PlaybackState?): Boolean {
        val replayable = before?.takeIf { it.replayable } ?: return false
        val beyond = streamBeyondTheTv() ?: return false
        Diag.log("cast", "${replayable.itemId.value}: the phone's stream is $beyond; replaying for the TV at once")
        replay(where, replayable, replayable, settled = false)
        return true
    }

    private fun streamBeyondTheTv(): String? {
        val screen = CastTarget.screen ?: return null
        val quality = container.videoPlaybackLauncher.quality.value
        val playing = quality.options.firstOrNull { it.id == quality.selectedId } ?: return null
        if (quality.listening || screen.canDecode(playing.codec, playing.height)) return null
        return "${QualityLabel.of(playing.height, playing.codec).text}, beyond ${screen.label}"
    }

    private suspend fun alreadyRightForTheTv(item: MediaItemId): Boolean {
        val screen = CastTarget.screen ?: return false
        val quality = container.videoPlaybackLauncher.quality.value
        if (quality.listening) {
            val changed = container.playbackQueue.followTheDevice(container.playbackController.playsOn.value?.device)
            Diag.log("cast", "${item.value} played as sound; it has its picture on the TV now=$changed")
            return true
        }
        val atMost = container.videoPlaybackLauncher.atMostThere() ?: Int.MAX_VALUE
        val best = screen.bestOf(quality.options.map { it.codec to it.height }).coerceAtMost(atMost)
        val sent = withTimeoutOrNull(SENT_WAIT_MS) {
            states.first {
                it != null && it.itemId == item && (it.castVideoHeight != null || it.castVideoRefused != null)
            }
        }
        val height = sent?.castVideoHeight
        val enough = sent?.castVideoRefused == null && height != null && height >= best
        Diag.log(
            "cast",
            "${item.value} on the TV: sent ${height?.let { "${it}p" } ?: "nothing yet"}, " +
                "refused=${sent?.castVideoRefused}, the TV goes to ${screen.maxHeight}p, " +
                "the best of ${quality.options.size} offered it can show is ${best}p -> " +
                if (enough) "already as good as it gets; no replay" else "replaying for the TV's own formats",
        )
        return enough
    }

    private companion object {
        const val HANDOVER_WAIT_MS = 15_000L
        const val SENT_WAIT_MS = 5_000L
    }
}
