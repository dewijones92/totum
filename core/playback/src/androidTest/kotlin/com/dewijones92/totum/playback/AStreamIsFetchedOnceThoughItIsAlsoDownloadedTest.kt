package com.dewijones92.totum.playback

import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.domain.PlayerSpot
import com.dewijones92.totum.domain.TeeOutcome
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.BitSet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
@RunWith(AndroidJUnit4::class)
class AStreamIsFetchedOnceThoughItIsAlsoDownloadedTest {

    private val main = Handler(Looper.getMainLooper())
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class CountingUpstream(private val data: ByteArray, private val paceMs: Long) : DataSource.Factory {
        val networkBytes = AtomicLong()
        val refetchedBytes = AtomicLong()
        val bytesOfOpensSinceTheDownload = AtomicLong()

        @Volatile
        var downloading = false
        private val seen = BitSet(data.size)
        val ranges = java.util.concurrent.CopyOnWriteArrayList<String>()

        override fun createDataSource(): DataSource = object : BaseDataSource(true) {
            private var position = 0L
            private var remaining = 0L
            private var opened: Uri? = null
            private var openedSinceTheDownload = false

            override fun open(dataSpec: DataSpec): Long {
                openedSinceTheDownload = downloading
                transferInitializing(dataSpec)
                position = dataSpec.position
                remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) data.size - position else dataSpec.length
                opened = dataSpec.uri
                ranges += "$position+$remaining"
                transferStarted(dataSpec)
                return remaining
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (remaining == 0L) return C.RESULT_END_OF_INPUT
                val n = minOf(length.toLong(), remaining, SLICE).toInt()
                data.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
                synchronized(seen) {
                    for (i in position.toInt() until position.toInt() + n) {
                        if (seen[i]) refetchedBytes.incrementAndGet() else seen.set(i)
                    }
                }
                position += n
                remaining -= n
                networkBytes.addAndGet(n.toLong())
                if (openedSinceTheDownload) bytesOfOpensSinceTheDownload.addAndGet(n.toLong())
                bytesTransferred(n)
                Thread.sleep(paceMs)
                return n
            }

            override fun getUri(): Uri? = opened

            override fun close() {
                transferEnded()
            }
        }
    }

    private val behindThePlayer = mutableListOf<Boolean>()

    private fun completed(id: String, target: File, told: MutableList<Long> = mutableListOf()): TeeOutcome =
        runBlocking {
            withTimeout(COMPLETE_TIMEOUT_MS) {
                PlaybackTee.complete(id, target, mayFetch = { true }) { held, _, behind ->
                    told += held
                    behindThePlayer += behind
                }
            }
        }

    private fun <T> onMain(block: () -> T): T {
        val result = AtomicReference<T>()
        val done = CountDownLatch(1)
        main.post {
            result.set(block())
            done.countDown()
        }
        check(done.await(MAIN_WAIT_S, TimeUnit.SECONDS)) { "the main thread did not answer" }
        return result.get()
    }

    private fun wav(seconds: Int): ByteArray {
        val data = SAMPLE_RATE * CHANNELS * 2 * seconds
        return ByteBuffer.allocate(WAV_HEADER + data).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(WAV_HEADER - 8 + data).put("WAVE".toByteArray())
            put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * CHANNELS * 2).putShort((CHANNELS * 2).toShort()).putShort(16)
            put("data".toByteArray()).putInt(data)
            for (i in 0 until data / 2) putShort(((i * 7) % 2_000 - 1_000).toShort())
        }.array()
    }

    private fun sourcesOver(factory: DataSource.Factory) =
        MergingAudioVideoFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(factory))

    private fun playable(id: String, url: String) = MediaItem.Builder().setMediaId(id).setUri(url).build()

    private fun scenario(playForMs: Long, keepPlaying: Boolean, label: String, paceMs: Long = FAST_PACE_MS) {
        val id = "tee${System.nanoTime()}"
        val data = wav(SECONDS)
        val url = "https://rr1.googlevideo.com/videoplayback?id=o-$id&itag=251&clen=${data.size}" +
            "&mime=audio%2Fwebm&expire=1"
        val upstream = CountingUpstream(data, paceMs)
        val store = SimpleCache(
            File(context.cacheDir, "tee-test-$id"),
            NoOpCacheEvictor(),
            StandaloneDatabaseProvider(context),
        )
        val factory = PlaybackCache.factory(store, upstream)
        val spot = AtomicReference<PlayerSpot?>(null)
        val player = onMain {
            ExoPlayer.Builder(context).build().apply {
                setMediaSource(sourcesOver(factory).createMediaSource(playable(id, url)))
                prepare()
                playWhenReady = true
            }
        }
        val ticker = object : Runnable {
            override fun run() {
                spot.set(PlayerSpot(player.currentPosition, SECONDS * 1_000L, player.playWhenReady))
                main.postDelayed(this, TICK_MS)
            }
        }
        main.post(ticker)
        PlaybackTee.attach { asked -> spot.get().takeIf { asked == id } }

        Thread.sleep(playForMs)
        assertTrue("the player's stream was noticed", PlaybackTee.canTee(id))
        if (!keepPlaying) {
            onMain {
                main.removeCallbacks(ticker)
                player.release()
            }
            spot.set(null)
        }

        val target = File(context.cacheDir, "tee-$id.media")
        val told = mutableListOf<Long>()
        upstream.downloading = true
        val outcome = completed(id, target, told)
        if (keepPlaying) {
            onMain {
                main.removeCallbacks(ticker)
                player.release()
            }
        }
        val text = "$label: outcome=$outcome network=${upstream.networkBytes.get()} file=${data.size} " +
            "refetched=${upstream.refetchedBytes.get()} counted=${PlaybackTee.networkBytesFor(id)} " +
            "ranges=${upstream.ranges.size} told=$told"
        android.util.Log.i("dewidebug", text)
        println(text)
        store.release()

        assertTrue("completed: $text", outcome is TeeOutcome.Completed)
        assertTrue("the file is the stream", target.readBytes().contentEquals(data))
        assertTrue("about one fetch of the file: $text", upstream.networkBytes.get() <= data.size * MAX_RATIO)
        assertTrue(
            "the counter sees what the upstream served: $text",
            PlaybackTee.networkBytesFor(id) == upstream.networkBytes.get()
        )
        assertTrue("the progress never goes back: $text", told.zipWithNext().all { (before, after) -> before <= after })
        assertTrue("the progress never says the whole file: $text", told.isNotEmpty() && told.last() < data.size)
        assertEquals("it is filled as it plays only while it plays: $text", keepPlaying, behindThePlayer.any { it })
        if (keepPlaying) saidThatItWaited(id, text) else fetchedTheRestItself(outcome, upstream, text)
        if (upstream.ranges.size == 1) assertEquals("the player fetched it all: $text", 0L, fetchedByTheCopy(outcome))
    }

    private fun fetchedByTheCopy(outcome: TeeOutcome): Long = (outcome as TeeOutcome.Completed).teeNetworkBytes

    private fun fetchedTheRestItself(outcome: TeeOutcome, upstream: CountingUpstream, text: String) = assertEquals(
        "what the copy says it fetched is what it was sent: $text",
        upstream.bytesOfOpensSinceTheDownload.get(),
        fetchedByTheCopy(outcome),
    )

    private fun saidThatItWaited(id: String, text: String) {
        val said = Breadcrumbs.snapshot().map { it.message }.filter { id in it }
        assertEquals("it says once that it waits: $text", 1, said.count { "its download waits" in it })
        assertEquals("and once that it goes on: $text", 1, said.count { "its download goes on after a wait" in it })
    }

    @Test
    fun aStreamThatKeepsPlayingIsFetchedOnceBetweenThePlayerAndTheTee() = scenario(
        PLAY_MS,
        keepPlaying = true,
        label = "playing"
    )

    @Test
    fun aStreamThePlayerHasLeftIsCompletedWithoutRefetchingWhatItHeld() = scenario(
        PLAY_MS,
        keepPlaying = false,
        label = "left"
    )

    @Test
    fun aStreamOnASlowConnectionIsFetchedOnceWhileThePlayerAndTheTeeRaceForIt() =
        scenario(PLAY_MS, keepPlaying = true, label = "slow", paceMs = SLOW_PACE_MS)

    @Test
    fun aPausedStreamOnASlowConnectionIsCompletedByTheTeeAlone() =
        scenario(PLAY_MS, keepPlaying = false, label = "slow-left", paceMs = SLOW_PACE_MS)

    @Test
    fun aPausedPlayerThatKeepsTheStreamOpenDoesNotHoldUpTheDownload() {
        val id = "paused${System.nanoTime()}"
        val data = wav(SECONDS)
        val url = "https://rr1.googlevideo.com/videoplayback?id=o-$id&itag=251&clen=${data.size}&mime=audio%2Fwebm"
        val store = SimpleCache(
            File(context.cacheDir, "tee-test-$id"),
            NoOpCacheEvictor(),
            StandaloneDatabaseProvider(context),
        )
        val factory = PlaybackCache.factory(store, CountingUpstream(data, FAST_PACE_MS))
        val smallBuffer = DefaultLoadControl.Builder()
            .setBufferDurationsMs(SMALL_BUFFER_MS, SMALL_BUFFER_MS, START_BUFFER_MS, START_BUFFER_MS)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val player = onMain {
            ExoPlayer.Builder(context).setLoadControl(smallBuffer).build().apply {
                setMediaSource(sourcesOver(factory).createMediaSource(playable(id, url)))
                prepare()
                playWhenReady = true
            }
        }
        Thread.sleep(PLAY_MS)
        onMain { player.pause() }
        PlaybackTee.attach { asked ->
            PlayerSpot(PLAY_MS, SECONDS * 1_000L, playing = false).takeIf { asked == id }
        }

        val target = File(context.cacheDir, "tee-$id.media")
        val outcome = completed(id, target)
        onMain { player.release() }
        store.release()

        assertTrue(
            "it gave up in time, so the ordinary download runs, or it is whole: $outcome",
            outcome is TeeOutcome.Failed || target.readBytes().contentEquals(data),
        )
        assertEquals("a paused player is never said to fill it: $outcome", listOf(false), behindThePlayer.distinct())
    }

    @Test
    fun twoItemsWhoseStreamsLookAlikeEachGetTheirOwnSound() {
        val stamp = System.nanoTime()
        val sounds = listOf("first", "second").mapIndexed { index, name ->
            "$name$stamp" to ByteArray(LOOKALIKE_BYTES) { (it * (index + 3)).toByte() }
        }.toMap()
        val urls = sounds.keys.associateWith {
            "https://rr1.googlevideo.com/videoplayback?id=o-$it&itag=251&clen=$LOOKALIKE_BYTES&mime=audio%2Fwebm"
        }
        val upstream = DataSource.Factory {
            val served = sounds.mapValues { (_, data) -> ByteArrayDataSource(data) }
            object : BaseDataSource(true) {
                private var current: ByteArrayDataSource? = null

                override fun open(dataSpec: DataSpec): Long {
                    val asked = dataSpec.uri.getQueryParameter("id").orEmpty().removePrefix("o-")
                    return served.getValue(asked).also { current = it }.open(dataSpec)
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    checkNotNull(current).read(buffer, offset, length)

                override fun getUri(): Uri? = current?.uri

                override fun close() {
                    current?.close()
                }
            }
        }
        val store = SimpleCache(
            File(context.cacheDir, "tee-test-alike-$stamp"),
            NoOpCacheEvictor(),
            StandaloneDatabaseProvider(context),
        )
        val factory = PlaybackCache.factory(store, upstream)
        PlaybackTee.attach { null }
        val sources = sourcesOver(factory)
        urls.forEach { (id, url) -> onMain { sources.createMediaSource(playable(id, url)) } }
        urls.values.reversed().forEach { url ->
            val source = factory.createDataSource()
            source.open(DataSpec(Uri.parse(url)))
            source.read(ByteArray(1_000), 0, 1_000)
            source.close()
        }

        val files = sounds.keys.associateWith { File(context.cacheDir, "tee-$it.media") }
        val outcomes = files.map { (id, file) ->
            completed(id, file)
        }
        store.release()

        assertTrue("both completed: $outcomes", outcomes.all { it is TeeOutcome.Completed })
        files.forEach { (id, file) ->
            assertTrue("$id has its own sound", file.readBytes().contentEquals(sounds.getValue(id)))
        }
    }

    private companion object {
        const val LOOKALIKE_BYTES = 600_000
        const val SMALL_BUFFER_MS = 4_000
        const val START_BUFFER_MS = 500
        const val SAMPLE_RATE = 44_100
        const val CHANNELS = 2
        const val SECONDS = 90
        const val WAV_HEADER = 44
        const val SLICE = 32L * 1024
        const val FAST_PACE_MS = 2L
        const val SLOW_PACE_MS = 25L
        const val TICK_MS = 200L
        const val PLAY_MS = 4_000L
        const val MAIN_WAIT_S = 5L
        const val COMPLETE_TIMEOUT_MS = 90_000L
        const val MAX_RATIO = 1.03
    }
}
