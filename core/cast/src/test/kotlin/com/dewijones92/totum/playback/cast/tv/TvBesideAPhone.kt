package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.ScreenLink
import java.net.InetAddress
import java.net.ServerSocket

internal class TvBesideAPhone : AutoCloseable {
    val memory = FakeMemory()
    val player = FakeTvPlayer()

    @Volatile private var goneByMs = 0L

    @Volatile private var ticksAheadMs = 0L

    @Volatile var face: TvFace? = null
        private set

    @Volatile var receiver = newReceiver()
        private set
    val tvPort = receiver.start(0)
    val paired = PairedTvsInMemory("phone-1", "A phone", clock = ::today)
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
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = player,
        timings = TvTimings(reportMs = 50, retryMs = 50, lostAfterMs = 6_000_000),
        homeTimings = TvTimings(
            reportMs = 50,
            retryMs = 50,
            lostAfterMs = Long.MAX_VALUE,
            longestRetryMs = 200,
            reportsWhenIdle = false,
        ),
        clock = { System.nanoTime() / NANOS_PER_MS + ticksAheadMs },
        today = ::today,
        newPin = { PIN },
        onFace = { face = it },
    )

    private fun today() = System.currentTimeMillis() + goneByMs

    /** Hours go by at once on both clocks, and the TV looks at its visits. */
    fun hoursGoBy(hours: Double) {
        goneByMs += (hours * MS_PER_HOUR).toLong()
        ticksAheadMs += TvVisits.LOOKS_MS
        receiver.tick()
    }

    fun isOffFor(hours: Double, meanwhile: () -> Unit = {}) {
        receiver.stop()
        meanwhile()
        goneByMs += (hours * MS_PER_HOUR).toLong()
        startsAgain()
    }

    /** A port is free only a moment after the one who listened has let go of it. */
    fun startsAgain() {
        eventually("the TV's port is free again") { runCatching { ServerSocket(tvPort).close() }.isSuccess }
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

    fun pair(choice: StayChoice? = null) {
        val calls = TvCalls("127.0.0.1", tvPort)
        val asked = (calls.startPairing(paired.phoneId, paired.phoneName) as TvAnswer.Yes).value
        val secret = (calls.finishPairing(asked, paired.phoneId, PIN, choice) as TvAnswer.Yes).value
        paired.keep(TV_ID, secret, choice)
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
        const val NANOS_PER_MS = 1_000_000L
        const val MS_PER_HOUR = 3_600_000L
    }
}
