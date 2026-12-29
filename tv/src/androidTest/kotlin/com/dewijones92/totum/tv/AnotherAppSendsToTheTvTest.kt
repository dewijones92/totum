package com.dewijones92.totum.tv

import android.media.AudioManager
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.JdkUpnpHttp
import com.dewijones92.totum.playback.cast.control.Says
import com.dewijones92.totum.playback.cast.control.UpnpDevice
import com.dewijones92.totum.playback.cast.control.UpnpSoap
import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvWire
import com.dewijones92.totum.playback.cast.tv.dlna.Sender
import com.dewijones92.totum.playback.cast.tv.eventually
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class AnotherAppSendsToTheTvTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val home by lazy { (instrumentation.targetContext.applicationContext as TvApp).home }
    private val card = NetworkInterface.getNetworkInterfaces().toList().first { card ->
        card.isUp && !card.isLoopback && card.inetAddresses.toList().any { it is Inet4Address }
    }
    private val here = card.inetAddresses.toList().first { it is Inet4Address }.hostAddress!!
    private val film = instrumentation.context.assets.open("keyframes-every-5s.mp4").use { it.readBytes() }
    private val files = CastHttpServer({ asked ->
        when (asked.path) {
            "/film.mp4" -> HttpReply.Bytes(Http.OK, "video/mp4", film)
            "/moved.mp4" -> HttpReply.Bytes(FOUND, "text/plain", ByteArray(0), mapOf("Location" to "/film.mp4"))
            "/nonsense.mp4" -> HttpReply.Bytes(Http.OK, "video/mp4", ByteArray(NONSENSE_BYTES) { it.toByte() })
            else -> FilmForTheTv.reply(asked.path)
        }
    })
    private val filesPort = files.start(0)
    private val ended = CopyOnWriteArrayList<Boolean>()
    private val description = "http://$here:${TvWire.RENDERER_PORT}/description.xml"
    private val sender = DlnaControl(description, "The TV", pollMs = 200)
        .also { it.onEnded = { failed -> ended += failed } }
    private lateinit var scenario: ActivityScenario<TvActivity>

    @Before
    fun open() {
        scenario = ActivityScenario.launch(TvActivity::class.java)
        home.receiver.forgetEverything()
        forgetMyself()
        onMain { if (!home.others.wanted) home.others.turn() }
        eventually("the TV answers other apps", SLOW_MS, ::reachable)
        eventually("nothing is on") { home.face is TvFace.Waiting }
    }

    @After
    fun close() {
        sender.stop()
        forgetMyself()
        home.receiver.leave()
        files.stop()
        scenario.close()
    }

    private fun reachable(): Boolean = runBlocking { sender.reachable() }

    private fun allowMyself() = home.others.allow(Sender(here, "A test app"))

    private fun forgetMyself() = home.receiver.others.forget(Sender(here, "A test app"))

    private fun send(path: String, title: String = "A film made for this test", type: String = "video/mp4") {
        val facts = FileFacts(FileKind(type), film.size.toLong())
        sender.load(CastLoad("http://$here:$filesPort$path", type, title, 0L, picture = true, file = facts))
    }

    private fun rendering(action: String, vararg more: Pair<String, String>): Map<String, String> {
        val http = JdkUpnpHttp()
        val service = UpnpDevice.parse(http.get(description).body, description).service(UpnpDevice.RENDERING_CONTROL)!!
        return UpnpSoap(http).call(service, action, listOf("InstanceID" to "0", "Channel" to "Master") + more)
    }

    private fun press(key: Int) = instrumentation.sendKeyDownUpSync(key)

    private fun plays(pastMs: Long = 0): Boolean =
        sender.reading().let { it?.playsNow == true && it.positionMs > pastMs }

    @Test
    fun aFilmIsAskedAboutAllowedPlayedPausedAndMovedOn() {
        send("/film.mp4")
        eventually("the TV asks") { (home.face as? TvFace.Asking)?.sender?.address == here }
        shot("tv-asks-another-app")
        assertEquals("nothing is fetched yet", null, onMain { home.player.exo?.currentMediaItem })

        eventually("\"Not now\" is chosen") { isChosen("Not now") }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        eventually("\"Allow\" is one press away") { isChosen("Allow") }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        eventually("the film moves", SLOW_MS) { plays(pastMs = 1_000) }
        assertTrue("the picture has a size", onMain { home.player.exo!!.videoSize.width > 0 })
        shot("tv-film-from-another-app")

        sender.pause(true)
        eventually("it is paused") { sender.reading()?.playsNow == false }
        val lengthMs = sender.reading()!!.durationMs!!
        sender.seek(lengthMs - NEAR_THE_END_MS)
        eventually("it is near the end") { sender.reading()!!.positionMs >= lengthMs - NEAR_THE_END_MS - 1_000 }
        sender.pause(false)
        eventually("the sender hears the end", SLOW_MS) { ended.isNotEmpty() }
        assertEquals(listOf(false), ended.toList())

        send("/film.mp4")
        eventually("the second time it is not asked about", SLOW_MS) { plays() }
    }

    @Test
    fun aNoPlaysNothing() {
        send("/film.mp4")
        eventually("the TV asks") { home.face is TvFace.Asking }

        press(KeyEvent.KEYCODE_BACK)

        eventually("the question is gone") { home.face is TvFace.Waiting }
        assertFalse(home.others.allowed().any { it.address == here })
        assertEquals(null, onMain { home.player.exo?.currentMediaItem })
    }

    @Test
    fun okAloneAllowsNobody() {
        send("/film.mp4")
        eventually("the TV asks, with \"Not now\" chosen") { home.face is TvFace.Asking && isChosen("Not now") }

        press(KeyEvent.KEYCODE_DPAD_CENTER)

        eventually("the question is gone") { home.face is TvFace.Waiting }
        assertFalse(home.others.allowed().any { it.address == here })
        assertEquals(null, onMain { home.player.exo?.currentMediaItem })
    }

    @Test
    fun whatCannotPlaySaysWhyOnTheTvAndToTheSender() {
        allowMyself()

        send("/nonsense.mp4", title = "Not a film")

        eventually("the sender hears that it failed", SLOW_MS) { ended.isNotEmpty() }
        assertEquals(true, ended.first())
        val face = home.face as TvFace.Playing
        assertEquals(TvFailure.Kind.FILE, face.now.failure?.kind)
        shot("tv-cannot-play-from-another-app")
    }

    @Test
    fun aFilmInEveryContainerIsSeen() {
        allowMyself()
        val said = home.player.canPlay()!!
        val films = FilmForTheTv.all().filter { said.picture(it.picture, bits = it.bits) is Says.Yes }

        forEachTelling(films.distinctBy { it.container }, { home.face }) { film ->
            send("/$film", title = "$film", type = film.container)

            eventually("it is red", SLOW_MS) { onTheScreen() == Shows.RED }
            eventually("then blue") { onTheScreen() == Shows.BLUE }
        }
    }

    @Test
    fun aFilmWhosePictureTheTvCannotShowIsHeardAndTheTvSaysSo() {
        allowMyself()
        val film = FilmForTheTv.all().single { it.picture == "video/av01" }

        send("/$film", title = "Only heard", type = film.container)

        eventually("it plays", SLOW_MS) { plays(pastMs = 1_000) }
        val now = (home.face as TvFace.Playing).now
        assertEquals(null, now.failure)
        assertEquals(listOf(CannotPlay.Part.PICTURE), now.cannot.map { it.part })
        shot("tv-only-the-sound-from-another-app")
    }

    @Test
    fun anAddressThatHasMovedIsFollowed() {
        allowMyself()

        send("/moved.mp4")

        eventually("it plays", SLOW_MS) { plays() }
    }

    @Test
    fun aFilmThatIsMutedIsSilentUntilTheTvIsTurnedUp() {
        val audio = instrumentation.targetContext.getSystemService(AudioManager::class.java)
        assumeFalse("this TV has no volume of its own", audio.isVolumeFixed)
        val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        fun heard() = onMain { home.player.exo!!.volume } * audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        allowMyself()
        send("/film.mp4")
        eventually("it plays", SLOW_MS) { plays() }
        sender.pause(true)
        eventually("it is paused") { sender.reading()?.playsNow == false }
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, most / 2, 0)
            rendering("SetMute", "DesiredMute" to "1")
            eventually("it is silent") { heard() == 0f && home.player.now().volumePercent == 0 }
            assertEquals("1", rendering("GetMute")["CurrentMute"])

            audio.setStreamVolume(AudioManager.STREAM_MUSIC, most, 0)
            eventually("it is as loud as the TV") { heard() == most.toFloat() }
            assertEquals("0", rendering("GetMute")["CurrentMute"])
            assertEquals("100", rendering("GetVolume")["CurrentVolume"])
        } finally {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, before, 0)
        }
    }

    @Test
    fun aSearchOnTheNetworkFindsIt() {
        eventually("the TV is found", SLOW_MS) {
            SsdpDiscovery.scan(bindInterface = card).orEmpty().any { it.isTheRendererOf(home.tvId) && it.host == here }
        }
    }

    @Test
    fun theSwitchTurnsItOffAndOn() {
        onMain { home.others.turn() }
        eventually("it no longer answers", SLOW_MS) { !reachable() }

        onMain { home.others.turn() }
        eventually("it answers again", SLOW_MS, ::reachable)
    }

    private companion object {
        const val NONSENSE_BYTES = 4_096
        const val NEAR_THE_END_MS = 2_000L
        const val FOUND = 302
    }
}
