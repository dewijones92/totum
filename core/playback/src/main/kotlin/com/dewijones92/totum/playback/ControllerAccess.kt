package com.dewijones92.totum.playback

import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import androidx.media3.session.SessionCommand
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.NearbyCastSession
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
internal object SessionCommandAccess {

    val buttons: Set<String> = buildSet {
        SkipDirection.entries.forEach { add(it.action) }
        add(ACTION_SWITCH_LISTENING)
        PlaybackNotificationButton.entries.forEach { add(it.action.command) }
    }

    val appOnly: Set<String> = setOf(
        ACTION_SKIP_SILENCE,
        ACTION_SILENT_TAIL,
        ACTION_REWIND_TO,
        ACTION_VOLUME_BOOST,
        ACTION_SILENCE_MODE,
        ACTION_PRELOAD_NEXT,
        ACTION_PICTURE_HANDLED,
        ACTION_USER_SPEED,
        ACTION_SWITCH_BUTTON,
        ACTION_PLAYBACK_CONTEXT,
        ACTION_PLAY_ON_SCREEN,
        ACTION_SHOW_PICTURE_ON_SCREEN,
        ACTION_CLEAR_SCREEN,
        ACTION_SHARE_FILE,
        ACTION_SCREEN_REFRESH,
        NearbyCastSession.ACTION_NEARBY_CONNECT,
        NearbyCastSession.ACTION_NEARBY_DISCONNECT,
        NearbyCastSession.ACTION_NEARBY_ABANDON,
        NearbyCastSession.ACTION_NEARBY_VOLUME,
        NearbyCastSession.ACTION_NEARBY_SOUND,
    ) + (ItemAction.entries.map { it.command } - buttons)

    val screensOwn: List<Int> = listOf(
        Player.COMMAND_SET_MEDIA_ITEM,
        Player.COMMAND_CHANGE_MEDIA_ITEMS,
        Player.COMMAND_SET_VIDEO_SURFACE,
        Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS,
        Player.COMMAND_SET_PLAYLIST_METADATA,
    )

    fun commandsFor(isTheApp: Boolean): Set<String> = if (isTheApp) buttons + appOnly else buttons
}

@UnstableApi
internal class ControllerAccess(private val ownUid: Int = Process.myUid()) {

    private val told = ConcurrentHashMap.newKeySet<String>()
    private var forTheApp: Bundle = Bundle.EMPTY

    fun isOurs(controller: MediaSession.ControllerInfo): Boolean = controller.uid == ownUid

    private fun isTheApp(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
        isOurs(controller) && !session.isMediaNotificationController(controller)

    fun connect(session: MediaSession, controller: MediaSession.ControllerInfo): ConnectionResult {
        val isTheApp = isTheApp(session, controller)
        val commands = SessionCommandAccess.commandsFor(isTheApp)
        val sessionCommands = ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
        commands.forEach { sessionCommands.add(SessionCommand(it, Bundle.EMPTY)) }
        if (!isTheApp) {
            once("connected", controller) {
                Diag.log(TAG, "dewidebug ${controller.packageName} connected with the ${commands.size} button commands")
            }
        }
        return ConnectionResult.AcceptedResultBuilder(session)
            .apply {
                if (isTheApp) setSessionExtras(forTheApp) else setAvailablePlayerCommands(outsidePlayerCommands())
            }
            .setAvailableSessionCommands(sessionCommands.build())
            .build()
    }

    fun tellTheApp(session: MediaSession?, extras: Bundle) {
        forTheApp = extras
        if (session == null) return
        session.connectedControllers
            .filter { isTheApp(session, it) }
            .forEach { session.setSessionExtras(it, extras) }
    }

    fun refusesItems(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean {
        if (isTheApp(session, controller)) return false
        once("items refused", controller) {
            Diag.warn(TAG, "dewidebug refused items from ${controller.packageName}: the app's own screens choose them")
        }
        return true
    }

    fun refuses(session: MediaSession, controller: MediaSession.ControllerInfo, action: String): Boolean {
        if (isTheApp(session, controller) || action in SessionCommandAccess.buttons) return false
        once("refused", controller) {
            Diag.warn(TAG, "dewidebug refused $action from ${controller.packageName}: it is for Totum's own screens")
        }
        return true
    }

    private fun outsidePlayerCommands() = (QueueSkipButtons.notQueueAware + SessionCommandAccess.screensOwn)
        .fold(ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()) { commands, absent -> commands.remove(absent) }
        .build()

    private fun once(what: String, controller: MediaSession.ControllerInfo, say: () -> Unit) {
        if (told.add("$what ${controller.packageName} ${controller.uid}")) say()
    }

    private companion object {
        const val TAG = "session"
    }
}
