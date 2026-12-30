package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.NowPlaying
import com.dewijones92.totum.playback.cast.ScreenTransportCommand
import com.dewijones92.totum.playback.cast.showPictureCommand
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

class TvReceiverTest {
    private val memory = FakeMemory()
    private val player = FakeTvPlayer()

    @Volatile private var face: TvFace? = null

    @Volatile private var onScreen = true
    private val receiver = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = player,
        timings = TvTimings(reportMs = 50, retryMs = 50, lostAfterMs = 1_500),
        newPin = { "246810" },
        onScreen = { onScreen },
        onFace = { face = it },
    )
    private val calls = TvCalls("127.0.0.1", receiver.start(0))
    private val phones = mutableListOf<PretendPhone>()

    @After
    fun stop() {
        receiver.stop()
        phones.forEach(PretendPhone::gone)
    }

    private fun phone(id: String = "phone-1") = PretendPhone(id, "Phone $id", { TV_ID }).also { phones += it }

    private fun pair(phone: PretendPhone): String {
        val asked = (calls.startPairing(phone.id, phone.name) as TvAnswer.Yes).value
        assertEquals(TvFace.Pairing(TvPairingShown.Pin("246810", phone.name)), face)
        return (calls.finishPairing(asked, phone.id, "246810") as TvAnswer.Yes).value
    }

    private fun connect(phone: PretendPhone = phone(), secret: String = pair(phone)): PretendPhone =
        phone.also { it.connect(calls, secret) }

    private fun known(phone: PretendPhone) = listOf(KnownPhone(phone.id, phone.name, TvStay.Mine))

    private fun PretendPhone.stream(number: Long, path: String = "/c/token/manifest.mpd", direct: Boolean = false) =
        load(number, path, positionMs = 5_000, direct = direct)

    @Test
    fun `a phone pairs once, is remembered, and the TV comes when it calls`() {
        val phone = connect()

        assertEquals(phone.id, memory.phones().single().id)
        val screen = phone.link.screen(TV_ID)!!
        assertEquals("A test TV", screen.name)
        assertEquals("AVC:1080", screen.codecs)
        assertEquals(1080, screen.height)
    }

    @Test
    fun `both sides hold the same secret and neither sent it`() {
        val phone = phone()

        assertEquals(pair(phone), memory.phones().single().secret)
    }

    @Test
    fun `a wrong PIN pairs nobody`() {
        val asked = (calls.startPairing("phone-1", "A phone") as TvAnswer.Yes).value

        assertEquals(TvAnswer.No(TvRefusal.WRONG_PIN, 0, 2), calls.finishPairing(asked, "phone-1", "000000"))
        assertTrue(memory.phones().isEmpty())
        assertEquals(TvAnswer.No(TvRefusal.NOT_PAIRED), calls.invite("phone-1", "a guess", 8765) {})
    }

    @Test
    fun `a load is fetched from the phone that called, whatever address it names`() {
        val phone = connect()
        phone.stream(1)

        eventually("the load arrives") { player.lastLoad != null }

        assertEquals("http://127.0.0.1:${phone.port}/c/token/manifest.mpd", player.lastLoad!!.url)
        assertEquals(5_000L, player.lastLoad!!.positionMs)
        eventually("the phone hears it play") { phone.reports.lastOrNull().let { it?.load == 1L && it.playing } }
    }

    @Test
    fun `a load from anywhere but the phone's own streams is refused and the phone is told why`() {
        val phone = connect()
        phone.stream(1, direct = true)
        eventually("the refusal reaches the phone") { phone.reports.any { it.load == 1L && it.error != null } }

        assertEquals(TvFailure.Kind.NOT_FROM_THE_PHONE, TvFailure.read(phone.reports.last().error!!).kind)
        phone.stream(2, path = "/screen/state")
        eventually("so is a path that is no stream") { phone.reports.any { it.load == 2L && it.error != null } }
        assertEquals(null, player.lastLoad)

        phone.stream(3)
        eventually("the next good one plays") { phone.last.let { it?.load == 3L && it.error == null } }
        assertEquals(3L, player.lastLoad?.load)
    }

    @Test
    fun `pause, play, seek, speed, volume and stop reach the player in order`() {
        val phone = connect()
        player.told.clear()
        phone.stream(1)
        listOf(
            """{"do":"pause"}""",
            """{"do":"seek","pos":61000}""",
            """{"do":"play"}""",
            """{"do":"rate","rate":1.5}""",
            """{"do":"volume","level":0.4}""",
            """{"do":"stop"}""",
        ).forEach { phone.link.send(TV_ID, it) }

        eventually("the last one arrives") { "stop" in player.told }

        assertEquals(listOf("load 1", "pause", "seek 61000", "play", "rate 1.5", "volume 40", "stop"), player.told)
        eventually("the volume is reported") { phone.reports.any { it.volumePercent == 40 } }
    }

    @Test
    fun `every volume arrives as it was sent`() {
        val phone = connect()
        val sent = listOf(0, 29, 57, 58, 100)

        sent.forEach { percent -> phone.link.send(TV_ID, """{"do":"volume","level":${percent / 100.0}}""") }

        eventually("the last one arrives") { "volume 100" in player.told }
        assertEquals(sent.map { "volume $it" }, player.told.filter { it.startsWith("volume") })
    }

    @Test
    fun `a photo and an album picture from a later phone are passed over, and what plays goes on`() {
        val phone = connect()
        phone.stream(1)
        eventually("the load arrives") { player.lastLoad?.load == 1L }
        player.told.clear()

        phone.send(showPictureCommand("/c/token/photo.jpg", "A photo", direct = true))
        phone.send("""{"do":"show","url":"/c/token/2.jpg","turned":90,"next":"/c/token/3.jpg","everyMs":5000}""")
        phone.send("""{"do":"pause"}""")
        eventually("the TV still listens") { player.told.isNotEmpty() }
        assertEquals(listOf("pause"), player.told)
        assertEquals(null, phone.last?.error)

        phone.send(
            """{"do":"load","load":2,"url":"http://203.0.113.9:1234/c/token/manifest.mpd","pos":0,"play":true,""" +
                """"rate":1.0,"title":"A song","subs":null,"art":{"url":"/c/token/cover.jpg"}}"""
        )
        eventually("a song with its album picture plays") { phone.last.let { it?.load == 2L && it.playing } }
    }

    @Test
    fun `what the TV cannot play is a failure with its reason, never an end`() {
        val phone = connect()
        phone.stream(1)
        eventually("the load arrives") { player.lastLoad != null }
        val failure = TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p")

        player.becomes(TvPlayerNow(load = 1, playing = true, ended = true, failure = failure))
        eventually("the failure reaches the phone") { phone.last?.error != null }

        val report = phone.reports.last()
        assertEquals(failure, TvFailure.read(report.error!!))
        assertEquals(false, report.playing)
        assertEquals(false, report.ended)
    }

    @Test
    fun `an honest end reaches the phone with the load it belongs to`() {
        val phone = connect()
        phone.stream(7)
        eventually("the load arrives") { player.lastLoad != null }

        player.becomes(TvPlayerNow(load = 7, positionMs = 180_000, ended = true))

        eventually("the end reaches the phone") { phone.last.let { it?.load == 7L && it.ended } }
    }

    @Test
    fun `the TV knows when the phone is still looking for the next one`() {
        val phone = connect()
        phone.stream(1)
        eventually("the load arrives") { player.lastLoad != null }

        phone.nextIsComing = true
        eventually("the TV hears that more is coming") { (face as? TvFace.Playing)?.coming == true }

        phone.nextIsComing = false
        eventually("and that nothing is") { (face as? TvFace.Playing)?.coming == false }
    }

    @Test
    fun `the remote asks the phone, which stays in charge`() {
        val phone = connect()
        val asked = CopyOnWriteArrayList<ScreenTransportCommand>()
        phone.link.onCommand = { _, command -> asked += command }
        phone.link.nowPlaying = NowPlaying("A song", "A band", true, TV_ID)
        assertEquals(false, receiver.press(TvKey.PLAY_PAUSE))
        phone.stream(1)
        eventually("the load arrives") { player.lastLoad != null }
        player.told.clear()

        listOf(TvKey.PLAY_PAUSE, TvKey.NEXT, TvKey.BACK, TvKey.PLAY).forEach(receiver::press)

        eventually("all are asked") { asked.size == 3 }
        assertEquals(
            listOf(ScreenTransportCommand.PlayPause, ScreenTransportCommand.Next, ScreenTransportCommand.Back),
            asked,
        )
        assertTrue(player.told.isEmpty())
        eventually("the title is the phone's") { (face as? TvFace.Playing)?.by == "A band" }
    }

    @Test
    fun `leaving on the TV tells the phone goodbye`() {
        val phone = connect()
        phone.stream(1)
        eventually("the load arrives") { player.lastLoad != null }

        receiver.leave()

        eventually("the phone hears it") { phone.link.screen(TV_ID)!!.byeAtMs != 0L }
        assertEquals(TvFace.Waiting("A test TV", known(phone)), face)
        assertEquals("stop", player.told.last())
    }

    @Test
    fun `a phone that goes silent is given up on, and the TV says so`() {
        val phone = connect()
        phone.gone()

        eventually("the TV gives up") { face == TvFace.Waiting("A test TV", known(phone), lost = phone.name) }
    }

    @Test
    fun `the phone that called last has the TV`() {
        val first = connect()
        val second = connect(phone("phone-2"))
        second.stream(1)

        eventually("the second one plays") { (face as? TvFace.Playing)?.phone == second.name }
        eventually("the first hears goodbye") { first.link.screen(TV_ID)!!.byeAtMs != 0L }
    }

    @Test
    fun `the same phone may call again and carry on`() {
        val phone = phone()
        val secret = pair(phone)
        connect(phone, secret)
        phone.stream(1)
        eventually("the first load arrives") { player.lastLoad?.load == 1L }

        connect(phone, secret)
        phone.stream(2)

        eventually("the second load arrives") { player.lastLoad?.load == 2L }
    }

    @Test
    fun `a stranger puts no PIN over another app, and a paired phone still comes in`() {
        val secret = pair(phone())
        receiver.leave()
        onScreen = false

        assertEquals(TvAnswer.No(TvRefusal.NOT_ON_SCREEN), calls.startPairing("phone-2", "A stranger"))

        assertTrue("$face", face is TvFace.Waiting)
        connect(phone(), secret)
    }

    @Test
    fun `a forgotten phone has to pair again`() {
        val phone = phone()
        val secret = pair(phone)

        receiver.forgetEverything()

        assertEquals(TvAnswer.No(TvRefusal.NOT_PAIRED), calls.invite(phone.id, secret, phone.port) {})
    }

    @Test
    fun `the TV's key opens only what the TV needs`() {
        val phone = connect()
        val key = phone.guestKey
        fun status(call: String): Int =
            (URL("http://127.0.0.1:${phone.port}/screen/$call").openConnection() as HttpURLConnection).responseCode

        assertEquals(403, status("queue?key=$key&id=$TV_ID"))
        assertEquals(403, status("watch?key=$key&id=$TV_ID"))
        assertEquals(403, status("do?key=$key&id=$TV_ID&action=row&row=0&item=x"))
        assertEquals(403, status("poll?key=$key&id=another-screen"))
        assertEquals(400, status("poll?key=no-key&id=$TV_ID"))
    }
}
