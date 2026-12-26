package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.control.runSuspend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

class TotumTvControlTest {
    private val memory = FakeMemory()
    private val player = FakeTvPlayer()

    @Volatile private var face: TvFace? = null
    private val receiver = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = player,
        timings = TvTimings(reportMs = 50, retryMs = 50, lostAfterMs = 60_000),
        newPin = { "246810" },
        onFace = { face = it },
    )
    private val tvPort = receiver.start(0)
    private val paired = PairedTvsInMemory("phone-1", "A phone")
    private val guests = TvGuests()
    private val link = ScreenLink("the-page-key", { ByteArray(0) }, pollWaitMs = 300, guest = guests::screenFor)
    private val server = CastHttpServer(
        { link.replyTo(it) ?: HttpReply.Bytes(Http.NOT_FOUND, "text/plain", ByteArray(0)) },
        InetAddress.getLoopbackAddress(),
    )
    private val phonePort = server.start(0)

    @Volatile private var port: ScreenPort = ScreenPort.At(phonePort)
    private val phone = PhoneForTvs(link, guests) { port }.also { link.onReport = it.listeners::report }
    private val ended = CopyOnWriteArrayList<Boolean>()
    private val lost = CopyOnWriteArrayList<String>()

    @After
    fun stop() {
        receiver.stop()
        server.stop()
    }

    private fun control(at: Int = tvPort, helloWithinMs: Long = 5_000) =
        TotumTvControl(TV_ID, TvCalls("127.0.0.1", at), paired, phone, helloWithinMs).apply {
            onEnded = { ended += it }
            onLost = { lost += it }
        }

    private fun pair() {
        val calls = TvCalls("127.0.0.1", tvPort)
        val asked = (calls.startPairing(paired.phoneId, paired.phoneName) as TvAnswer.Yes).value
        val secret = (calls.finishPairing(asked, paired.phoneId, "246810") as TvAnswer.Yes).value
        paired.keep(TV_ID, secret)
    }

    private fun connected(): TotumTvControl {
        pair()
        return control().also { assertTrue(it.whyUnreachable, runSuspend { it.reachable() }) }
    }

    private fun TotumTvControl.loads(path: String = "/c/token/manifest.mpd", atMs: Long = 0) =
        load("http://203.0.113.9:1234$path", "application/dash+xml", "A song", atMs, picture = false)

    @Test
    fun `a paired TV comes, plays the first thing sent and reports its place`() {
        val control = connected()
        assertEquals("A test TV", control.screen?.model)

        control.loads(atMs = 5_000)

        eventually("the TV plays it") { control.reading()?.playing == true }
        assertEquals("http://127.0.0.1:$phonePort/c/token/manifest.mpd", player.lastLoad!!.url)
        assertEquals(5_000L, control.reading()!!.positionMs)
        assertTrue(ended.isEmpty())
    }

    @Test
    fun `speed is sent, kept for the next load and counted in the place`() {
        val control = connected()
        control.rate(1.5f)
        control.loads()

        eventually("the TV plays it") { control.reading()?.playing == true }
        assertEquals(1.5f, player.lastLoad!!.rate)
        val reading = control.reading()!!
        assertEquals(reading.positionMs + 3_000, reading.positionAt(reading.atMs + 2_000))
    }

    @Test
    fun `what the TV cannot play is a failure with its reason in words, told once`() {
        val control = connected()
        control.loads()
        eventually("the load arrives") { player.lastLoad != null }

        player.becomes(TvPlayerNow(load = 1, failure = TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p")))
        eventually("the phone hears it") { ended.isNotEmpty() }
        Thread.sleep(200)

        assertEquals(listOf(true), ended.toList())
        assertEquals(
            "the TV cannot show this picture: it has no decoder for HEVC 2160p. " +
                "Play it on this phone, or on another device.",
            control.whyFailed,
        )

        control.loads()
        assertNull(control.whyFailed)
        eventually("the next one plays") { control.reading()?.playing == true }
    }

    @Test
    fun `an honest end is an end`() {
        val control = connected()
        control.loads()
        eventually("the load arrives") { player.lastLoad != null }

        player.becomes(TvPlayerNow(load = 1, positionMs = 180_000, ended = true))

        eventually("the phone hears it") { ended.isNotEmpty() }
        assertEquals(listOf(false), ended.toList())
    }

    @Test
    fun `leaving on the TV is told to the phone`() {
        connected().loads()
        eventually("the load arrives") { player.lastLoad != null }

        receiver.leave()

        eventually("the phone hears it") { lost.isNotEmpty() }
        assertEquals(listOf("Totum TV was closed on the TV"), lost.toList())
    }

    @Test
    fun `letting go sends the TV back to waiting, and its key opens nothing any more`() {
        val control = connected()
        control.loads()
        eventually("the load arrives") { player.lastLoad != null }

        control.release()

        eventually("the TV waits again") { face == TvFace.Waiting("A test TV", 1) }
        assertEquals("stop", player.told.last())
        assertNull(guests.here)
        assertTrue("it is still known as a TV, not as a PC", guests.isTv(TV_ID))
    }

    @Test
    fun `calling the same TV again takes over from the call before`() {
        val first = connected()
        first.loads()
        eventually("the load arrives") { player.lastLoad != null }
        val second = control()
        assertTrue(runSuspend { second.reachable() })

        first.stop()
        first.release()
        second.loads(path = "/c/second/manifest.mpd")

        eventually("the second one plays") { player.lastLoad!!.url.endsWith("/c/second/manifest.mpd") }
        eventually("the phone hears it") { second.reading()?.playing == true }
        assertEquals(TV_ID, guests.here)
    }

    @Test
    fun `another TV at the old address does not make this phone forget its own`() {
        paired.keep("a-tv-elsewhere", "its secret")
        val calls = TvCalls("127.0.0.1", tvPort, "a-tv-elsewhere")
        val control = TotumTvControl("a-tv-elsewhere", calls, paired, phone)

        assertFalse(runSuspend { control.reachable() })

        assertEquals(TotumTvControl.SILENT, control.whyUnreachable)
        assertEquals("its secret", paired.secretFor("a-tv-elsewhere"))
    }

    @Test
    fun `what only says it is the TV gets nothing signed, and the pairing is kept`() {
        pair()
        paired.keep(TV_ID, "a secret the TV does not have")
        val control = control()

        assertFalse(runSuspend { control.reachable() })

        assertEquals(TotumTvControl.SILENT, control.whyUnreachable)
        assertEquals("a secret the TV does not have", paired.secretFor(TV_ID))
        assertNull(guests.here)
    }

    @Test
    fun `a TV that forgot this phone is forgotten too, and the words say what to do`() {
        pair()
        receiver.forgetPhones()
        val control = control()

        assertFalse(runSuspend { control.reachable() })

        assertEquals(
            "this phone is not paired with it. Tap it again, and type the PIN it shows",
            control.whyUnreachable,
        )
        assertNull(paired.secretFor(TV_ID))
        assertNull(guests.here)
    }

    @Test
    fun `too many wrong PINs are said in one way, at the last try and while everybody waits`() {
        val words = "too many wrong PINs. Try again in 30 seconds"
        assertEquals(words, TotumTvControl.wordsFor(TvAnswer.No(TvRefusal.WRONG_PIN, waitS = 30)))
        assertEquals(words, TotumTvControl.wordsFor(TvAnswer.No(TvRefusal.WAIT, waitS = 30)))
        val oneLeft = TvAnswer.No(TvRefusal.WRONG_PIN, triesLeft = 1)
        assertEquals("that is not the TV's PIN", TotumTvControl.wordsFor(oneLeft))
    }

    @Test
    fun `a TV with Totum TV closed is said to be closed`() {
        pair()
        receiver.stop()
        val control = control()

        assertFalse(runSuspend { control.reachable() })

        assertEquals("it does not answer. Open Totum TV on the TV, and try again", control.whyUnreachable)
    }

    @Test
    fun `a TV that cannot reach the phone is not called connected`() {
        pair()
        server.stop()
        val control = control(helloWithinMs = 300)

        assertFalse(runSuspend { control.reachable() })

        assertEquals("it could not reach this phone. Are both on the same Wi-Fi?", control.whyUnreachable)
        assertNull(guests.here)
    }

    @Test
    fun `a phone with no address on the Wi-Fi asks nothing of the TV`() {
        pair()
        port = ScreenPort.None("this phone is not on a Wi-Fi")
        val control = control()

        assertFalse(runSuspend { control.reachable() })

        assertEquals("this phone is not on a Wi-Fi", control.whyUnreachable)
        assertEquals(TvFace.Pairing(TvPairingShown.Paired("A phone")), face)
    }
}
