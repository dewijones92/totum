package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.control.CanPlay
import java.net.InetAddress

internal class TvBesideAPhone : AutoCloseable {
    private val memory = FakeMemory()
    val player = FakeTvPlayer()

    @Volatile var canPlay: CanPlay? = null

    @Volatile var face: TvFace? = null
        private set

    @Volatile var receiver = newReceiver()
        private set
    val tvPort = receiver.start(0)
    val paired = PairedTvsInMemory("phone-1", "A phone")
    val guests = TvGuests()

    @Volatile private var aheadMs = 0L

    @Volatile private var hearsNothing = false
    private val link = ScreenLink(
        "the-page-key",
        { ByteArray(0) },
        clock = { System.currentTimeMillis() + aheadMs },
        pollWaitMs = 300,
        guest = guests::screenFor,
    )
    val server = CastHttpServer(
        {
            when {
                hearsNothing -> HttpReply.Bytes(UNAVAILABLE, "text/plain", ByteArray(0))
                else -> link.replyTo(it) ?: HttpReply.Bytes(Http.NOT_FOUND, "text/plain", ByteArray(0))
            }
        },
        InetAddress.getLoopbackAddress(),
    )
    val phonePort = server.start(0)

    @Volatile var port: ScreenPort = ScreenPort.At(phonePort)
    val phone = PhoneForTvs(link, guests) { port }.also { link.onReport = it.listeners::report }

    private fun newReceiver() = TvReceiver(
        memory = memory,
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080, canPlay) },
        player = player,
        timings = TvTimings(reportMs = 50, retryMs = 50, lostAfterMs = 60_000),
        newPin = { PIN },
        onFace = { face = it },
    )

    fun startsAgain() {
        receiver = newReceiver()
        check(receiver.start(tvPort) == tvPort) { "the TV came back at another port" }
    }

    fun thePhoneHearsNothingFor(ms: Long) {
        hearsNothing = true
        Thread.sleep(UNDER_WAY_MS)
        aheadMs += ms
    }

    fun thePhoneHearsAgain() {
        hearsNothing = false
    }

    fun pair() {
        val calls = TvCalls("127.0.0.1", tvPort)
        val asked = (calls.startPairing(paired.phoneId, paired.phoneName) as TvAnswer.Yes).value
        val secret = (calls.finishPairing(asked, paired.phoneId, PIN) as TvAnswer.Yes).value
        paired.keep(TV_ID, secret)
    }

    fun control(helloWithinMs: Long = 5_000) =
        TotumTvControl(TV_ID, TvCalls("127.0.0.1", tvPort), paired, phone, helloWithinMs)

    override fun close() {
        receiver.stop()
        server.stop()
    }

    private companion object {
        const val PIN = "246810"
        const val UNAVAILABLE = 503
        const val UNDER_WAY_MS = 500L
    }
}
