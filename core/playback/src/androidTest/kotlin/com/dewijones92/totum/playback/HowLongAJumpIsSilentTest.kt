package com.dewijones92.totum.playback

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@UnstableApi
@RunWith(AndroidJUnit4::class)
class HowLongAJumpIsSilentTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private class Waits : Player.Listener {
        @Volatile var since = 0L
        @Volatile var total = 0L
        override fun onPlaybackStateChanged(state: Int) {
            val now = SystemClock.elapsedRealtime()
            if (state == Player.STATE_BUFFERING) since = now
            if (state == Player.STATE_READY && since > 0) {
                total += now - since
                since = 0
            }
        }
    }

    @Test
    fun plain() = jumps("cutting off", cutting = false)

    @Test
    fun cutting() = jumps("cutting on", cutting = true)

    private fun jumps(name: String, cutting: Boolean) {
        val file = File(instrumentation.targetContext.cacheDir, "jump.m4a")
        instrumentation.context.assets.open("speech-then-music.m4a").use { a -> file.outputStream().use(a::copyTo) }
        val waits = Waits()
        val player = onMain {
            val context = instrumentation.targetContext
            val cutter = SilenceCuttingAudioProcessor()
            silenceAwarePlayer(context)
                .setRenderersFactory(silenceAwareRenderers(context, cutter, BoostingAudioProcessor()) { false })
                .setMediaSourceFactory(playbackSources(context))
                .build()
                .apply {
                    addListener(waits)
                    skipSilenceEnabled = cutting
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    prepare()
                    play()
                }
        }
        repeat(ROUNDS) { round -> report(name, round, player, waits) }
        onMain { player.release() }
    }

    private fun report(name: String, round: Int, player: ExoPlayer, waits: Waits) {
        onMain { player.seekTo(FROM_MS) }
        Thread.sleep(SETTLE_MS)
        waits.total = 0
        val (started, left) = onMain {
            val place = player.currentPosition
            player.seekTo(TO_MS)
            SystemClock.elapsedRealtime() to place
        }
        var firstMoved = 0L
        while (firstMoved == 0L && SystemClock.elapsedRealtime() - started < SETTLE_MS) {
            val at = onMain { player.currentPosition }
            if (at > TO_MS + MOVED_MS) firstMoved = SystemClock.elapsedRealtime() - started - (at - TO_MS)
            Thread.sleep(POLL_MS)
        }
        Thread.sleep(SETTLE_MS)
        val (now, at) = onMain { SystemClock.elapsedRealtime() to player.currentPosition }
        Log.i(
            "dewidebug",
            "JUMP $name round=$round left=$left firstMoved=${firstMoved}ms " +
                "lost=${now - started - (at - TO_MS)}ms buffering=${waits.total}ms",
        )
    }

    private companion object {
        const val ROUNDS = 8
        const val FROM_MS = 2_000L
        const val TO_MS = 32_000L
        const val SETTLE_MS = 1_500L
        const val MOVED_MS = 20L
        const val POLL_MS = 5L
    }
}
