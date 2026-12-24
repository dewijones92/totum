package com.dewijones92.totum.playback

import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@UnstableApi
@RunWith(AndroidJUnit4::class)
class DolbyAndDtsPlayThroughTheBundledDecoderTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private class Played : Player.Listener, AnalyticsListener {
        val over = CountDownLatch(1)

        @Volatile
        var decoder: String? = null

        @Volatile
        var error: String? = null

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            decoder = decoderName
        }

        override fun onPlayerError(error: PlaybackException) {
            this.error = "${error.errorCodeName}: ${error.cause}"
            over.countDown()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) over.countDown()
        }
    }

    private fun assertPlaysInFfmpeg(asset: String) {
        val context = instrumentation.targetContext
        val file = File(context.cacheDir, asset).also { copy ->
            instrumentation.context.assets.open(asset).use { input -> copy.outputStream().use(input::copyTo) }
        }
        val played = Played()
        lateinit var player: ExoPlayer
        instrumentation.runOnMainSync {
            player = silenceAwarePlayer(context)
                .setRenderersFactory(
                    silenceAwareRenderers(context, SilenceCuttingAudioProcessor(), BoostingAudioProcessor()) { false },
                )
                .setMediaSourceFactory(playbackSources(context))
                .build()
            player.addListener(played)
            player.addAnalyticsListener(played)
            player.volume = 0f
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
            player.play()
        }
        val finished = played.over.await(TIMEOUT_S, TimeUnit.SECONDS)
        var buffers = 0
        var position = 0L
        instrumentation.runOnMainSync {
            player.audioDecoderCounters?.let {
                it.ensureUpdated()
                buffers = it.renderedOutputBufferCount
            }
            position = player.currentPosition
            player.release()
        }
        val seen = "$asset decoder=${played.decoder} buffers=$buffers position=$position error=${played.error}"
        Log.i("dewidebug", "bundled decoder: $seen")
        assertEquals(seen, null, played.error)
        assertTrue("never ended: $seen", finished)
        assertTrue("not decoded by FFmpeg: $seen", played.decoder.orEmpty().startsWith("ffmpeg"))
        assertTrue("no sound came out: $seen", buffers > 0 && position >= PLAYED_TO_MS)
    }

    @Test
    fun aDolbyDigitalTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-ac3.mka")

    @Test
    fun aDolbyDigitalPlusTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-eac3.mka")

    @Test
    fun aDtsTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-dts.mka")

    @Test
    fun aTrueHdTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-truehd.mka")

    private companion object {
        const val TIMEOUT_S = 30L
        const val PLAYED_TO_MS = 1_800L
    }
}
