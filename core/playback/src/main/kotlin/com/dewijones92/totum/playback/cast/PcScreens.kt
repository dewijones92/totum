package com.dewijones92.totum.playback.cast

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.SkipDirection
import java.io.File
import java.math.BigInteger
import java.security.SecureRandom

internal class ScreenSession(
    val phone: Player,
    val switchTo: (Player) -> Unit,
    val current: () -> Player?,
    val hasItem: () -> Boolean,
    val wantsAnItem: () -> Unit,
    val skip: (SkipDirection, String) -> Unit,
)

@UnstableApi
internal class PcScreens(
    private val streams: CastStreams,
    private val status: CastStatus,
    private val key: String,
    page: () -> ByteArray,
    private val session: ScreenSession,
) {
    private val main = Handler(Looper.getMainLooper())
    private val link = ScreenLink(key, page, queue = { ScreenQueues.current })
    private val screen = ScreenPlayer(link, streams::urlForScreen)
    val player: TimeMappedCastPlayer = TimeMappedCastPlayer(screen, streams::timelineFor)

    init {
        streams.screens = link
        screen.follow()
        link.onScreensChanged = { present -> status.screens(present) }
        link.onWatch = { id -> main.post { watch(id) } }
        link.onSeek = { id, positionMs -> main.post { seek(id, positionMs) } }
        link.onCommand = { id, command -> main.post { control(id, command) } }
        announcePage("the PC screen page is served at")
    }

    private fun control(id: String, command: ScreenTransportCommand) {
        val target = session.current()
        if (target == null) {
            Diag.warn(TAG, "dewidebug ${command.words} from the PC screen page ($id): no player yet; nothing done")
            return
        }
        Diag.log(
            TAG,
            "dewidebug ${command.words} from the PC screen page ($id) on the ${whoPlays(target)} " +
                "[before: playWhenReady=${target.playWhenReady} state=${target.playbackState} " +
                "position=${target.currentPosition}ms item=${target.currentMediaItem?.mediaId ?: "none"}]",
        )
        command.runOn(transportOn(target))
    }

    private fun whoPlays(target: Player): String = when {
        target === player -> "PC screen ${screen.screenId}"
        target === session.phone -> "phone"
        else -> "TV or speaker"
    }

    private fun transportOn(target: Player) = object : ScreenTransport {
        override fun playPause() {
            Util.handlePlayPauseButtonAction(target)
        }

        override fun back() = target.seekBack()

        override fun forward() = target.seekForward()

        override fun seekTo(positionMs: Long) = target.seekTo(positionMs)

        override fun skip(next: Boolean) =
            session.skip(if (next) SkipDirection.NEXT else SkipDirection.PREVIOUS, "the PC screen page")
    }

    fun refreshPage() = announcePage("screen page address refreshed:")

    private fun announcePage(what: String) {
        val base = streams.serveScreens()
        val page = base?.let { ScreenAddress.pageUrl(it, key) }
        status.screenPage(page)
        val relayed = base != null && CastAddress.isRelay(base)
        val route = if (relayed) "the home server's relay" else "the phone's own address"
        val shown = page?.substringBefore('#') ?: "no Wi-Fi address yet"
        Diag.log(TAG, "$what $shown [base=${base ?: "none"} via $route]")
    }

    fun watch(id: String) {
        val hadItem = session.hasItem()
        Diag.log(
            TAG,
            "Watch here on screen $id: " + if (hadItem) {
                "moving what the phone has and playing it there"
            } else {
                "the phone has nothing loaded, so the queue is asked for its current item"
            },
        )
        play(id)
        if (hadItem) player.play() else session.wantsAnItem()
    }

    fun seek(id: String, tvPositionMs: Long) {
        val screenIsActive = session.current() === player
        if (!screenIsActive || screen.screenId != id) {
            Diag.log(
                TAG,
                "dewidebug the seek bar on screen $id asked for ${tvPositionMs}ms, but that screen is not the one " +
                    "playing (screen player active=$screenIsActive, active screen=${screen.screenId}); ignored",
            )
            return
        }
        Diag.log(TAG, "the seek bar on screen $id: ${tvPositionMs}ms")
        screen.seekTo(tvPositionMs)
    }

    fun observe(source: Player) = source.addListener(
        object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (player === session.current()) nowPlaying(player)
            }
        },
    )

    fun nowPlaying(source: Player) {
        val item = source.currentMediaItem
        val title = source.mediaMetadata.title ?: item?.mediaMetadata?.title
        link.nowPlaying = item?.let {
            NowPlaying(
                title = title?.toString() ?: it.mediaId,
                by = (source.mediaMetadata.artist ?: it.mediaMetadata.artist)?.toString(),
                playing = source.isPlaying,
                onScreen = screen.screenId.takeIf { source === player },
                positionMs = source.currentPosition,
                durationMs = source.duration.takeIf { it != C.TIME_UNSET && it > 0 },
                atMs = System.currentTimeMillis(),
                speed = source.playbackParameters.speed,
            )
        }
    }

    fun play(id: String?) {
        if (id.isNullOrBlank()) {
            Diag.log(TAG, "back to the phone from screen ${screen.screenId}; its streams and locks are let go")
            status.connected(null)
            session.switchTo(session.phone)
            streams.stopAll()
            return
        }
        val named = link.present().firstOrNull { it.id == id }
        val from = screen.screenId
        if (session.current() === player && from != null && from != id) {
            Diag.log(
                TAG,
                "moving from screen $from to $id: the first screen stops, the second takes the item and its place"
            )
            session.switchTo(session.phone)
        }
        screen.screenId = id
        status.connected(CastTv(named?.name ?: "the PC", screenProfile(named)))
        Diag.log(TAG, "playing on screen ${named?.name} ($id) [codecs=${named?.codecs}]")
        session.switchTo(player)
    }

    fun showPicture(id: String?, path: String?, title: String) {
        val screenId = id?.takeIf { it.isNotBlank() }
        val file = path?.takeIf { it.isNotBlank() }?.let(::File)
        if (screenId == null || file == null) {
            Diag.warn(TAG, "dewidebug show a picture: screen=$id path=$path is not enough to show anything")
            return
        }
        val named = link.present().firstOrNull { it.id == screenId }
        if (named == null) {
            Diag.warn(TAG, "dewidebug show ${file.name}: screen $screenId is not present (gone or never said hello)")
            return
        }
        val url = streams.sharePicture(file)
        if (url == null) {
            Diag.warn(TAG, "dewidebug show ${file.name} on ${named.name}: the picture could not be shared")
            return
        }
        if (session.current() === player) player.pause()
        Diag.log(TAG, "dewidebug showing ${file.name} on ${named.name} ($screenId) as ${url.substringBefore('?')}")
        link.send(screenId, showPictureCommand(url, title))
    }

    fun clear(id: String?) {
        val screenId = id?.takeIf { it.isNotBlank() }
            ?: return Diag.warn(TAG, "dewidebug clear a screen: no screen named")
        Diag.log(TAG, "dewidebug clearing the picture on screen $screenId")
        link.send(screenId, """{"do":"stop"}""")
    }

    companion object {
        private const val TAG = "screen"
        private const val KEY = "key"
        private const val KEY_BITS = 128
        private const val KEY_RADIX = 36

        fun keyIn(prefs: SharedPreferences): String {
            prefs.getString(KEY, null)?.let { return it }
            val key = BigInteger(KEY_BITS, SecureRandom()).toString(KEY_RADIX)
            prefs.edit { putString(KEY, key) }
            return key
        }
    }
}
