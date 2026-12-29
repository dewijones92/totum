package com.dewijones92.totum.playback

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.TeeOutcome
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * The other tests of the copy build the cache's source themselves. For a month the phone's player used another one, so
 * they passed while no phone could make a download this way (ADR 345). Here the player gets what the app gives it.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ThePlayersOwnSourcesMakeADownloadTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun holdInTheCache(url: String, bytes: ByteArray) {
        val source = CacheDataSource.Factory()
            .setCache(PlaybackCache.get(context))
            .setCacheKeyFactory { checkNotNull(PlaybackCacheKeys.key(url)) }
            .setUpstreamDataSourceFactory { ByteArrayDataSource(bytes) }
            .createDataSource()
        CacheWriter(source, DataSpec(url.toUri()), null, null).cache()
    }

    @Test
    fun aStreamThePhonesPlayerPlaysBecomesItsDownload() {
        val sound = instrumentation.context.assets.open("speech-then-music.m4a").use { it.readBytes() }
        val id = "own-sources-${System.nanoTime()}"
        val url = "https://rr1---sn-test.googlevideo.com/videoplayback?expire=1&id=o-$id&itag=140" +
            "&clen=${sound.size}&mime=audio%2Fmp4"
        holdInTheCache(url, sound)
        PlaybackTee.attach { null }
        val player = AtomicReference<ExoPlayer>()
        val target = File(context.cacheDir, "$id.media")

        try {
            instrumentation.runOnMainSync {
                val sources = MergingAudioVideoFactory(playbackSources(context))
                player.set(
                    ExoPlayer.Builder(context).build().apply {
                        volume = 0f
                        setMediaSource(
                            sources.createMediaSource(MediaItem.Builder().setMediaId(id).setUri(url).build()),
                        )
                        prepare()
                        play()
                    },
                )
            }
            val until = System.currentTimeMillis() + OPEN_MS
            while (!PlaybackTee.canTee(id) && System.currentTimeMillis() < until) Thread.sleep(POLL_MS)
            assertTrue("the player's stream was noticed: ${PlaybackTee.whyNotTeeable(id)}", PlaybackTee.canTee(id))

            val outcome = runBlocking {
                withTimeout(COPY_MS) { PlaybackTee.complete(id, target, mayFetch = { true }) { _, _, _ -> } }
            }

            assertTrue("ended as $outcome", outcome is TeeOutcome.Completed)
            assertArrayEquals(sound, target.readBytes())
        } finally {
            instrumentation.runOnMainSync { player.get()?.release() }
            target.delete()
        }
    }

    private companion object {
        const val OPEN_MS = 15_000L
        const val COPY_MS = 30_000L
        const val POLL_MS = 50L
    }
}
