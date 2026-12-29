package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.DecodedBy
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.Sounds
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.runSuspend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class TotumTvControlTest {
    private val home = TvBesideAPhone()
    private val player = home.player
    private val receiver = home.receiver
    private val tvPort = home.tvPort
    private val paired = home.paired
    private val guests = home.guests
    private val server = home.server
    private val phonePort = home.phonePort
    private val phone = home.phone
    private val ended = CopyOnWriteArrayList<Boolean>()
    private val lost = CopyOnWriteArrayList<String>()

    @After
    fun stop() = home.close()

    private fun control(helloWithinMs: Long = 5_000) = home.control(helloWithinMs).apply {
        onEnded = { ended += it }
        onLost = { lost += it }
    }

    private fun pair() = home.pair()

    private fun connected(): TotumTvControl {
        pair()
        return control().also { assertTrue(it.whyUnreachable, runSuspend { it.reachable() }) }
    }

    private fun sweeps(): Set<Thread> = Thread.getAllStackTraces().keys.filter { it.name == "tv-sweep" }.toSet()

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
            "it has no decoder for HEVC 2160p. Play it on this phone, or on another device.",
            control.whyFailed?.inFull,
        )
        assertEquals(Reason.CANNOT_PLAY_THIS_FORMAT, control.whyFailed?.reason)
        assertEquals(SendWay.TOTUM_TV, control.way)

        control.loads()
        assertNull(control.whyFailed)
        eventually("the next one plays") { control.reading()?.playing == true }
    }

    @Test
    fun `the phone knows what the TV said it plays`() {
        val said = CanPlay(sound = listOf(CanPlay.Sound("audio/eac3", DecodedBy.SOFTWARE, channels = 8)))
        player.plays = said

        assertEquals(said, connected().canPlay)
    }

    @Test
    fun `its own list answers what it hears, and is another one after an update`() {
        val dts = CanPlay.Sound(Sounds.DTS, DecodedBy.SOFTWARE)
        player.plays = CanPlay(sound = listOf(dts))
        val control = connected()

        assertEquals(Takes.YES, control.hears(Sounds.DTS))
        assertEquals(Takes.NO, control.hears(Sounds.TRUE_HD))
        assertTrue(control.playsWhatItCan)
        val before = control.saysItTakes

        player.plays = CanPlay(sound = listOf(dts, CanPlay.Sound(Sounds.TRUE_HD, DecodedBy.SOFTWARE)))
        val updated = control().also { assertTrue(runSuspend { it.reachable() }) }
        assertEquals(Takes.YES, updated.hears(Sounds.TRUE_HD))
        assertNotEquals(before, updated.saysItTakes)
    }

    @Test
    fun `a TV that lists pictures only leaves open what it hears`() {
        player.plays = CanPlay(picture = listOf(CanPlay.Picture("video/avc", DecodedBy.HARDWARE)))

        assertEquals(Takes.NOT_SAID, connected().hears(Sounds.DTS))
    }

    @Test
    fun `a TV that says what it plays is given the original, unless it has no decoder for the picture`() {
        val hevc = CanPlay.Picture("video/hevc", DecodedBy.HARDWARE, height = 1080)
        player.plays = CanPlay(picture = listOf(hevc), sound = emptyList())
        val control = connected()

        assertNull(control.takesNone)
        assertEquals(TakesFile.As("video/x-matroska"), control.takes(FileKind("video/x-matroska", "hvc1.1.6.L93")))
        assertEquals(TakesFile.No(NoOriginal.NOT_ON_ITS_LIST), control.takes(FileKind("video/mp4", "av01.0.08M.08")))
        assertEquals(TakesFile.As("video/x-msvideo"), control.takes(FileKind("video/x-msvideo")))
        assertEquals(TakesFile.As("audio/flac"), control.takes(FileKind("audio/flac")))
    }

    @Test
    fun `only a TV that lists ten bits in so many words is said to show them`() {
        pair()
        val film = FileKind("video/mp4", "avc1", bits = 10)
        fun lists(bits: Int?): Boolean {
            player.plays = CanPlay(picture = listOf(CanPlay.Picture("video/avc", DecodedBy.HARDWARE, bits = bits)))
            return control().also { assertTrue(runSuspend { it.reachable() }) }.listsTheBitsOf(film)
        }

        assertEquals(listOf(false, false, true), listOf(null, 8, 10).map(::lists))
    }

    @Test
    fun `a list too long for the phone's door is left out, and the TV still comes`() {
        player.plays = CanPlay(picture = List(500) { CanPlay.Picture("video/a-kind-$it", DecodedBy.HARDWARE) })

        assertNull(connected().canPlay)
    }

    @Test
    fun `what the TV cannot play comes with its kind, before the failure is told, and goes with the next load`() {
        val control = connected()
        val heard = CopyOnWriteArrayList<List<CannotPlay>>()
        control.onEnded = { heard += control.cannotPlay }
        control.loads()
        eventually("the load arrives") { player.lastLoad != null }
        val why = CannotPlay(CannotPlay.Part.PICTURE, CannotPlay.Why.NO_DECODER, "video/hevc", height = 2160, bits = 10)
        val words = TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p")

        player.becomes(TvPlayerNow(load = 1, failure = words, cannot = listOf(why)))
        eventually("the phone hears it") { heard.isNotEmpty() }

        assertEquals(listOf(listOf(why)), heard.toList())
        control.loads()
        assertEquals(emptyList<CannotPlay>(), control.cannotPlay)
    }

    @Test
    fun `a film that plays without its sound is no failure, and says what is missing`() {
        val control = connected()
        control.load(CastLoad("http://203.0.113.9:1/c/t/a.mkv", "video/mp4", "A film", 0, true, playWhatYouCan = true))
        eventually("the load arrives, marked") { player.lastLoad?.playWhatYouCan == true }
        val why = CannotPlay(CannotPlay.Part.SOUND, CannotPlay.Why.NO_DECODER, "audio/ac4")

        player.becomes(TvPlayerNow(load = 1, positionMs = 1_000, playing = true, cannot = listOf(why)))
        eventually("the phone hears it") { control.cannotPlay == listOf(why) }

        assertEquals(true, control.reading()?.playing)
        assertTrue(ended.isEmpty())
        control.loads()
        eventually("the next load is not marked") { player.lastLoad?.load == 2L }
        assertFalse(player.lastLoad!!.playWhatYouCan)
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
    fun `a TV with nothing loaded yet is not said to be paused`() {
        val control = connected()

        Thread.sleep(SOME_REPORTS_MS)

        assertNull(control.reading())
    }

    @Test
    fun `what was stopped is not sent again when the TV says it has nothing loaded`() {
        val control = connected()
        control.loads()
        eventually("the load arrives") { player.lastLoad != null }

        control.stop()
        eventually("the TV stops") { player.told.last() == "stop" }
        Thread.sleep(SOME_REPORTS_MS)

        assertEquals(listOf("load 1", "stop"), player.told.toList().takeLast(2))
    }

    @Test
    fun `leaving on the TV is told to the phone`() {
        val before = sweeps()
        connected().loads()
        eventually("the load arrives") { player.lastLoad != null }

        receiver.leave()

        eventually("the phone hears it") { lost.isNotEmpty() }
        assertEquals(listOf("Totum TV was closed on the TV"), lost.toList())
        assertNull("its key opens nothing any more", guests.here)
        eventually("nobody looks after it any more") { (sweeps() - before).isEmpty() }
    }

    @Test
    fun `a TV that was given up goes back to waiting when it is heard again`() {
        val control = connected()
        control.loads()
        eventually("the TV plays it") { control.reading()?.playing == true }

        home.thePhoneHearsNothingFor(ms = 31_000)
        eventually("the phone gives it up") { lost.isNotEmpty() }
        assertEquals(listOf("the TV stopped answering"), lost.toList())
        home.thePhoneHearsAgain()

        eventually("the TV waits again") { home.face == TvFace.Waiting("A test TV", 1) }
        assertEquals("stop", player.told.last())
        assertNull(guests.here)
    }

    @Test
    fun `an older TV, which does not say what it plays, is given no original`() {
        val older = connected()

        assertEquals(NoOriginal.THIS_WAY_CANNOT_CARRY_IT, older.takesNone)
        assertEquals(Takes.NOT_SAID, older.hears(Sounds.DTS))
        assertNull(older.saysItTakes)
        assertFalse("it does not know the word", older.playsWhatItCan)
    }

    @Test
    fun `something sent paused does not play on the TV until it is asked to`() {
        val control = connected()
        control.startsPaused = true
        control.loads()

        eventually("the phone sees it paused") { control.reading()?.playsNow == false }
        assertFalse(player.lastLoad!!.play)

        control.pause(false)
        eventually("then it plays") { control.reading()?.playing == true }
        assertEquals(listOf("load 1", "play"), player.told.toList().takeLast(2))
    }

    @Test
    fun `letting go sends the TV back to waiting, and its key opens nothing any more`() {
        val control = connected()
        control.loads()
        eventually("the load arrives") { player.lastLoad != null }

        control.release()

        eventually("the TV waits again") { home.face == TvFace.Waiting("A test TV", 1) }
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
        home.port = ScreenPort.None("this phone is not on a Wi-Fi")
        val control = control()

        assertFalse(runSuspend { control.reachable() })

        assertEquals("this phone is not on a Wi-Fi", control.whyUnreachable)
        assertEquals(TvFace.Pairing(TvPairingShown.Paired("A phone")), home.face)
    }

    private companion object {
        const val SOME_REPORTS_MS = 1_000L
    }
}
