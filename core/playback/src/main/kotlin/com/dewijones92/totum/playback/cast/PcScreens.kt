package com.dewijones92.totum.playback.cast

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.SkipDirection
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import com.dewijones92.totum.playback.cast.tv.PhoneForTvs
import com.dewijones92.totum.playback.cast.tv.ScreenPort
import com.dewijones92.totum.playback.cast.tv.TotumTvControl
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvGuests
import java.io.File
import java.math.BigInteger
import java.net.URI
import java.security.SecureRandom

internal class ScreenSession(
    val phone: Player,
    val switchTo: (Player) -> Unit,
    val current: () -> Player?,
    val hasItem: () -> Boolean = { current()?.currentMediaItem != null },
    val wantsAnItem: () -> Unit,
    val skip: (SkipDirection, String) -> Unit,
    /** A person moved what plays, on a page and so without the session. */
    val jumped: () -> Unit = {},
    /** The device that plays went away by itself. [heard] is what it last said, for the log. */
    val wentAway: (why: String, heard: String?) -> Unit,
)

@UnstableApi
internal class PcScreens(
    private val streams: CastStreams,
    private val status: CastStatus,
    private val key: String,
    page: () -> ByteArray,
    private val session: ScreenSession,
    private val paired: PairedTvs,
) {
    private val main = Handler(Looper.getMainLooper())
    private val guests = TvGuests()
    private val link = ScreenLink(key, page, queue = { ScreenQueues.current }, guest = guests::screenFor)
    private val forTvs = PhoneForTvs(link, guests, screenPort = ::portForTvs)
    private val screen = ScreenPlayer(link, streams::urlForScreen)
    val player: TimeMappedCastPlayer = TimeMappedCastPlayer(screen, streams::timelineFor)
    private val controls = ScreenControls(session, ::whoPlays)
    private val pageGone: (String) -> Unit = { why ->
        if (session.current() === player) {
            session.wentAway(why, screen.staysWhereItWasHeard())
            tellWhichAreHere()
        }
    }
    private val pageWatch = PageWatch(link, later = { ms, look -> main.postDelayed(look, ms) }, onGone = pageGone)

    var onRefused: (why: String) -> Unit by screen::onRefused
    var onBroke: (why: String) -> Unit by screen::onBroke

    init {
        streams.screens = link
        screen.follow()
        val toThePc = link.onReport
        link.onReport = { id, report ->
            toThePc(id, report)
            forTvs.listeners.report(id, report)
        }
        link.onScreensChanged = { tellWhichAreHere() }
        link.onBye = { id, atMs ->
            tellWhichAreHere()
            main.post { if (id == screen.screenId) screen.saidGoodbye(atMs) }
        }
        link.onDisconnect = { id ->
            main.post {
                if (id == screen.screenId) {
                    screen.saidGoodbye(System.currentTimeMillis())
                    pageGone("it was disconnected on its page")
                }
            }
        }
        link.onWatch = { id -> main.post { watch(id) } }
        link.onSeek = { id, positionMs -> main.post { seek(id, positionMs) } }
        link.onCommand = { id, command -> main.post { controls.run(id, command) } }
        announcePage("the PC screen page is served at")
    }

    /** A page that said goodbye cannot be played on, though the link still knows it for a while. */
    private fun tellWhichAreHere() =
        status.screens(link.present().filter { it.byeAtMs == 0L && !guests.isTv(it.id) })

    private fun whoPlays(target: Player): String = when {
        target === player -> "PC screen ${screen.screenId}"
        target === session.phone -> "phone"
        else -> "TV or speaker"
    }

    fun totumTv(device: DiscoveredDevice): CastControl? {
        val tvId = device.deviceId?.takeIf { it.isNotBlank() } ?: return null
        return TotumTvControl(tvId, TvCalls(device.host, device.port, tvId), paired, forTvs)
    }

    private fun portForTvs(): ScreenPort {
        val here = DeviceWord.thisDevice
        val base = streams.serveScreens() ?: return ScreenPort.None("$here is not on a Wi-Fi network")
        if (CastAddress.isRelay(base)) {
            return ScreenPort.None("a VPN on $here is in the way. Turn it off, or leave Totum out of it, and try again")
        }
        return ScreenPort.At(URI(base).port)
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

    fun fetchSoundAgain(why: String) {
        val id = screen.screenId?.takeIf { session.current() === player } ?: return
        Diag.log(
            TAG,
            "screen $id fetches its sound again, and the picture with it: $why, and up to a minute of the old sound " +
                "is in hand there. What plays in the next seconds stays, and more of it while its picture is lowered",
        )
        link.send(id, FRESH_SOUND_COMMAND)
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
        session.jumped()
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
                onScreen = when {
                    source === player -> screen.screenId
                    source !== session.phone -> guests.here
                    else -> null
                },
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
        val name = named?.name ?: "the PC"
        val profile = screenProfile(named)
        val plays = profile.plays(saidByIt = !named?.codecs.isNullOrBlank())
        status.connected(CastTv(name, profile), Receiver(name, SendWay.BROWSER, plays = plays))
        Diag.log(TAG, "playing on screen ${named?.name} ($id) [codecs=${named?.codecs}]")
        session.switchTo(player)
        pageWatch.begin(id) { if (session.current() === player) screen.look() else pageWatch.end() }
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
