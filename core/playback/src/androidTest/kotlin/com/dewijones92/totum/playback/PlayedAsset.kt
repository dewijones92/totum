package com.dewijones92.totum.playback

import android.graphics.ImageFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
internal class PlayedAsset(
    val error: String?,
    val ended: Boolean,
    val positionMs: Long,
    val sound: Sound,
    val framesShown: Int,
) {
    /** [unreadable] is what the decoder was given and could make nothing of. */
    class Sound(val format: String?, val decoder: String?, val buffers: Int, val unreadable: Int)

    override fun toString(): String =
        "error=$error ended=$ended positionMs=$positionMs sound=${sound.format} decoder=${sound.decoder} " +
            "soundBuffers=${sound.buffers} unreadable=${sound.unreadable} framesShown=$framesShown"

    companion object {
        private const val WATCH_MS = 25_000L
        private const val MAIN_WAIT_S = 5L
        private const val WIDTH = 320
        private const val HEIGHT = 180
        private const val IMAGES = 4

        private val main = Handler(Looper.getMainLooper())

        private fun <T> onMain(block: () -> T): T {
            val result = AtomicReference<T>()
            val done = CountDownLatch(1)
            main.post {
                result.set(block())
                done.countDown()
            }
            done.await(MAIN_WAIT_S, TimeUnit.SECONDS)
            return result.get()
        }

        fun toTheEnd(name: String, alsoTell: (Player) -> List<Player.Listener> = { emptyList() }): PlayedAsset {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val file = File(instrumentation.targetContext.cacheDir, name)
            instrumentation.context.assets.open(name).use { asset -> file.outputStream().use(asset::copyTo) }
            val screen = ImageReader.newInstance(WIDTH, HEIGHT, ImageFormat.PRIVATE, IMAGES)
            screen.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, main)
            val error = AtomicReference<PlaybackException?>(null)
            val decoder = AtomicReference<String?>(null)
            val ended = AtomicBoolean(false)
            val over = CountDownLatch(1)
            val player = onMain {
                build().apply {
                    addListener(
                        object : Player.Listener {
                            override fun onPlayerError(e: PlaybackException) {
                                error.set(e)
                                over.countDown()
                            }

                            override fun onPlaybackStateChanged(state: Int) {
                                if (state != Player.STATE_ENDED) return
                                ended.set(true)
                                over.countDown()
                            }
                        },
                    )
                    addAnalyticsListener(
                        object : AnalyticsListener {
                            override fun onAudioDecoderInitialized(
                                eventTime: AnalyticsListener.EventTime,
                                decoderName: String,
                                initializedTimestampMs: Long,
                                initializationDurationMs: Long,
                            ) = decoder.set(decoderName)
                        },
                    )
                    alsoTell(this).forEach(::addListener)
                    volume = 0f
                    setVideoSurface(screen.surface)
                    setMediaItem(MediaItem.Builder().setMediaId(name).setUri(Uri.fromFile(file)).build())
                    prepare()
                    play()
                }
            }
            over.await(WATCH_MS, TimeUnit.MILLISECONDS)
            val played = onMain { player.whatPlayed(error.get(), ended.get(), decoder.get()).also { player.release() } }
            screen.close()
            file.delete()
            Log.i("dewidebug", "played $name: $played")
            return played
        }

        private fun build(): ExoPlayer {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val renderers = silenceAwareRenderers(
                context,
                SilenceCuttingAudioProcessor(),
                BoostingAudioProcessor(),
            ) { false }
            return silenceAwarePlayer(context)
                .setRenderersFactory(renderers)
                .setMediaSourceFactory(playbackSources(context))
                .build()
        }

        private fun ExoPlayer.whatPlayed(error: PlaybackException?, ended: Boolean, decoder: String?) = PlayedAsset(
            error = error?.let { "${it.errorCodeName}: ${it.cause} <- ${it.cause?.cause}" },
            ended = ended,
            positionMs = currentPosition,
            sound = Sound(
                format = audioFormat?.sampleMimeType,
                decoder = decoder,
                buffers = audioDecoderCounters?.also { it.ensureUpdated() }?.renderedOutputBufferCount ?: 0,
                unreadable = audioDecoderCounters?.skippedOutputBufferCount ?: 0,
            ),
            framesShown = videoDecoderCounters?.also { it.ensureUpdated() }?.renderedOutputBufferCount ?: 0,
        )
    }
}
