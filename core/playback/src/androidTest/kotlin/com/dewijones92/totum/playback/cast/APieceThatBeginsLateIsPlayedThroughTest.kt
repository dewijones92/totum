package com.dewijones92.totum.playback.cast

import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** An encoder can miss the place where a piece should begin. Here it misses the second one by a whole second. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class APieceThatBeginsLateIsPlayedThroughTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val port = ServerSocket(0).use { it.localPort }
    private val film = File(context.cacheDir, "late-piece.mp4")
    private val server = CastStreamServer(
        engines = { MediaCodecAudioEngine(context, it.source, it.label, { VolumeBoost.OFF }, cutter = null) },
        skipSilence = { false },
        host = object : CastHostPort {
            override val vpnInTheWay = false
            override fun baseUrl(port: Int) = "http://127.0.0.1:$port"
            override fun hold(active: Boolean) = Unit
        },
        tvs = CastStatus { }.apply {
            connected(CastTv("Plain TV", CastScreen("Plain TV", setOf(VideoCodecFamily.AVC), 1080, known = true)))
        },
        tools = null,
        port = port,
        now = { 0L },
        pictures = object : PictureEngines {
            private val real = PhonePictureEngines(context)
            override fun open(mediaId: String, source: String, label: String): PictureEngine =
                MissesTheSecondPiece(real.open(mediaId, source, label))
        },
    )

    @Before
    fun listen() {
        Diag.sink = Diag.Sink { _, tag, message, error -> Log.i("totum-$tag", message, error) }
        instrumentation.context.assets.open("odd-hevc.mp4").use { from -> film.outputStream().use(from::copyTo) }
    }

    @After
    fun tidy() {
        server.stopAll()
        film.delete()
    }

    /** After a jump it counts from the list by its first piece. By that of the picture, 5.0 s is then called 4.0 s. */
    @Test(timeout = 120_000)
    fun aPlayerOfHlsShowsEverythingAndCanBeginThere() = isPlayed(CastFormat.HLS, setOf(4_000L..4_960L, 5_000L..5_960L))

    @Test(timeout = 120_000)
    fun aPlayerOfDashShowsEverythingAndCanBeginThere() = isPlayed(CastFormat.DASH, setOf(5_000L..5_960L))

    private fun isPlayed(format: CastFormat, afterAJumpMs: Set<LongRange>) {
        val url = checkNotNull(server.urlFor(CastItem("film", film.path), format))

        val whole = shown(url, fromMs = 0)
        val inTheGap = whole.filter { it in 4_100L..4_900L }
        assertTrue("$whole", inTheGap.size > 10)
        assertTrue("one after the other: $whole", whole.zipWithNext().all { (a, b) -> b > a })
        assertTrue("$whole", whole.last() > 5_800)

        val fromThere = shown(url, fromMs = 4_000)
        val isTheWholePiece = afterAJumpMs.any { meant ->
            fromThere.all { it in meant } && fromThere.last() > meant.last - 160
        }
        assertTrue("$fromThere", fromThere.size > 15 && isTheWholePiece)
    }

    /** The place of every picture that was shown, in the order they came. */
    private fun shown(url: String, fromMs: Long): List<Long> {
        val seenMs = CopyOnWriteArrayList<Long>()
        val over = CountDownLatch(1)
        var problem: PlaybackException? = null
        val main = Handler(Looper.getMainLooper())
        val screen = ImageReader.newInstance(320, 180, ImageFormat.PRIVATE, 4)
        screen.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, main)
        lateinit var player: ExoPlayer
        instrumentation.runOnMainSync {
            player = ExoPlayer.Builder(context).build().apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        problem = error
                        over.countDown()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) over.countDown()
                    }
                })
                setVideoFrameMetadataListener { atUs, _, _, _ -> seenMs += atUs / 1_000 }
                volume = 0f
                setVideoSurface(screen.surface)
                setMediaItem(MediaItem.fromUri(url), fromMs)
                prepare()
                play()
            }
        }
        val isOver = over.await(40, TimeUnit.SECONDS)
        instrumentation.runOnMainSync(player::release)
        screen.close()
        assertTrue("it never ended, after $seenMs", isOver)
        assertTrue("$problem, after $seenMs", problem == null && seenMs.isNotEmpty())
        return seenMs
    }

    private class MissesTheSecondPiece(private val real: PictureEngine) : PictureEngine by real {
        override fun convert(plan: ConvertPlan, sink: ConvertSink) = real.convert(plan, Late(sink))
    }

    private class Late(private val real: ConvertSink) : ConvertSink by real {
        override val nextKeyUs: Long
            get() = real.nextKeyUs.let { if (it == SECOND_PIECE_US) it + LATE_US else it }

        override fun picture(atUs: Long, key: Boolean, bytes: ByteArray) =
            real.picture(atUs, key && atUs !in SECOND_PIECE_US until SECOND_PIECE_US + LATE_US, bytes)
    }

    private companion object {
        const val SECOND_PIECE_US = 4_000_000L
        const val LATE_US = 1_000_000L
    }
}
