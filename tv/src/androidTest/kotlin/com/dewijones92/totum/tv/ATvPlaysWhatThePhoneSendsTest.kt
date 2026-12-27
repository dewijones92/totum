package com.dewijones92.totum.tv

import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.NowPlaying
import com.dewijones92.totum.playback.cast.ScreenTransportCommand
import com.dewijones92.totum.playback.cast.tv.PretendPhone
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.TvWire
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ATvPlaysWhatThePhoneSendsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val home by lazy { (instrumentation.targetContext.applicationContext as TvApp).home }
    private val calls = TvCalls("127.0.0.1", TvWire.PORT)
    private lateinit var scenario: ActivityScenario<TvActivity>
    private lateinit var tvId: String
    private val askedElsewhere = AtomicInteger()
    private val elsewhere = CastHttpServer(
        {
            askedElsewhere.incrementAndGet()
            HttpReply.Bytes(Http.OK, "video/mp4", asset("keyframes-every-5s.mp4"))
        },
        InetAddress.getByName("127.0.0.1"),
    )
    private val elsewherePort = elsewhere.start(0)
    private val phone = PretendPhone(
        id = "a-test-phone",
        name = "A test phone",
        tvId = { tvId },
        streams = mapOf(
            "/p/film.mp4" to { asset("keyframes-every-5s.mp4") },
            "/p/song.m4a" to { asset("speech-then-music.m4a") },
            "/p/points-elsewhere.m3u8" to { listOfOnePiece("http://127.0.0.1:$elsewherePort/film.ts") },
            "/p/nonsense.mp4" to { ByteArray(NONSENSE_BYTES) { it.toByte() } },
        ),
        sendsOn = mapOf("/p/sent-on.mp4" to "http://127.0.0.1:$elsewherePort/film.mp4"),
    )

    private fun listOfOnePiece(address: String): ByteArray =
        "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\n$address\n#EXT-X-ENDLIST\n".toByteArray()

    private fun asset(name: String): ByteArray = instrumentation.context.assets.open(name).use { it.readBytes() }

    @Before
    fun open() {
        scenario = ActivityScenario.launch(TvActivity::class.java)
        eventually("the TV answers at its port", SLOW_MS) { calls.about() is TvAnswer.Yes }
        tvId = (calls.about() as TvAnswer.Yes).value.id
        home.receiver.forgetPhones()
        eventually("it waits for a phone") { home.face is TvFace.Waiting }
    }

    @After
    fun close() {
        home.receiver.leave()
        phone.gone()
        elsewhere.stop()
        scenario.close()
    }

    private fun pairAndConnect(pictures: String = "") {
        val asked = (calls.startPairing(phone.id, phone.name) as TvAnswer.Yes).value
        eventually("the PIN is on the screen") { pin() != null }
        shot("tv-pairing$pictures")
        val secret = (calls.finishPairing(asked, phone.id, pin()!!) as TvAnswer.Yes).value
        shot("tv-paired$pictures")
        phone.connect(calls, secret)
    }

    private fun pin(): String? = ((home.face as? TvFace.Pairing)?.shown as? TvPairingShown.Pin)?.pin

    private fun press(key: Int) = instrumentation.sendKeyDownUpSync(key)

    @Test
    fun aFilmPlaysPausesSeeksAndEnds() {
        shot("tv-waiting")
        pairAndConnect()
        phone.link.nowPlaying = NowPlaying("A film made for this test", "Totum", true, tvId)

        phone.load(1, "/p/film.mp4", title = "A film made for this test")
        eventually("the film moves", SLOW_MS) {
            phone.last.let { it?.load == 1L && it.playing && it.positionMs > 1_000 }
        }
        assertTrue("the picture has a size", onMain { home.player.exo!!.videoSize.width > 0 })
        shot("tv-film")

        phone.send("""{"do":"pause"}""")
        eventually("the phone hears the pause") { phone.last?.playing == false }
        val paused = phone.last!!.positionMs
        shot("tv-film-paused")
        Thread.sleep(DRAWN_MS)
        assertEquals(paused.toDouble(), phone.last!!.positionMs.toDouble(), 100.0)

        val nearTheEnd = onMain { home.player.exo!!.duration } - 1_500
        assertTrue("it is not there yet: $paused of $nearTheEnd", paused < nearTheEnd - 1_500)
        phone.send("""{"do":"seek","pos":$nearTheEnd}""")
        eventually("the phone hears the jump") { phone.last.let { it?.ended == false && it.positionMs >= nearTheEnd } }
        phone.send("""{"do":"play"}""")
        eventually("the end reaches the phone", SLOW_MS) { phone.last.let { it?.ended == true && it.error == null } }
    }

    @Test
    fun aSongPlaysAndTheRemoteAsksThePhone() {
        val asked = CopyOnWriteArrayList<ScreenTransportCommand>()
        phone.link.onCommand = { _, command -> asked += command }
        pairAndConnect()
        shot("tv-ready")
        phone.link.nowPlaying = NowPlaying(LONG_NAME, "A band", true, tvId)

        phone.load(1, "/p/song.m4a", positionMs = 2_000)
        eventually("the song moves", SLOW_MS) { phone.last.let { it?.playing == true && it.positionMs > 2_500 } }
        shot("tv-song")

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_MEDIA_NEXT)
        eventually("the phone is asked") { asked.size == 2 }
        assertEquals(listOf(ScreenTransportCommand.PlayPause, ScreenTransportCommand.Next), asked)

        press(KeyEvent.KEYCODE_BACK)
        shot("tv-back-once")
        assertTrue(home.face is TvFace.Playing)
        press(KeyEvent.KEYCODE_BACK)
        press(KeyEvent.KEYCODE_BACK)
        eventually("Back twice stops it") { phone.link.screen(tvId)!!.byeAtMs != 0L }
    }

    @Test
    fun whatCannotBePlayedSaysSoOnBothSides() {
        pairAndConnect()

        phone.load(1, "/p/nonsense.mp4")
        eventually("the reason reaches the phone", SLOW_MS) { phone.last?.error != null }
        assertEquals(TvFailure.Kind.FILE, TvFailure.read(phone.last!!.error!!).kind)
        assertEquals(false, phone.last!!.ended)
        shot("tv-cannot-play")

        phone.load(2, "/p/missing.mp4")
        eventually("so does a file that is not there", SLOW_MS) {
            phone.last.let { it?.load == 2L && it.error?.let(TvFailure::read)?.kind == TvFailure.Kind.NOT_THERE }
        }
    }

    @Test
    fun aStreamThatSendsTheTvElsewhereIsNotFollowed() {
        pairAndConnect()

        phone.load(1, "/p/sent-on.mp4")

        eventually("the phone hears that it did not play", SLOW_MS) { phone.last?.error != null }
        assertEquals(0, askedElsewhere.get())
    }

    @Test
    fun aListThatPointsElsewhereIsRefusedAndTheNetworkIsNotBlamed() {
        pairAndConnect()

        phone.load(1, "/p/points-elsewhere.m3u8")

        eventually("the phone hears that it did not play", SLOW_MS) { phone.last?.error != null }
        assertEquals(TvFailure.Kind.NOT_FROM_THE_PHONE, TvFailure.read(phone.last!!.error!!).kind)
        assertEquals(0, askedElsewhere.get())
    }

    @Test
    fun theLargestLettersStillFit() {
        withTheLargestLetters {
            scenario.recreate()
            shot("tv-waiting-largest-letters")
            pairAndConnect("-largest-letters")
            phone.link.nowPlaying = NowPlaying(LONG_NAME, "A band", true, tvId)
            phone.load(1, "/p/song.m4a")
            eventually("the song moves", SLOW_MS) { phone.last.let { it?.playing == true && it.positionMs > 500 } }
            shot("tv-song-largest-letters")
        }
    }

    private companion object {
        const val LONG_NAME = "A song with a name so long that it needs more than one line, even on a TV"
        const val NONSENSE_BYTES = 4_096
    }
}
