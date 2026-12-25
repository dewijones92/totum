package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.ytdlp.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One resolver serves every device, download and request on the Pi, each on its own thread. */
class RecentlyResolvedTest {

    private val videos = List(40) { HttpUrl.of("https://www.youtube.com/watch?v=video$it") }
    private val recent = RecentlyResolved(most = 8)

    private fun entry(video: HttpUrl, metadata: MediaMetadata? = null) = RecentlyResolved.Entry(
        VideoResolver.Resolved(
            MediaItem(MediaItemId(video.value), SourceId("s"), "A video", publishedAt = null, duration = null),
            skipSegments = emptyList(),
        ),
        at = 0,
        metadata = metadata,
    )

    private fun held() = videos.filter { recent.of(it) != null }

    @Test
    fun `many threads resolving different videos at once do not break it, and the newest eight are held after`() {
        val pool = Executors.newFixedThreadPool(THREADS)
        val go = CountDownLatch(1)
        val ends = List(THREADS) { thread ->
            pool.submit {
                go.await()
                repeat(ROUNDS) { round ->
                    val video = videos[(thread * 7 + round) % videos.size]
                    recent.keep(video, entry(video))
                    recent.of(videos[round % videos.size])
                    if (round % 5 == 0) recent.forget(video)
                }
            }
        }
        go.countDown()
        ends.forEach { it.get(WAIT_S, TimeUnit.SECONDS) }
        pool.shutdown()

        assertTrue("${held().size} held", held().size <= 8)
        videos.forEach { recent.keep(it, entry(it)) }
        assertEquals(videos.takeLast(8), held())
    }

    @Test
    fun `a video resolved again is the newest, and keeps the formats it had when it comes without any`() {
        val formats = MediaMetadata("video0", "A video", null, 10, null, emptyList())
        recent.keep(videos[0], entry(videos[0], formats))
        videos.subList(1, 8).forEach { recent.keep(it, entry(it)) }

        recent.keep(videos[0], entry(videos[0]))
        recent.keep(videos[8], entry(videos[8]))

        assertEquals("the second was the oldest by then", listOf(videos[0]) + videos.subList(2, 9), held())
        assertEquals(formats, recent.of(videos[0])?.metadata)
    }

    @Test
    fun `forgetting says whether it was held`() {
        recent.keep(videos[0], entry(videos[0]))

        assertTrue(recent.forget(videos[0]))
        assertFalse(recent.forget(videos[0]))
    }

    private companion object {
        const val THREADS = 8
        const val ROUNDS = 20_000
        const val WAIT_S = 30L
    }
}
