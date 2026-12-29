package com.dewijones92.totum.playback.cast

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.SkipDirection
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.DecodedBy
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.FakeMemory
import com.dewijones92.totum.playback.cast.tv.FakeTvPlayer
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.TotumTvControl
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvKey
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.cast.tv.TvTimings
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ATotumTvPlaysWhatThePhoneServesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val film = File(context.cacheDir, "a-film-for-the-tv.mp4")

    private val tvPlayer = FakeTvPlayer()

    @Volatile private var face: TvFace? = null
    private val receiver = TvReceiver(
        memory = FakeMemory(),
        facts = { TvFacts(TV_ID, "A test TV", "AVC:1080", 1080) },
        player = tvPlayer,
        timings = TvTimings(reportMs = 100, retryMs = 100, lostAfterMs = 60_000),
        newPin = { "246810" },
        onFace = { face = it },
    )

    @Volatile private var told = Bundle.EMPTY
    private val status = CastStatus { told = it }
    private val skips = CopyOnWriteArrayList<SkipDirection>()
    private val paired = PrefsPairedTvs(context, "totum_paired_tvs_test")
    private lateinit var streams: CastStreams
    private lateinit var phone: ExoPlayer
    private lateinit var pc: PcScreens
    private lateinit var nearby: NearbyCastSession
    private lateinit var current: Player
    private lateinit var tv: DiscoveredDevice

    @Before
    fun open() {
        instrumentation.context.assets.open("keyframes-every-5s.mp4").use { from ->
            film.outputStream().use(from::copyTo)
        }
        tv = DiscoveredDevice(
            id = "totum-tv-$TV_ID",
            name = "A test TV",
            host = "127.0.0.1",
            port = receiver.start(0),
            protocol = DiscoveredProtocol.TOTUM_TV,
            deviceId = TV_ID,
            requiresPairing = true,
        )
        onMain {
            phone = ExoPlayer.Builder(context).build()
            current = phone
            streams = CastStreams(
                context = context,
                boost = { VolumeBoost.OFF },
                skipSilence = { false },
                newCutter = { SilenceCuttingAudioProcessor() },
                host = CastHost(context),
                tvs = status,
            )
            val session = ScreenSession(
                phone = phone,
                switchTo = ::handOver,
                current = { current },
                wantsAnItem = {},
                skip = { direction, _ -> skips += direction },
                wentAway = { why, _ -> error("the TV is not to go away: $why") },
            )
            pc = PcScreens(streams, status, "the-page-key", { ByteArray(0) }, session, paired)
            nearby = NearbyCastSession(streams, status, session, pc::totumTv)
            pc.observe(nearby.player)
        }
    }

    @After
    fun close() {
        onMain {
            nearby.release()
            phone.release()
        }
        receiver.stop()
        streams.stopAll()
        paired.forget(TV_ID)
        film.delete()
    }

    private fun handOver(target: Player) {
        val previous = current
        if (previous === target) return
        previous.currentMediaItem?.let {
            target.playWhenReady = previous.playWhenReady
            target.setMediaItem(it, previous.currentPosition)
            target.prepare()
        }
        previous.stop()
        current = target
    }

    private fun pair() {
        val calls = TvCalls(tv.host, tv.port)
        val asked = (calls.startPairing(paired.phoneId, paired.phoneName) as TvAnswer.Yes).value
        paired.keep(TV_ID, (calls.finishPairing(asked, paired.phoneId, "246810") as TvAnswer.Yes).value)
    }

    private fun playTheFilmOnThePhone() = onMain {
        val about = MediaMetadata.Builder().setTitle("A film").setArtist("A maker")
            .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO).build()
        phone.setMediaItem(
            MediaItem.Builder().setMediaId("a-film").setUri(film.absolutePath).setMediaMetadata(about).build(),
            STARTS_AT_MS,
        )
        phone.playWhenReady = true
        phone.prepare()
    }

    private fun connect() {
        onMain { nearby.connect(tv, credentials = null) }
        eventually("the TV is sent the film", SLOW_MS) { tvPlayer.lastLoad != null }
    }

    private fun onTheCard(): Sending? =
        SendingsHeard().apply { take(told.getStringArrayList(CastStatus.EXTRA_SENDINGS).orEmpty()) }.about("a-film")

    private fun tvIsAt(positionMs: Long) =
        tvPlayer.becomes(tvPlayer.state.copy(playing = true, positionMs = positionMs))

    @Test
    fun aFilmMovesToTheTvAndBackWithItsPlace() {
        pair()
        playTheFilmOnThePhone()
        connect()

        val sent = tvPlayer.lastLoad!!
        assertTrue("${sent.positionMs}", sent.positionMs >= STARTS_AT_MS)
        assertTrue("a TV that does not say what it plays: ${sent.url}", sent.url.endsWith("/manifest.mpd"))
        assertTrue("the TV is served by this phone", URL(sent.url).openStream().use { it.readBytes() }.isNotEmpty())
        eventually("the TV shows whose film it is") {
            (face as? TvFace.Playing).let { it?.title == "A film" && it.by == "A maker" }
        }
        assertEquals("A test TV", told.getString(CastStatus.EXTRA_NEARBY_DEVICE))
        assertTrue("a TV gets the picture, for a song too", told.getBoolean(CastStatus.EXTRA_CAST_SHOWS_PICTURES))
        assertEquals("not a PC as well", 0, told.getBundle(CastStatus.EXTRA_SCREENS)?.size() ?: 0)

        tvIsAt(9_000)
        eventually("the phone knows the place") { onMain { nearby.player.currentPosition } >= 9_000 }
        receiver.press(TvKey.PLAY_PAUSE)
        eventually("the remote pauses it by way of the phone") { "pause" in tvPlayer.told }
        assertEquals(false, onMain { nearby.player.playWhenReady })
        receiver.press(TvKey.NEXT)
        eventually("the remote asks for the next one") { skips == listOf(SkipDirection.NEXT) }

        assertTrue("the phone's own player was not that far", onMain { phone.currentPosition } < 9_000L)
        onMain { nearby.disconnect() }
        eventually("the TV waits again") { face is TvFace.Waiting }
        assertTrue(onMain { phone.currentPosition } in 9_000L..12_000L)
    }

    @Test
    fun aTvThatSaysWhatItPlaysIsGivenTheOriginalAndThePackedFilmWhenItWouldNotPlayIt() {
        tvPlayer.plays = CanPlay(picture = listOf(CanPlay.Picture("video/avc", DecodedBy.HARDWARE)))
        pair()
        playTheFilmOnThePhone()
        connect()

        val original = tvPlayer.lastLoad!!
        assertTrue(original.url, original.url.endsWith("/original.mp4"))
        assertArrayEquals(film.readBytes(), URL(original.url).openStream().use { it.readBytes() })

        val failure = TvFailure(TvFailure.Kind.DECODER, "H.264")
        tvPlayer.becomes(TvPlayerNow(load = original.load, failure = failure))
        eventually("the packed film is sent instead", SLOW_MS) { tvPlayer.lastLoad!!.load != original.load }

        val packed = tvPlayer.lastLoad!!
        assertTrue(packed.url, packed.url.endsWith("/manifest.mpd"))
        assertTrue("${packed.positionMs}", packed.positionMs >= STARTS_AT_MS)
    }

    @Test
    fun whatTheTvCannotPlayIsToldWithItsReason() {
        pair()
        playTheFilmOnThePhone()
        connect()

        val failure = TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p")
        tvPlayer.becomes(TvPlayerNow(load = tvPlayer.lastLoad!!.load, failure = failure))

        eventually("the card says why") { onTheCard()?.failure != null }
        assertEquals("a-film", onTheCard()?.itemId)
        assertEquals(TotumTvControl.wordsFor(failure).onTheCard, onTheCard()?.failure)
    }

    @Test
    fun aTvThatForgotThisPhoneSaysHowToPairAgain() {
        pair()
        receiver.forgetEverything()

        onMain { nearby.connect(tv, credentials = null) }

        eventually("the phone says why") { told.getString(CastStatus.EXTRA_NEARBY_PROBLEM) != null }
        val problem = told.getString(CastStatus.EXTRA_NEARBY_PROBLEM)!!
        assertTrue(problem, problem.startsWith("❌ A test TV: this phone is not paired"))
        assertNull(paired.secretFor(TV_ID))
        assertEquals("the phone keeps what it plays", phone, current)
    }

    private fun <T> onMain(ask: () -> T): T {
        var answer: Result<T>? = null
        instrumentation.runOnMainSync { answer = runCatching(ask) }
        return answer!!.getOrThrow()
    }

    private companion object {
        const val STARTS_AT_MS = 2_000L
        const val SLOW_MS = 30_000L
    }
}
