package com.dewijones92.totum.playback

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.cast.PrefsPairedTvs
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvLoad
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.cast.tv.TvTimings
import com.dewijones92.totum.playback.cast.tv.eventually
import com.dewijones92.totum.support.GappedWav
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.URL
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Through the real service, with a TV that takes what it is sent and fetches the sound of it when it is told to. */
class TheBoostIsHeardOnTheTvAtOnceTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val container = (context.applicationContext as TotumApplication).container
    private val controller = container.playbackController
    private val paired = PrefsPairedTvs(context)
    private val tone = File(context.cacheDir, "a-quiet-tone.wav")
    private val piece = File(context.cacheDir, "a-piece.mp4")

    private val tv = FakeTvPlayer()
    private val receiver = TvReceiver(
        memory = FakeMemory(),
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = tv,
        timings = TvTimings(reportMs = 100, retryMs = 100, lostAfterMs = 60_000),
        newPin = { PIN },
        onFace = {},
    )

    private val loads: Int get() = tv.told.count { it.startsWith("load") }

    @Before
    fun aQuietToneOnTheTv() {
        tone.writeBytes(GappedWav.bytes(bursts = 60, toneMs = 1_000, gapMs = 0, amplitude = 300.0))
        val port = receiver.start(0)
        val calls = TvCalls("127.0.0.1", port)
        val asked = (calls.startPairing(paired.phoneId, paired.phoneName) as TvAnswer.Yes).value
        paired.keep(TV_ID, (calls.finishPairing(asked, paired.phoneId, PIN) as TvAnswer.Yes).value)
        eventually("the player is there", SLOW_MS) { controller.player != null }
        controller.setSkipSilence(false)
        controller.setVolumeBoost(VolumeBoost.OFF)
        controller.setSpeed(1f)
        runBlocking(Dispatchers.Main) { container.playbackQueue.playNow(theTone()) }
        eventually("it plays on the phone", SLOW_MS) { controller.state.value?.isPlaying == true }
        controller.connectNearby(
            DiscoveredDevice(
                id = "totum-tv-$TV_ID",
                name = "A test TV",
                host = "127.0.0.1",
                port = port,
                protocol = DiscoveredProtocol.TOTUM_TV,
                deviceId = TV_ID,
                requiresPairing = true,
            ),
        )
        eventually("the TV is sent the tone", SLOW_MS) { tv.lastLoad != null }
    }

    @After
    fun letGo() {
        controller.disconnectNearby()
        controller.setVolumeBoost(VolumeBoost.OFF)
        controller.setSkipSilence(false)
        instrumentation.runOnMainSync {
            controller.player?.stop()
            controller.player?.clearMediaItems()
            container.playbackQueue.clear()
        }
        receiver.stop()
        paired.forget(TV_ID)
        listOf(tone, piece).forEach(File::delete)
    }

    @Test
    fun aTapInTheMiddleOfAnItemIsHeardOnTheTv() {
        val before = tvPlaysAt(20_000)
        val quiet = loudnessOf(before, pieceNumber = 7)

        controller.setVolumeBoost(VolumeBoost.AUTO)

        eventually("the tone is sent again", 10_000) { loads == 2 }
        val again = tv.lastLoad!!
        assertTrue("from ${again.positionMs}ms", again.positionMs in 19_000L..24_000L)
        assertTrue("it plays on", again.play)
        val loud = loudnessOf(again, pieceNumber = 7)
        assertTrue("$quiet before and $loud now", loud > quiet * 2)
    }

    @Test
    fun threeQuickTapsAreOneNewSending() {
        tvPlaysAt(20_000)

        controller.setVolumeBoost(VolumeBoost.AUTO)
        controller.setVolumeBoost(VolumeBoost.OFF)
        controller.setVolumeBoost(VolumeBoost.EVEN_OUT)

        eventually("the tone is sent again", 10_000) { loads == 2 }
        Thread.sleep(3_000)
        assertEquals(2, loads)
    }

    @Test
    fun onAPausedTvItIsSentWhenItPlaysOn() {
        tvPlaysAt(20_000)
        instrumentation.runOnMainSync { controller.player!!.pause() }
        eventually("the TV is paused") { "pause" in tv.told }

        controller.setVolumeBoost(VolumeBoost.AUTO)
        Thread.sleep(3_000)
        assertEquals("nothing is sent to a paused TV", 1, loads)

        instrumentation.runOnMainSync { controller.player!!.play() }
        eventually("the tone is sent again", 10_000) { loads == 2 }
        val again = tv.lastLoad!!
        assertTrue("from ${again.positionMs}ms", again.positionMs in 19_000L..24_000L)
        assertTrue("it plays on", again.play)
        assertTrue("the old sound does not play on first: ${tv.told}", "play" !in tv.told)
    }

    @Test
    fun skipSilencesSwitchedInTheMiddleIsHeardThereAndKeepsThePlace() {
        tone.writeBytes(GappedWav.bytes(bursts = 30, toneMs = 1_000, gapMs = 1_000))
        runBlocking(Dispatchers.Main) { container.playbackQueue.playNow(theTone()) }
        eventually("the TV is sent the tone with gaps", SLOW_MS) { loads == 2 }
        val withGaps = loudnessOf(tvPlaysAt(20_000), pieceNumber = 7)

        controller.setSkipSilence(true)

        eventually("it is sent again without gaps", 10_000) { loads == 3 }
        val cut = tv.lastLoad!!
        assertTrue("from ${cut.positionMs}ms", cut.positionMs in 19_000L..24_000L)
        listOf(5, 6).forEach { fetch(cut, "audio/$it.m4s") }
        val withoutGaps = loudnessOf(cut, pieceNumber = 7)
        assertTrue("$withGaps with gaps and $withoutGaps without", withoutGaps > withGaps * 1.15)

        tvPlaysAt(28_000)
        val place = controller.state.value!!.positionMs
        assertTrue("more than 2 s were cut by then: $place", place > 30_000)
        controller.setSkipSilence(false)

        eventually("it is sent again with its gaps", 10_000) { loads == 4 }
        val back = tv.lastLoad!!.positionMs
        assertTrue("it was at ${place}ms and starts at ${back}ms", back in place - 1_000..place + 3_000)
    }

    @Test
    fun anItemThatPlayedThereBeforeStartsAgainAtItsPlaceAndIsSentOnce() {
        tone.writeBytes(GappedWav.bytes(bursts = 30, toneMs = 1_000, gapMs = 1_000))
        controller.setSkipSilence(true)
        val first = theTone()
        runBlocking(Dispatchers.Main) { container.playbackQueue.playNow(first) }
        eventually("the TV is sent the first one", SLOW_MS) { loads == 2 }
        listOf(5, 6).forEach { fetch(tv.lastLoad!!, "audio/$it.m4s") }
        tvPlaysAt(28_000)
        instrumentation.runOnMainSync { controller.player!!.pause() }
        eventually("the TV is paused") { "pause" in tv.told }
        val place = controller.state.value!!.positionMs
        assertTrue("more than 2 s were cut by then: $place", place > 30_000)
        runBlocking(Dispatchers.Main) { container.playbackQueue.playNow(theTone()) }
        eventually("the TV is sent another one", SLOW_MS) { loads == 3 }
        instrumentation.runOnMainSync { controller.player!!.pause() }
        controller.setVolumeBoost(VolumeBoost.AUTO)
        Thread.sleep(1_000)

        runBlocking(Dispatchers.Main) { container.playbackQueue.playNow(first) }

        eventually("the TV is sent the first one again", SLOW_MS) { loads == 4 }
        Thread.sleep(3_000)
        assertEquals("it is sent once", 4, loads)
        val again = tv.lastLoad!!.positionMs
        assertTrue("it was at ${place}ms and starts at ${again}ms", again in place - 10_000..place + 1_000)
    }

    /** As a TV does: it holds pieces from there on before it says that it plays. */
    private fun tvPlaysAt(positionMs: Long): TvLoad {
        val load = tv.lastLoad!!
        fetch(load, "audio/${positionMs / PIECE_MS}.m4s")
        tv.becomes(tv.state.copy(playing = true, positionMs = positionMs, durationMs = 60_000))
        eventually("the phone knows the place", SLOW_MS) {
            controller.state.value?.let { it.isPlaying && it.positionMs >= positionMs } == true
        }
        return load
    }

    private fun fetch(load: TvLoad, what: String): ByteArray =
        URL("${load.url.substringBeforeLast('/')}/$what").openStream().use { it.readBytes() }

    private fun loudnessOf(load: TvLoad, pieceNumber: Int): Double {
        piece.writeBytes(fetch(load, "audio/init.mp4") + fetch(load, "audio/$pieceNumber.m4s"))
        val extractor = MediaExtractor().apply {
            setDataSource(piece.absolutePath)
            selectTrack(0)
        }
        val format = extractor.getTrackFormat(0)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        decoder.configure(format, null, null, 0)
        decoder.start()
        return try {
            rootMeanSquare(extractor, decoder)
        } finally {
            decoder.release()
            extractor.release()
        }
    }

    private fun rootMeanSquare(extractor: MediaExtractor, decoder: MediaCodec): Double {
        val info = MediaCodec.BufferInfo()
        var squares = 0.0
        var count = 0L
        var fed = false
        while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
            val into = if (fed) -1 else decoder.dequeueInputBuffer(WAIT_US)
            if (into >= 0) {
                val size = extractor.readSampleData(decoder.getInputBuffer(into)!!, 0)
                fed = size < 0
                val flags = if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                decoder.queueInputBuffer(into, 0, size.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0), flags)
                extractor.advance()
            }
            val from = decoder.dequeueOutputBuffer(info, WAIT_US)
            if (from < 0) continue
            val samples = decoder.getOutputBuffer(from)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            while (samples.hasRemaining()) {
                val sample = samples.get().toDouble()
                squares += sample * sample
                count++
            }
            decoder.releaseOutputBuffer(from, false)
        }
        return sqrt(squares / count.coerceAtLeast(1))
    }

    private fun theTone() = PlayableItem(
        item = MediaItem(
            // A second tap on the same item within some seconds is passed over.
            id = MediaItemId("a-quiet-tone-${System.nanoTime()}"),
            sourceId = SourceId("test"),
            title = "A quiet tone",
            publishedAt = null,
            duration = null,
            mediaUrl = null,
        ),
        handle = PlayHandle.Podcast(tone.absolutePath),
    )

    private companion object {
        const val PIN = "246810"
        const val PIECE_MS = 4_000L
        const val SLOW_MS = 30_000L
        const val WAIT_US = 10_000L
    }
}
