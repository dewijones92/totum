package com.dewijones92.totum.playback

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.extractors.totumExtractors
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Serves [bytes] as a far server would: each open takes [openMs], and is written down with where it asked for. */
@UnstableApi
internal class WatchedBytes(
    private val bytes: ByteArray,
    private val openMs: Long = 0,
    private val refusesJumps: Boolean = false,
) : DataSource.Factory {
    val opens = CopyOnWriteArrayList<Long>()
    val served = AtomicLong()

    @Volatile
    private var readTo = 0L

    override fun createDataSource(): DataSource = object : BaseDataSource(true) {
        private var position = 0L
        private var left = 0L
        private var asked: Uri? = null
        private var started = false

        override fun open(dataSpec: DataSpec): Long {
            asked = dataSpec.uri
            opens += dataSpec.position
            Thread.sleep(openMs)
            if (refusesJumps && dataSpec.position != readTo) {
                throw IOException("asked for byte ${dataSpec.position}, but this stream has only been read to $readTo")
            }
            transferInitializing(dataSpec)
            position = dataSpec.position
            left = if (dataSpec.length == C.LENGTH_UNSET.toLong()) bytes.size - position else dataSpec.length
            transferStarted(dataSpec)
            started = true
            return left
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (left == 0L) return C.RESULT_END_OF_INPUT
            val count = minOf(length.toLong(), left).toInt()
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            position += count
            left -= count
            readTo = position
            served.addAndGet(count.toLong())
            bytesTransferred(count)
            return count
        }

        override fun getUri(): Uri? = asked

        override fun close() {
            if (started) transferEnded()
            started = false
        }
    }
}

/** What the real player had asked for by the time its first sound came out, or that none did and why. */
internal class FirstSound(val afterMs: Long?, val opens: List<Long>, val bytes: Long, val error: String?) {

    override fun toString(): String =
        "first sound after ${afterMs}ms, ${opens.size} opens at $opens, $bytes bytes, error=$error"

    companion object {
        private const val WAIT_S = 40L

        @UnstableApi
        fun of(url: String, watched: WatchedBytes, sources: DataSource.Factory = watched): FirstSound {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val main = Handler(Looper.getMainLooper())
            val answer = AtomicReference<FirstSound>()
            val over = CountDownLatch(1)
            val released = CountDownLatch(1)
            val player = AtomicReference<ExoPlayer>()
            val started = AtomicLong()
            fun settle(afterMs: Long?, error: String?) {
                val now = FirstSound(afterMs, watched.opens.toList(), watched.served.get(), error)
                if (answer.compareAndSet(null, now)) over.countDown()
            }
            main.post {
                started.set(System.currentTimeMillis())
                player.set(
                    ExoPlayer.Builder(context)
                        .setMediaSourceFactory(
                            DefaultMediaSourceFactory(context, totumExtractors()).setDataSourceFactory(sources),
                        )
                        .build()
                        .apply {
                            volume = 0f
                            addListener(
                                object : Player.Listener {
                                    override fun onPlayerError(error: PlaybackException) =
                                        settle(null, "${error.errorCodeName}: ${error.cause?.message}")
                                },
                            )
                            addAnalyticsListener(
                                object : AnalyticsListener {
                                    override fun onAudioPositionAdvancing(
                                        eventTime: AnalyticsListener.EventTime,
                                        playoutStartSystemTimeMs: Long,
                                    ) = settle(System.currentTimeMillis() - started.get(), null)
                                },
                            )
                            setMediaItem(MediaItem.fromUri(url))
                            prepare()
                            play()
                        },
                )
            }
            val settled = over.await(WAIT_S, TimeUnit.SECONDS)
            if (!settled) settle(null, "no sound and no error in $WAIT_S s")
            main.post {
                player.get().release()
                released.countDown()
            }
            released.await(WAIT_S, TimeUnit.SECONDS)
            return answer.get()
        }

        fun assetSound(name: String): SoundFrames {
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            return SoundFrames.of(assets.open(name).use { it.readBytes() })
        }
    }
}
