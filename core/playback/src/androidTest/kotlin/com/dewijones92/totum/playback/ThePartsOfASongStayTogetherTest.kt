package com.dewijones92.totum.playback

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.extractors.SONG_TRACKS_ENDING
import com.dewijones92.totum.karaoke.FourTracksWriter
import com.dewijones92.totum.karaoke.SongPart
import com.dewijones92.totum.karaoke.TrackVolumes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * A made-up song with a tick in every part on the same samples, played by the player Totum uses. The ticks have
 * different heights, so a part that came a single sample early or late would leave a height that is not the sum.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ThePartsOfASongStayTogetherTest {

    private val main = Handler(Looper.getMainLooper())
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "ticks$SONG_TRACKS_ENDING")

    @Volatile
    private var volumes = TrackVolumes.AS_ON_THE_PAGE
    private val heard = Heard()
    private val error = AtomicReference<PlaybackException?>(null)
    private lateinit var player: ExoPlayer

    /** Keeps each height that comes out of the mixer on the left, and how often. */
    private inner class Heard : TrackMixingAudioProcessor({ volumes }) {
        private val heights = mutableMapOf<Int, Int>()

        override fun getOutput(): ByteBuffer = super.getOutput().also { mixed ->
            val samples = mixed.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer()
            synchronized(heights) {
                for (at in samples.position() until samples.limit() step 2) {
                    val height = samples.get(at).toInt()
                    if (height != 0) heights.merge(height, 1, Int::plus)
                }
            }
        }

        fun all(): Map<Int, Int> = synchronized(heights) { heights.toMap() }
    }

    @Before
    fun aSongThatTicks() {
        FourTracksWriter(file, RATE, SECONDS * RATE).use { song ->
            song.put(SongPart.VOICE, ticks(VOICE), channels = 1, from = 0)
            song.put(SongPart.PIANO, ticks(PIANO), channels = 1, from = 0)
            song.put(SongPart.GUIDE, ticks(GUIDE), channels = 1, from = 0)
        }
        onMain {
            val renderers = silenceAwareRenderers(
                context,
                SilenceCuttingAudioProcessor(),
                BoostingAudioProcessor(),
                mixer = heard,
            ) { false }
            player = silenceAwarePlayer(context)
                .setRenderersFactory(renderers)
                .setMediaSourceFactory(playbackSources(context))
                .build()
            player.addListener(
                object : Player.Listener {
                    override fun onPlayerError(e: PlaybackException) = error.set(e)
                },
            )
            player.volume = 0f
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
            player.play()
        }
    }

    @After
    fun away() {
        onMain { player.release() }
        file.delete()
    }

    private fun ticks(height: Int) =
        ShortArray(SECONDS * RATE) { if (it % (RATE / TICKS_A_SECOND) == 0) height.toShort() else 0 }

    @Test
    fun afterAPauseFiftyJumpsAndThreeSpeedsTheTicksAreStillOne() {
        awaitTicks(5)
        onMain { player.pause() }
        onMain { player.play() }
        repeat(JUMPS) { jump ->
            onMain { player.seekTo((jump * 7_919L) % (SECONDS * 1_000L - 5_000)) }
            awaitTicks(1)
        }
        listOf(0.5f, 1.25f, 2f).forEach { speed ->
            onMain { player.setPlaybackSpeed(speed) }
            awaitTicks(5)
        }

        val heights = heard.all()
        assertEquals("$heights", setOf(VOICE + PIANO + GUIDE / 2), heights.keys)
        assertEquals(SECONDS * 1_000L, onMain { player.duration })
    }

    @Test
    fun aVolumeTakesOnlyItsOwnPartAway() {
        awaitTicks(2)

        volumes = TrackVolumes(voice = 0f, piano = 1f, guide = 0f)
        awaitHeight(PIANO)
        volumes = TrackVolumes(voice = 1f, piano = 0f, guide = 0f)
        awaitHeight(VOICE)
    }

    private fun awaitTicks(ticks: Int) {
        val from = count()
        await("$ticks more ticks") { count() >= from + ticks }
    }

    private fun count() = heard.all().values.sum()

    private fun awaitHeight(height: Int) {
        val from = heard.all()[height] ?: 0
        await("ticks of $height") { (heard.all()[height] ?: 0) > from + 2 }
    }

    private fun await(what: String, there: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_S)
        while (!there()) {
            error.get()?.let { throw AssertionError("$what: the player failed", it) }
            assertTrue("$what did not come; heard ${heard.all()}", System.nanoTime() < until)
            Thread.sleep(LOOK_AGAIN_MS)
        }
    }

    private fun <T> onMain(act: () -> T): T {
        val result = AtomicReference<T>()
        val done = CountDownLatch(1)
        main.post {
            result.set(act())
            done.countDown()
        }
        assertTrue(done.await(WAIT_S, TimeUnit.SECONDS))
        return result.get()
    }

    private companion object {
        const val RATE = 44_100
        const val SECONDS = 60
        const val TICKS_A_SECOND = 10
        const val JUMPS = 50
        const val VOICE = 8_000
        const val PIANO = 3_000
        const val GUIDE = 1_000
        const val WAIT_S = 20L
        const val LOOK_AGAIN_MS = 20L
    }
}
